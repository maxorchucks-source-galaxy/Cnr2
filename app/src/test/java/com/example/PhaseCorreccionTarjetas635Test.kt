package com.example

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.AnnotatedString
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.security.AppLogger
import com.example.domain.AppScreen
import com.example.domain.FinancialEngine
import com.example.ui.components.ObligationFormDialog
import com.example.ui.screens.ObligationsScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Corrección v6.2.15 / versionCode 25 (BD v8 sin migración):
 * 1. Auto-reparación idempotente de obligaciones legacy de tarjetas CREDIT (Stori / Nu / Mercado Pago).
 * 2. Refresco de recordatorios en $0.00 con `paymentNoInterestCents` y conservación de obligaciones del usuario.
 * 3. Semántica de vencidos: las MSI de tarjetas CREDIT NUNCA entran a `overdue`; solo `"Pago tarjeta X"`.
 * 4. Fechas efectivas por ciclo en `nextUnpaidDueDateIso` (corte vs pago).
 * 5. Diálogo de edición conserva `dueDate == null` y fija `dayOfMonth = paymentDueDay`.
 * 6. Metadatos de versión `6.2.15` / `versionCode = 25` y `CURRENT_VERSION = 8`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseCorreccionTarjetas635Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    AppLogger.initialize(context)
    db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun tdc_01_legacyStoriData_repairs5MsiAndLegacyCutoff_createsAutoPayment_andZeroOverdueOnDec13() = runBlocking {
    val dao = db.dao()
    val stori = AccountEntity(
      id = "acc_stori",
      name = "Stori tdc",
      bankName = "Stori",
      type = "CREDIT",
      balanceCents = 2642_66L,
      creditLimitCents = 15000_00L,
      cutoffDay = 12,
      paymentDueDay = 4,
      status = "ACTIVE"
    )
    dao.upsertAccount(stori)

    val msis = (1..5).map { idx ->
      ObligationEntity(
        id = "msi_stori_$idx",
        title = "Compra MSI $idx",
        type = "DEBT_INSTALLMENT",
        category = "Deudas / MSI",
        amountCents = 300_00L * idx,
        frequency = "MONTHLY",
        dayOfMonth = 12, // legacy cutoffDay
        dueDate = if (idx <= 2) "2026-12-12" else null,
        totalInstallments = 6,
        paidInstallments = 1,
        linkedAccountId = stori.id,
        done = false,
        isCutoffNotice = false
      )
    }
    val legacyCutoff = ObligationEntity(
      id = "ob_stori_cutoff_legacy",
      title = "Corte de tarjeta: Stori tdc",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 2642_66L, // monto stale sincronizado por error previo
      frequency = "MONTHLY",
      dayOfMonth = 12,
      dueDate = null,
      totalInstallments = null,
      paidInstallments = null,
      linkedAccountId = stori.id,
      done = false,
      isCutoffNotice = false // bug legacy
    )
    val userCustomExpense = ObligationEntity(
      id = "ob_user_spotify",
      title = "Spotify familiar",
      type = "EXPENSE",
      category = "Entretenimiento",
      amountCents = 199_00L,
      frequency = "MONTHLY",
      dayOfMonth = 18,
      linkedAccountId = stori.id,
      done = false,
      isCutoffNotice = false
    )
    dao.upsertObligations(msis + legacyCutoff + userCustomExpense)

    val repair = dao.reconcileAndRepairCreditCardObligationsTransaction(referenceDateIso = "2026-12-13")
    assertEquals(1, repair.cardsProcessed)
    assertEquals(5, repair.msiDayRepairedCount)
    assertEquals(1, repair.cutoffConvertedCount)
    assertEquals(1, repair.autoPaymentCreatedOrNormalizedCount)

    val repairedObs = dao.getObligationsForAccount(stori.id)
    val repairedMsis = repairedObs.filter { it.totalInstallments != null }
    assertEquals(5, repairedMsis.size)
    repairedMsis.forEach { msi ->
      assertEquals("MSI debe corregirse al día de pago 4", 4, msi.dayOfMonth)
      assertEquals(1, msi.paidInstallments)
    }
    assertEquals("2026-12-12", repairedObs.first { it.id == "msi_stori_1" }.dueDate)
    assertNull(repairedObs.first { it.id == "msi_stori_3" }.dueDate)

    val cutoffs = repairedObs.filter { it.isCutoffNotice }
    assertEquals(1, cutoffs.size)
    val repairedCutoff = cutoffs.first()
    assertEquals("ob_stori_cutoff_legacy", repairedCutoff.id)
    assertEquals(12, repairedCutoff.dayOfMonth)
    assertEquals(0L, repairedCutoff.amountCents)
    assertNull(repairedCutoff.paidInstallments)

    val autoPayments = repairedObs.filter {
      !it.isCutoffNotice && it.totalInstallments == null && it.title.startsWith("Pago tarjeta", ignoreCase = true)
    }
    assertEquals(1, autoPayments.size)
    val autoPay = autoPayments.first()
    assertEquals("Pago tarjeta Stori tdc", autoPay.title)
    assertEquals(4, autoPay.dayOfMonth)
    val expectedSummary = FinancialEngine.computeCreditCardStatementSummary(
      account = stori,
      movements = emptyList(),
      obligations = repairedObs,
      referenceDateIso = "2026-12-13"
    )
    assertEquals(expectedSummary.paymentNoInterestCents, autoPay.amountCents)

    // No debe tocar gastos personalizados del usuario
    val spotify = repairedObs.first { it.id == "ob_user_spotify" }
    assertEquals(199_00L, spotify.amountCents)
    assertEquals(18, spotify.dayOfMonth)

    val metrics = FinancialEngine.computeMetrics(
      accounts = listOf(stori),
      movements = emptyList(),
      obligations = repairedObs,
      budgets = emptyList(),
      goals = emptyList(),
      referenceDateIso = "2026-12-13"
    )
    assertTrue("Stori al 13 dic no debe tener ningún vencido", metrics.overdue.none { it.obligation.linkedAccountId == stori.id })
    assertEquals("2027-01-04", FinancialEngine.nextUnpaidDueDateIso(autoPay, "2026-12-13", stori))
    assertEquals("2027-01-12", FinancialEngine.nextUnpaidDueDateIso(repairedCutoff, "2026-12-13", stori))
  }

  @Test
  fun tdc_02_zeroReminderCase_refreshesPagoTarjetaWithNoInterestAmount() = runBlocking {
    val dao = db.dao()
    val mpCard = AccountEntity(
      id = "acc_mp",
      name = "TDC Mercado pago",
      bankName = "Mercado Pago",
      type = "CREDIT",
      balanceCents = 1904_84L,
      creditLimitCents = 10000_00L,
      cutoffDay = 12,
      paymentDueDay = 4,
      status = "ACTIVE"
    )
    dao.upsertAccount(mpCard)
    // Compra pre-corte (noviembre) ya facturada
    dao.insertMovement(
      MovementEntity(
        id = "mov_mp_1",
        date = "2026-11-28",
        type = "EXPENSE",
        amountCents = 1904_84L,
        accountId = mpCard.id,
        title = "Compra súper",
        category = "Despensa"
      )
    )
    dao.upsertObligation(
      ObligationEntity(
        id = "ob_mp_pay_zero",
        title = "Pago tarjeta TDC Mercado pago",
        type = "DEBT_INSTALLMENT",
        category = "Deudas / MSI",
        amountCents = 0L,
        frequency = "MONTHLY",
        dayOfMonth = 4,
        linkedAccountId = mpCard.id,
        done = false,
        isCutoffNotice = false
      )
    )

    val repair = dao.reconcileAndRepairCreditCardObligationsTransaction(referenceDateIso = "2026-12-13")
    assertEquals(1, repair.cutoffCreatedCount)
    assertEquals(1, repair.autoPaymentAmountUpdatedCount)

    val obs = dao.getObligationsForAccount(mpCard.id)
    val payOb = obs.first { !it.isCutoffNotice && it.totalInstallments == null }
    assertEquals(1904_84L, payOb.amountCents)
    val cutoffOb = obs.first { it.isCutoffNotice }
    assertEquals(12, cutoffOb.dayOfMonth)
    assertEquals(0L, cutoffOb.amountCents)
  }

  @Test
  fun tdc_03_overdueSemantics_creditMsiNeverOverdue_andPagoTarjetaFollowsCyclePaidState() {
    val nuCard = AccountEntity(
      id = "acc_nu",
      name = "Nu",
      bankName = "Nu",
      type = "CREDIT",
      balanceCents = 1500_00L,
      creditLimitCents = 20000_00L,
      cutoffDay = 15,
      paymentDueDay = 25,
      status = "ACTIVE"
    )
    val nuMsi = ObligationEntity(
      id = "ob_nu_msi",
      title = "Audífonos MSI",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 500_00L,
      frequency = "MONTHLY",
      dayOfMonth = 25,
      totalInstallments = 3,
      paidInstallments = 0,
      linkedAccountId = nuCard.id,
      lastPaidKey = null,
      done = false
    )
    val nuPayUnpaid = ObligationEntity(
      id = "ob_nu_pay",
      title = "Pago tarjeta Nu",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 2000_00L,
      frequency = "MONTHLY",
      dayOfMonth = 25,
      linkedAccountId = nuCard.id,
      lastPaidKey = "M-2026-11",
      done = false
    )

    // 2026-12-28 > 2026-12-25: "Pago tarjeta Nu" SÍ vence; MSI NUNCA entra a overdue
    val metricsUnpaid = FinancialEngine.computeMetrics(
      accounts = listOf(nuCard),
      movements = emptyList(),
      obligations = listOf(nuMsi, nuPayUnpaid),
      budgets = emptyList(),
      goals = emptyList(),
      referenceDateIso = "2026-12-28"
    )
    assertEquals(1, metricsUnpaid.overdue.size)
    assertEquals("ob_nu_pay", metricsUnpaid.overdue.first().obligation.id)
    assertFalse("MSI de TDC nunca debe entrar a overdue", metricsUnpaid.overdue.any { it.obligation.id == "ob_nu_msi" })

    // Tras cubrir M-2026-12, overdue queda vacío
    val metricsPaid = FinancialEngine.computeMetrics(
      accounts = listOf(nuCard),
      movements = emptyList(),
      obligations = listOf(nuMsi, nuPayUnpaid.copy(lastPaidKey = "M-2026-12")),
      budgets = emptyList(),
      goals = emptyList(),
      referenceDateIso = "2026-12-28"
    )
    assertTrue("Tras pagar ciclo M-2026-12, overdue debe estar vacío", metricsPaid.overdue.isEmpty())

    // También en UI ObligationsScreen, un MSI con due de ayer no muestra "Atrasado"
    val yesterday = FinancialEngine.todayLocalDate().minusDays(1)
    val today = FinancialEngine.todayLocalDate()
    val uiCard = AccountEntity(
      id = "acc_ui_tdc",
      name = "TDC Prueba UI",
      type = "CREDIT",
      balanceCents = 1000_00L,
      cutoffDay = today.minusDays(5).dayOfMonth,
      paymentDueDay = yesterday.dayOfMonth,
      status = "ACTIVE"
    )
    val uiMsi = ObligationEntity(
      id = "ob_ui_msi",
      title = "Laptop 12 MSI",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 800_00L,
      frequency = "MONTHLY",
      dayOfMonth = yesterday.dayOfMonth,
      totalInstallments = 12,
      paidInstallments = 1,
      linkedAccountId = uiCard.id,
      lastPaidKey = null,
      done = false
    )
    val uiState = FlujoUiState(
      accounts = listOf(uiCard),
      obligations = listOf(uiMsi),
      metrics = FinancialEngine.computeMetrics(listOf(uiCard), emptyList(), listOf(uiMsi), emptyList(), emptyList())
    )
    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        ObligationsScreen(
          state = uiState,
          onNewObligation = {},
          onEditObligation = {},
          onDeleteObligation = {},
          onConfirmObligation = {}
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Laptop 12 MSI").assertIsDisplayed()
    composeRule.onNodeWithText("Atrasado", substring = true).assertDoesNotExist()
  }

  @Test
  fun tdc_04_idempotency_duplicateCleanup_andViewModelAutoRepairOnInitAndNavigate() = runBlocking {
    val dao = db.dao()
    val card = AccountEntity(
      id = "acc_idem",
      name = "BBVA Azul",
      bankName = "BBVA",
      type = "CREDIT",
      balanceCents = 3200_00L,
      cutoffDay = 10,
      paymentDueDay = 30,
      status = "ACTIVE"
    )
    dao.upsertAccount(card)
    dao.upsertObligations(
      listOf(
        ObligationEntity(
          id = "cut_valid",
          title = "Corte de tarjeta: BBVA Azul",
          type = "DEBT_INSTALLMENT",
          category = "Deudas / MSI",
          amountCents = 0L,
          frequency = "MONTHLY",
          dayOfMonth = 10,
          linkedAccountId = card.id,
          isCutoffNotice = true
        ),
        ObligationEntity(
          id = "cut_legacy_dup",
          title = "Corte de tarjeta: BBVA Azul",
          type = "DEBT_INSTALLMENT",
          category = "Deudas / MSI",
          amountCents = 999_00L,
          frequency = "MONTHLY",
          dayOfMonth = 10,
          linkedAccountId = card.id,
          isCutoffNotice = false
        ),
        ObligationEntity(
          id = "user_custom_keep",
          title = "Seguro celular",
          type = "EXPENSE",
          category = "Seguros",
          amountCents = 250_00L,
          frequency = "MONTHLY",
          dayOfMonth = 15,
          linkedAccountId = card.id,
          isCutoffNotice = false
        )
      )
    )

    val firstPass = dao.reconcileAndRepairCreditCardObligationsTransaction(referenceDateIso = "2026-12-13")
    assertTrue("Primera pasada debe reparar", firstPass.totalWrites > 0)
    assertEquals(1, firstPass.cutoffDuplicateDeletedCount)
    assertNull("Duplicado legacy de corte debe eliminarse", dao.getObligationById("cut_legacy_dup"))
    assertNotNull("Obligación custom del usuario NO debe borrarse", dao.getObligationById("user_custom_keep"))

    val secondPass = dao.reconcileAndRepairCreditCardObligationsTransaction(referenceDateIso = "2026-12-13")
    assertEquals("Segunda pasada debe ser 100% idempotente con 0 escrituras", 0, secondPass.totalWrites)

    // Verificar invocación desde MainViewModel (init + navigateTo ACCOUNTS)
    val stori2 = AccountEntity(
      id = "acc_stori_vm",
      name = "Stori VM",
      type = "CREDIT",
      balanceCents = 1000_00L,
      cutoffDay = 12,
      paymentDueDay = 4,
      status = "ACTIVE"
    )
    dao.upsertAccount(stori2)
    val vm = MainViewModel(dao, context)
    vm.navigateTo(AppScreen.ACCOUNTS)
    var repairedPayExists = false
    for (attempt in 0 until 40) {
      delay(50)
      val obs = dao.getObligationsForAccount(stori2.id)
      if (obs.any { it.isCutoffNotice } && obs.any { it.title == "Pago tarjeta Stori VM" && it.dayOfMonth == 4 }) {
        repairedPayExists = true
        break
      }
    }
    assertTrue("MainViewModel debe auto-reparar tarjetas al iniciar/navegar a Cuentas", repairedPayExists)
  }

  @Test
  fun tdc_05_nuLegacyMsiAndDueDates_usesPaymentDay25AndCurrentCutoffNotice() = runBlocking {
    val dao = db.dao()
    val nu = AccountEntity(
      id = "acc_nu_leg",
      name = "Nu",
      type = "CREDIT",
      balanceCents = 1000_00L,
      cutoffDay = 15,
      paymentDueDay = 25,
      status = "ACTIVE"
    )
    dao.upsertAccount(nu)
    val nuMsi = ObligationEntity(
      id = "ob_nu_leg_msi",
      title = "Monitor MSI",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 450_00L,
      frequency = "MONTHLY",
      dayOfMonth = 15, // legacy cutoffDay
      dueDate = null,
      totalInstallments = 12,
      paidInstallments = 2,
      linkedAccountId = nu.id,
      done = false
    )
    dao.upsertObligation(nuMsi)

    dao.reconcileAndRepairCreditCardObligationsTransaction(referenceDateIso = "2026-12-16")
    val repaired = dao.getObligationsForAccount(nu.id)
    val repairedMsi = repaired.first { it.id == nuMsi.id }
    val payOb = repaired.first { !it.isCutoffNotice && it.totalInstallments == null }
    val cutoffOb = repaired.first { it.isCutoffNotice }

    assertEquals(25, repairedMsi.dayOfMonth)
    assertEquals("2026-12-25", FinancialEngine.nextUnpaidDueDateIso(repairedMsi, "2026-12-16", nu))
    assertEquals("2026-12-25", FinancialEngine.nextUnpaidDueDateIso(payOb, "2026-12-16", nu))
    assertEquals("2027-01-15", FinancialEngine.nextUnpaidDueDateIso(cutoffOb, "2026-12-16", nu))
    // Antes del corte del 15 dic (ej. 10 dic), el aviso de corte debe apuntar al 15 dic y no al mes previo
    assertEquals("2026-12-15", FinancialEngine.nextUnpaidDueDateIso(cutoffOb, "2026-12-10", nu))
  }

  @Test
  fun tdc_06_editDialogPreservesNullDueDate_locksDayToPaymentDueDay_andChecksVersionMetadata() {
    val stori = AccountEntity(
      id = "acc_stori_dlg",
      name = "Stori tdc",
      type = "CREDIT",
      balanceCents = 2500_00L,
      cutoffDay = 12,
      paymentDueDay = 4,
      status = "ACTIVE"
    )
    val existingMsiNoDate = ObligationEntity(
      id = "ob_msi_edit",
      title = "Pantalla MSI",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 500_00L,
      frequency = "MONTHLY",
      dayOfMonth = 12, // legacy cutoffDay en BD antes de abrir diálogo
      dueDate = null,
      totalInstallments = 6,
      paidInstallments = 2,
      linkedAccountId = stori.id,
      done = false
    )

    // Parte E: normalizeInstallmentObligationForCreditCard siempre prioriza paymentDueDay sobre dayOfMonth legacy
    val normalizedKeepNull = FinancialEngine.normalizeInstallmentObligationForCreditCard(
      ob = existingMsiNoDate,
      cardAccount = stori,
      purchaseDateIso = "2026-12-13",
      assignDefaultDueDateIfMissing = false
    )
    assertEquals(4, normalizedKeepNull.dayOfMonth)
    assertNull(normalizedKeepNull.dueDate)

    // Parte D: Abrir ObligationFormDialog para editar plan existente con dueDate = null
    var savedFromDialog: ObligationEntity? = null
    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        ObligationFormDialog(
          initialObligation = existingMsiNoDate,
          accounts = listOf(stori),
          onDismiss = {},
          onSave = { savedFromDialog = it }
        )
      }
    }
    composeRule.waitForIdle()

    // Fecha primer pago NO debe prellenarse con todayISO(); debe seguir vacía ("")
    composeRule.onNodeWithTag("obligation_first_due_date_input")
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    // Día del mes bloqueado y sincronizado a "4" (paymentDueDay de Stori, jamás 12)
    composeRule.onNodeWithTag("obligation_day_of_month_input")
      .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("4")))
      .assertIsNotEnabled()

    composeRule.onNodeWithTag("save_obligation_button").performClick()
    composeRule.waitForIdle()

    assertNotNull(savedFromDialog)
    assertNull("Al guardar edición con fecha vacía debe conservar dueDate = null", savedFromDialog!!.dueDate)
    assertEquals("Debe guardar siempre paymentDueDay = 4", 4, savedFromDialog!!.dayOfMonth)

    assertEquals(25, BuildConfig.VERSION_CODE)
    assertEquals("6.2.15", BuildConfig.VERSION_NAME)
    assertEquals(8, FlujoControlDatabase.CURRENT_VERSION)
  }
}
