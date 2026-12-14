package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.AccountingValidationException
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.security.AppLogger
import com.example.domain.AppScreen
import com.example.domain.BackupAndAiHelper
import com.example.domain.FinancialEngine
import com.example.ui.components.AccountFormDialog
import com.example.ui.components.ConfirmObligationDialog
import com.example.ui.components.CreditCardVisual
import com.example.ui.components.ObligationFormDialog
import com.example.ui.components.PayCardDialog
import com.example.ui.screens.ObligationsScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tarjetas manuales simples (6.2.17 / versionCode 27 / BD v9 sin migración).
 *
 * Pruebas requeridas:
 * 1. Confirmar "Pago tarjeta" permite editar monto en ConfirmObligationDialog, crea CREDIT_PAYMENT,
 *    resta deuda de la tarjeta y saldo líquido, marca lastPaidKey del periodo y bloquea doble cobro.
 * 2. Disponible = límite - deuda y Uso % = deuda / límite, sin contaminación de planes MSI activos.
 * 3. MSI en tarjeta CREDIT son puramente informativos: cero impacto en deuda, vencidos, próximos 14d,
 *    notificaciones ni botón Confirmar; cuotas pagadas editables libremente sin advertencias.
 * 4. El monto manual de "Pago tarjeta" NUNCA se sobrescribe ni recalcula automáticamente al navegar,
 *    agregar/editar/eliminar compras o registrar abonos.
 * 5. Regla de fecha límite (día fijo y corte + N días) conservada correctamente en motor y diálogo.
 * 6. Compatibilidad hacia atrás con BD v9 y respaldos 6.2.16 (minimumPaymentFixed, recibos previos),
 *    más versión 6.2.17 / versionCode 27.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseTarjetasManuales637Test {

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
  fun case1_confirmPagoTarjeta_editableAmount_updatesDebtAndMarksPeriodCovered() = runBlocking {
    val dao = db.dao()
    val debit = AccountEntity(
      id = "deb_c1",
      name = "BBVA Débito",
      type = "DEBIT",
      balanceCents = 1_000_000L, // $10,000.00
      status = "ACTIVE"
    )
    val card = AccountEntity(
      id = "tdc_c1",
      name = "Stori tdc",
      bankName = "Stori",
      type = "CREDIT",
      balanceCents = 350_000L, // $3,500.00 deuda total
      creditLimitCents = 1_000_000L,
      cutoffDay = 12,
      paymentDueDay = 5,
      status = "ACTIVE"
    )
    val pagoZero = ObligationEntity(
      id = "ob_pago_c1",
      title = "Pago tarjeta Stori tdc",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 0L, // Inicia en $0 manual
      frequency = "MONTHLY",
      dayOfMonth = 5,
      totalInstallments = null,
      paidInstallments = null,
      linkedAccountId = card.id,
      done = false
    )
    dao.upsertAccounts(listOf(debit, card))
    dao.upsertObligation(pagoZero)

    // 1a. En UI, ConfirmObligationDialog inicia deshabilitado si monto = 0; al escribir 1500.00 habilita y pasa 1500.0
    var capturedAmount = 0.0
    var capturedAccountId = ""
    composeRule.setContent {
      MyApplicationTheme {
        ConfirmObligationDialog(
          obligation = pagoZero,
          accounts = listOf(debit, card),
          onDismiss = {},
          onConfirm = { _, accId, _, amt ->
            capturedAccountId = accId
            capturedAmount = amt
          }
        )
      }
    }

    composeRule.onNodeWithTag("confirm_linked_account_button")
      .assertIsNotEnabled()
    composeRule.onNodeWithTag("confirm_obligation_amount_input")
      .performScrollTo()
      .performTextReplacement("1500.00")
    composeRule.onNodeWithTag("confirm_linked_account_button")
      .assertIsEnabled()
      .performClick()

    assertEquals(debit.id, capturedAccountId)
    assertEquals(1500.0, capturedAmount, 0.001)

    // 1b. ViewModel confirmObligation con amountOverride = 1500.0 crea CREDIT_PAYMENT y marca periodo cubierto
    val vm = MainViewModel(dao, context)
    val payDate = "2026-12-20"
    val expectedKey = FinancialEngine.creditPaymentPeriodKey(card, pagoZero, payDate)

    vm.confirmObligation(
      obligation = pagoZero,
      accountId = debit.id,
      categoryOverride = "Deudas / MSI",
      date = payDate,
      amountOverride = 1500.0
    )
    delay(250)

    val debitAfter = dao.getAccountById(debit.id)!!
    val cardAfter = dao.getAccountById(card.id)!!
    val obAfter = dao.getObligationById(pagoZero.id)!!
    val movsAfter = dao.getAllMovementsList()

    assertEquals(850_000L, debitAfter.balanceCents) // $10,000 - $1,500
    assertEquals(200_000L, cardAfter.balanceCents) // $3,500 - $1,500
    assertEquals(expectedKey, obAfter.lastPaidKey)
    assertFalse(obAfter.done)
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(obAfter, payDate, cardAfter))
    assertEquals(1, movsAfter.size)
    assertEquals("CREDIT_PAYMENT", movsAfter.first().type)
    assertEquals(150_000L, movsAfter.first().amountCents)
    assertEquals(debit.id, movsAfter.first().accountId)
    assertEquals(card.id, movsAfter.first().toAccountId)

    // 1c. Intentar confirmar por segunda vez en el mismo periodo no duplica el movimiento
    vm.confirmObligation(
      obligation = obAfter,
      accountId = debit.id,
      categoryOverride = "Deudas / MSI",
      date = payDate,
      amountOverride = 500.0
    )
    delay(200)
    assertEquals(1, dao.getAllMovementsList().size)
    assertEquals(200_000L, dao.getAccountById(card.id)!!.balanceCents)
  }

  @Test
  fun case2_availableCreditAndUtilization_neverContaminatedByMsi() {
    val card = AccountEntity(
      id = "tdc_c2",
      name = "Mercado Pago",
      bankName = "Mercado Pago",
      type = "CREDIT",
      balanceCents = 200_000L, // $2,000 deuda total
      creditLimitCents = 1_000_000L, // $10,000 límite
      cutoffDay = 13,
      paymentDueDay = 28,
      status = "ACTIVE"
    )
    val msi = ObligationEntity(
      id = "ob_msi_c2",
      title = "Monitor 6 MSI",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 50_000L, // $500 x 6 = $3,000 (solo informativo)
      frequency = "MONTHLY",
      dayOfMonth = 28,
      totalInstallments = 6,
      paidInstallments = 0,
      linkedAccountId = card.id,
      done = false
    )
    val pagoTarjeta = ObligationEntity(
      id = "ob_pago_c2",
      title = "Pago tarjeta Mercado Pago",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 120_000L, // $1,200 manual
      frequency = "MONTHLY",
      dayOfMonth = 28,
      totalInstallments = null,
      paidInstallments = null,
      linkedAccountId = card.id,
      done = false
    )

    val metrics = FinancialEngine.computeMetrics(
      accounts = listOf(card),
      movements = emptyList(),
      obligations = listOf(msi, pagoTarjeta),
      budgets = emptyList(),
      goals = emptyList()
    )
    assertEquals(10000.0, metrics.creditLimit, 0.001)
    assertEquals(2000.0, metrics.debtCards, 0.001)
    assertEquals(2000.0, metrics.debt, 0.001)
    assertEquals(20.0, metrics.utilization, 0.001)
    assertEquals(20.0, metrics.displayUtilization, 0.001)

    composeRule.setContent {
      MyApplicationTheme {
        CreditCardVisual(
          account = card,
          linkedObligations = listOf(msi, pagoTarjeta)
        )
      }
    }

    composeRule.onNodeWithTag("credit_occupied_amount_${card.id}")
      .assertTextContains("$2,000.00", substring = true)
    composeRule.onNodeWithTag("credit_available_amount_${card.id}")
      .assertTextContains("$8,000.00", substring = true)
    composeRule.onNodeWithTag("credit_utilization_label_${card.id}")
      .assertTextContains("20%", substring = true)
    composeRule.onNodeWithTag("credit_scheduled_payment_${card.id}")
      .assertTextContains("$1,200.00", substring = true)
  }

  @Test
  fun case3_creditMsiPurelyInformational_zeroImpactOnMetricsNotificationsAndUi() = runBlocking {
    val yesterday = LocalDate.now().minusDays(1)
    val todayIso = FinancialEngine.todayISO()
    val debit = AccountEntity(
      id = "deb_c3",
      name = "Nómina",
      type = "DEBIT",
      balanceCents = 2_000_000L,
      status = "ACTIVE"
    )
    val card = AccountEntity(
      id = "tdc_c3",
      name = "Nu Morada",
      bankName = "Nu",
      type = "CREDIT",
      balanceCents = 150_000L, // $1,500
      creditLimitCents = 1_000_000L,
      cutoffDay = 15,
      paymentDueDay = null,
      paymentDueDaysAfterCutoff = 13,
      status = "ACTIVE"
    )
    val creditMsi = ObligationEntity(
      id = "ob_msi_c3",
      title = "Comida Gatos 3M",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 23_315L, // $233.15
      frequency = "MONTHLY",
      dayOfMonth = yesterday.dayOfMonth,
      dueDate = yesterday.toString(), // Ya venció ayer si fuera exigible
      totalInstallments = 3,
      paidInstallments = 0,
      lastPaidKey = null,
      linkedAccountId = card.id,
      done = false
    )
    val pagoTarjeta = ObligationEntity(
      id = "ob_pago_c3",
      title = "Pago tarjeta Nu Morada",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 100_000L, // $1,000
      frequency = "MONTHLY",
      dayOfMonth = LocalDate.now().plusDays(3).dayOfMonth,
      totalInstallments = null,
      paidInstallments = null,
      linkedAccountId = card.id,
      done = false
    )
    val loan = AccountEntity(
      id = "loan_c3",
      name = "Préstamo Personal",
      type = "LOAN",
      balanceCents = 500_000L,
      totalOriginalCents = 1_000_000L,
      monthlyPaymentCents = 100_000L,
      paymentDueDay = LocalDate.now().plusDays(5).dayOfMonth,
      status = "ACTIVE"
    )
    val loanMsi = ObligationEntity(
      id = "ob_loan_c3",
      title = "Cuota Préstamo",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 100_000L,
      frequency = "MONTHLY",
      dayOfMonth = LocalDate.now().plusDays(5).dayOfMonth,
      totalInstallments = 10,
      paidInstallments = 2,
      linkedAccountId = loan.id,
      done = false
    )

    // 3a. Métricas: CREDIT MSI nunca entra a overdue ni a next14 ni infla debtCards
    val metrics = FinancialEngine.computeMetrics(
      accounts = listOf(debit, card, loan),
      movements = emptyList(),
      obligations = listOf(creditMsi, pagoTarjeta, loanMsi),
      budgets = emptyList(),
      goals = emptyList()
    )
    assertEquals(1500.0, metrics.debtCards, 0.001)
    assertTrue("MSI de tarjeta CREDIT no debe aparecer en vencidos", metrics.overdue.none { it.obligation.id == creditMsi.id })
    assertTrue("MSI de tarjeta CREDIT no debe aparecer en próximos 14 días", metrics.next14.none { it.obligation.id == creditMsi.id })

    // 3b. Notificaciones: nextReminderDelaySeconds devuelve null para CREDIT MSI,
    // pero sí programa Pago tarjeta (monto > 0) y cuotas de LOAN
    assertTrue(FinancialEngine.isCreditCardMsiObligation(creditMsi, card))
    assertNull(FinancialEngine.nextReminderDelaySeconds(creditMsi, linkedAccount = card))
    assertNotNull(FinancialEngine.nextReminderDelaySeconds(pagoTarjeta, linkedAccount = card))
    assertNotNull(FinancialEngine.nextReminderDelaySeconds(loanMsi, linkedAccount = loan))

    // 3c. ObligationsScreen: muestra badge informativo en CREDIT MSI, SIN botón Confirmar,
    // y SÍ muestra Confirmar en Pago tarjeta y LOAN
    val uiState = FlujoUiState(
      accounts = listOf(debit, card, loan),
      obligations = listOf(creditMsi, pagoTarjeta, loanMsi),
      metrics = metrics
    )
    composeRule.setContent {
      MyApplicationTheme {
        ObligationsScreen(
          state = uiState,
          onNewObligation = {},
          onEditObligation = {},
          onDeleteObligation = {},
          onConfirmObligation = {}
        )
      }
    }

    composeRule.onNodeWithTag("credit_obligation_info_badge_${creditMsi.id}").assertIsDisplayed()
    composeRule.onNodeWithTag("confirm_obligation_${creditMsi.id}").assertDoesNotExist()
    composeRule.onAllNodes(hasScrollAction()).onFirst()
      .performScrollToNode(hasTestTag("confirm_obligation_${pagoTarjeta.id}"))
    composeRule.onNodeWithTag("confirm_obligation_${pagoTarjeta.id}").assertExists()
    composeRule.onAllNodes(hasScrollAction()).onFirst()
      .performScrollToNode(hasTestTag("confirm_obligation_${loanMsi.id}"))
    composeRule.onNodeWithTag("confirm_obligation_${loanMsi.id}").assertExists()

    // 3d. DAO también rechaza confirmar directamente un MSI de tarjeta CREDIT
    val dao = db.dao()
    dao.upsertAccounts(listOf(debit, card))
    dao.upsertObligation(creditMsi)
    try {
      dao.confirmObligationTransaction(
        mov = MovementEntity(
          id = "m_bad_msi",
          date = todayIso,
          type = "EXPENSE",
          amountCents = creditMsi.amountCents,
          accountId = debit.id,
          title = creditMsi.title,
          category = creditMsi.category,
          obligationId = creditMsi.id
        ),
        updatedObligation = creditMsi.copy(paidInstallments = 1)
      )
      fail("No debe permitir confirmar MSI de tarjeta CREDIT")
    } catch (expected: AccountingValidationException) {
      assertTrue(expected.message!!.contains("informativas"))
    }
  }

  @Test
  fun case3b_creditMsiPaidInstallmentsEditableFreely_noWarningShown() {
    val card = AccountEntity(
      id = "tdc_c3b",
      name = "Nu Morada",
      type = "CREDIT",
      balanceCents = 100_000L,
      cutoffDay = 15,
      paymentDueDaysAfterCutoff = 13,
      status = "ACTIVE"
    )
    val msi = ObligationEntity(
      id = "ob_msi_c3b",
      title = "Audífonos 6 MSI",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 50_000L,
      frequency = "MONTHLY",
      dayOfMonth = 28,
      totalInstallments = 6,
      paidInstallments = 1,
      linkedAccountId = card.id,
      done = false
    )

    var savedOb: ObligationEntity? = null
    composeRule.setContent {
      MyApplicationTheme {
        ObligationFormDialog(
          initialObligation = msi,
          accounts = listOf(card),
          onDismiss = {},
          onSave = { savedOb = it }
        )
      }
    }

    composeRule.onNodeWithTag("credit_msi_info_note").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("obligation_paid_installments_input")
      .performScrollTo()
      .performTextReplacement("4")
    composeRule.onNodeWithTag("save_obligation_button").performClick()

    assertNotNull(savedOb)
    assertEquals(4, savedOb!!.paidInstallments)
    assertEquals(50_000L, savedOb!!.amountCents)
  }

  @Test
  fun case4_pagoTarjetaManualAmount_neverAutoOverwrittenOnCrudOrNavigation() = runBlocking {
    val dao = db.dao()
    val debit = AccountEntity(
      id = "deb_c4",
      name = "Nómina",
      type = "DEBIT",
      balanceCents = 2_000_000L,
      status = "ACTIVE"
    )
    val card = AccountEntity(
      id = "tdc_c4",
      name = "BBVA Azul",
      bankName = "BBVA",
      type = "CREDIT",
      balanceCents = 100_000L, // $1,000.00 deuda inicial
      creditLimitCents = 2_000_000L,
      cutoffDay = 15,
      paymentDueDay = 4,
      status = "ACTIVE"
    )
    val manualAmountCents = 123_456L // $1,234.56 capturado manualmente por el usuario
    val pagoTarjeta = ObligationEntity(
      id = "ob_pago_c4",
      title = "Pago tarjeta BBVA Azul",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = manualAmountCents,
      frequency = "MONTHLY",
      dayOfMonth = 4,
      totalInstallments = null,
      paidInstallments = null,
      linkedAccountId = card.id,
      done = false
    )
    dao.upsertAccounts(listOf(debit, card))
    dao.upsertObligation(pagoTarjeta)

    val vm = MainViewModel(dao, context)
    delay(200)

    // Navegar a Cuentas y préstamos (antes disparaba auto-sync de montos)
    vm.navigateTo(AppScreen.ACCOUNTS)
    delay(200)
    assertEquals(manualAmountCents, dao.getObligationById(pagoTarjeta.id)!!.amountCents)

    // Agregar compra en la tarjeta ($500) -> deuda sube a $1,500, pero Pago tarjeta sigue en $1,234.56
    val today = FinancialEngine.todayISO()
    vm.addMovement(
      date = today,
      type = "EXPENSE",
      amount = 500.0,
      accountId = card.id,
      title = "Súper",
      category = "Alimentación"
    )
    delay(250)
    assertEquals(150_000L, dao.getAccountById(card.id)!!.balanceCents)
    assertEquals(manualAmountCents, dao.getObligationById(pagoTarjeta.id)!!.amountCents)

    // Editar compra ($500 -> $800) -> deuda sube a $1,800, Pago tarjeta sigue en $1,234.56
    val movId = dao.getAllMovementsList().first().id
    vm.updateMovement(
      movementId = movId,
      date = today,
      type = "EXPENSE",
      amount = 800.0,
      accountId = card.id,
      title = "Súper editado",
      category = "Alimentación"
    )
    delay(250)
    assertEquals(180_000L, dao.getAccountById(card.id)!!.balanceCents)
    assertEquals(manualAmountCents, dao.getObligationById(pagoTarjeta.id)!!.amountCents)

    // Eliminar compra -> deuda vuelve a $1,000, Pago tarjeta sigue en $1,234.56
    vm.deleteMovement(movId)
    delay(250)
    assertEquals(100_000L, dao.getAccountById(card.id)!!.balanceCents)
    assertEquals(manualAmountCents, dao.getObligationById(pagoTarjeta.id)!!.amountCents)

    // Abonar $300 desde PayCardDialog / vm.payCard -> deuda baja a $700, monto de Pago tarjeta sigue intacto
    vm.payCard(
      fromAccountId = debit.id,
      toDebtAccountId = card.id,
      amount = 300.0,
      date = today,
      category = "Deudas / MSI"
    )
    delay(250)
    val cardAfterPay = dao.getAccountById(card.id)!!
    assertEquals(70_000L, cardAfterPay.balanceCents)
    assertEquals(manualAmountCents, dao.getObligationById(pagoTarjeta.id)!!.amountCents)

    // Verificar en PayCardDialog que el acceso rápido "Programado" sugiere el monto manual sin cálculos de intereses
    var payDialogAmount = 0.0
    composeRule.setContent {
      MyApplicationTheme {
        PayCardDialog(
          debtAccount = cardAfterPay,
          liquidAccounts = listOf(debit),
          obligations = listOf(pagoTarjeta),
          onDismiss = {},
          onPay = { _, _, amt, _, _ -> payDialogAmount = amt }
        )
      }
    }
    composeRule.onNodeWithTag("pay_card_quick_scheduled")
      .performScrollTo()
      .assertTextContains("$1,235", substring = true)
      .performClick()
    composeRule.onNodeWithTag("pay_card_confirm_button").performClick()
    assertEquals(1234.56, payDialogAmount, 0.001)
  }

  @Test
  fun case5_dueDateRules_fixedDayAndDaysAfterCutoff_preservedInEngineAndAccountFormDialog() {
    val cardAfterCutoff = AccountEntity(
      id = "tdc_nu_c5",
      name = "Nu tdc",
      bankName = "Nu",
      type = "CREDIT",
      balanceCents = 50_000L,
      creditLimitCents = 400_000L,
      cutoffDay = 15,
      paymentDueDay = null,
      paymentDueDaysAfterCutoff = 13,
      status = "ACTIVE"
    )
    val cardFixedDay = AccountEntity(
      id = "tdc_stori_c5",
      name = "Stori tdc",
      bankName = "Stori",
      type = "CREDIT",
      balanceCents = 80_000L,
      creditLimitCents = 500_000L,
      cutoffDay = 12,
      paymentDueDay = 5,
      paymentDueDaysAfterCutoff = null,
      status = "ACTIVE"
    )

    // Corte 15 dic + 13 días = 28 dic (2026-12-28)
    assertEquals(
      LocalDate.of(2026, 12, 28),
      FinancialEngine.statementCycleDueDate(cardAfterCutoff, "2026-12-20")
    )
    assertEquals(28, FinancialEngine.effectiveCardPaymentDueDay(cardAfterCutoff, "2026-12-20"))

    // Corte 12 dic + día fijo 5 = 5 ene 2027 (2027-01-05)
    assertEquals(
      LocalDate.of(2027, 1, 5),
      FinancialEngine.statementCycleDueDate(cardFixedDay, "2026-12-13")
    )
    assertEquals(5, FinancialEngine.effectiveCardPaymentDueDay(cardFixedDay, "2026-12-13"))

    // Verificar en AccountFormDialog que muestra regla días post-corte y nota de monto manual editable
    // sin campos eliminados de pago mínimo fijo ni cálculo de estado de cuenta
    var savedCard: AccountEntity? = null
    composeRule.setContent {
      MyApplicationTheme {
        AccountFormDialog(
          initialAccount = cardAfterCutoff,
          accountCategories = emptyList(),
          onDismiss = {},
          onSave = { acc, _, _, _, _ -> savedCard = acc },
          onAddCategory = { _, _, _, _ -> },
          onDeleteCategory = {}
        )
      }
    }

    composeRule.onNodeWithTag("credit_due_rule_after_cutoff_chip")
      .performScrollTo()
      .assertIsDisplayed()
    composeRule.onNodeWithTag("credit_effective_due_helper_text")
      .performScrollTo()
      .assertTextContains("28", substring = true)
    composeRule.onNodeWithTag("credit_payment_due_days_after_cutoff_input")
      .performScrollTo()
      .performTextReplacement("14")
    composeRule.onNodeWithTag("save_account_button")
      .performClick()

    assertNotNull(savedCard)
    assertEquals(14, savedCard!!.paymentDueDaysAfterCutoff)
    assertNull(savedCard!!.paymentDueDay)
  }

  @Test
  fun case6_backwardCompatibilityWith6216BackupAndVersion6217Code27() {
    // Respaldo JSON de 6.2.16 con campo legacy minimumPaymentFixed y recibos previos
    val legacyJson = JSONObject().apply {
      put("version", 3)
      put("exportedAt", "2026-12-14T10:00:00Z")
      put(
        "accounts",
        org.json.JSONArray().put(
          JSONObject().apply {
            put("id", "tdc_stori")
            put("name", "Stori tdc")
            put("bankName", "Stori")
            put("type", "CREDIT")
            put("balance", 2642.66)
            put("creditLimit", 10000.0)
            put("cutoffDay", 12)
            put("paymentDueDay", 5)
            put("minimumPaymentFixed", 100.0)
            put("apr", 60.0)
            put("color", "#0ea5e9")
            put("status", "ACTIVE")
          }
        )
      )
      put("accountCategories", org.json.JSONArray())
      put("movements", org.json.JSONArray())
      put(
        "obligations",
        org.json.JSONArray().put(
          JSONObject().apply {
            put("id", "ob_stori_msi")
            put("title", "Amazon 6 MSI")
            put("type", "DEBT_INSTALLMENT")
            put("category", "Deudas / MSI")
            put("amount", 476.87)
            put("frequency", "MONTHLY")
            put("dayOfMonth", 5)
            put("totalInstallments", 6)
            put("paidInstallments", 2)
            put("linkedAccountId", "tdc_stori")
            put("done", false)
          }
        )
      )
      put("budgets", org.json.JSONArray())
      put("goals", org.json.JSONArray())
      put("wishlist", org.json.JSONArray())
      put("notificationLogs", org.json.JSONArray())
      put(
        "creditCardPaymentReceipts",
        org.json.JSONArray().put(
          JSONObject().apply {
            put("movementId", "mov_legacy")
            put("creditAccountId", "tdc_stori")
            put("revolvingReducedCents", 10000L)
          }
        )
      )
    }.toString()

    val bundle = BackupAndAiHelper.parseBackupJson(legacyJson, strictValidation = true)
    assertEquals(1, bundle.accounts.size)
    assertEquals(264_266L, bundle.accounts.first().balanceCents)
    assertEquals(5, bundle.accounts.first().paymentDueDay)
    assertEquals(10_000L, bundle.accounts.first().minimumPaymentFixedCents)
    assertEquals(1, bundle.obligations.size)
    assertEquals(2, bundle.obligations.first().paidInstallments)

    // Versión exacta 6.2.17 / versionCode 27 y BD v9 sin migración
    assertEquals(27, BuildConfig.VERSION_CODE)
    assertEquals("6.2.17", BuildConfig.VERSION_NAME)
    assertEquals(9, FlujoControlDatabase.CURRENT_VERSION)

    val schema9 = File("schemas/com.example.data.local.FlujoControlDatabase/9.json")
      .takeIf { it.exists() }
      ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/9.json")
    assertTrue("9.json debe existir y seguir en versión 9", schema9.exists())
    val schemaObj = JSONObject(schema9.readText()).getJSONObject("database")
    assertEquals(9, schemaObj.getInt("version"))
  }
}
