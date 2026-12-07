package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.security.AppLogger
import com.example.domain.FinancialEngine
import com.example.ui.components.CreditCardVisual
import com.example.ui.components.ObligationFormDialog
import com.example.ui.screens.AccountsScreen
import com.example.ui.screens.ObligationsScreen
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Ronda 6 — Tarjeta estilo banco (pago único englobado, sin confirmar por obligación).
 *
 * Pruebas obligatorias:
 * 1. Pago mínimo: tarjeta con saldo revolvente $10,000 + cargo MSI del periodo $476.87 -> mínimo = $776.87 (3% + MSI);
 *    tope a deuda total cuando deuda < mínimo; y caso saldo revolvente $0 -> mínimo = cargo MSI.
 * 2. Compras desde el corte: tarjeta con corte día 12 y fecha de referencia 2026-11-22 ->
 *    solo cuentan gastos posteriores al día 12 hasta hoy (no previos ni del día 12, ni pagos/otras cuentas);
 *    plus validación cuando cutoffDay == null (desde día 1) y cuando hoy == día de corte.
 * 3. Pago de tarjeta avanza MSI: pagar tarjeta avanza +1 las MSI vencidas del periodo (<= fecha pago),
 *    deja intactas las MSI futuras, marca `done = true` cuando completan cuotas, registra un solo
 *    movimiento `CREDIT_PAYMENT`, descuenta cuenta líquida, baja saldo revolvente con el excedente
 *    (tope $0) y deja intacto el aviso de corte.
 * 4. Pago adelantado: pagar el 2026-11-20 un vencimiento del 2026-12-04 guarda `lastPaidKey` de diciembre
 *    (`M-2026-12`, no noviembre) y se muestra cubierto tanto en 2026-11-20 como en 2026-12-04,
 *    volviendo a pendiente en 2027-01-04.
 * 5. UI estilo banco y versión 6.2.0: tarjeta muestra "Deuda total", "Compras desde corte", "Pago mínimo",
 *    botón "Pagar tarjeta" visible incluso con saldo revolvente $0 + MSI activas, cero botones "Confirmar"
 *    en obligaciones de tarjeta CREDIT (manteniendo "Confirmar" en préstamos LOAN), y esquema 6.json intacto.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h1400dp")
class PhaseRonda6BankCardTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase
  private lateinit var vm: MainViewModel

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    FlujoControlDatabase.resetInstanceForTests()
    AppLogger.initialize(context)
    AppLogger.clearLogs(context)
    AppLogger.flushForTests()
    db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    vm = MainViewModel(db.dao(), context)
  }

  @After
  fun tearDown() {
    db.close()
    FlujoControlDatabase.resetInstanceForTests()
  }

  private fun awaitCondition(timeoutMs: Long = 5000L, predicate: () -> Boolean): Boolean {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      if (predicate()) return true
      Thread.sleep(25L)
    }
    shadowOf(Looper.getMainLooper()).idle()
    return predicate()
  }

  private fun liquidBankAccount(
    id: String = "bbva_debit",
    balanceCents: Long = 50_000_00L
  ): AccountEntity = AccountEntity(
    id = id,
    name = "BBVA Nómina",
    bankName = "BBVA",
    type = "DEBIT",
    balanceCents = balanceCents,
    color = "#0D47A1",
    status = "ACTIVE"
  )

  private fun creditCard(
    id: String = "stori_tdc",
    name: String = "Stori tdc",
    balanceCents: Long = 10_000_00L,
    limitCents: Long = 20_000_00L,
    cutoffDay: Int? = 12,
    paymentDueDay: Int? = 4
  ): AccountEntity = AccountEntity(
    id = id,
    name = name,
    bankName = "Stori",
    type = "CREDIT",
    balanceCents = balanceCents,
    creditLimitCents = limitCents,
    cutoffDay = cutoffDay,
    paymentDueDay = paymentDueDay,
    aprBps = 9990,
    color = "#1B5E20",
    status = "ACTIVE"
  )

  @Test
  fun r6_01_minimumPayment_exactFormulasAndCaps() {
    assertEquals(3, FinancialEngine.MIN_PAYMENT_REVOLVING_PCT)

    // Caso 1: Saldo revolvente $10,000.00 + cargo MSI periodo $476.87 -> 3% ($300.00) + $476.87 = $776.87
    val card = creditCard(balanceCents = 10_000_00L, limitCents = 25_000_00L)
    val msiObligations = listOf(
      ObligationEntity(
        id = "msi_1",
        title = "Amazon MSI 1",
        type = "DEBT_INSTALLMENT",
        category = "Compras",
        amountCents = 200_00L,
        frequency = "MONTHLY",
        dayOfMonth = 2,
        dueDate = "2026-12-02",
        totalInstallments = 9,
        paidInstallments = 3,
        done = false,
        linkedAccountId = card.id
      ),
      ObligationEntity(
        id = "msi_2",
        title = "Amazon MSI 2",
        type = "DEBT_INSTALLMENT",
        category = "Compras",
        amountCents = 276_87L,
        frequency = "MONTHLY",
        dayOfMonth = 2,
        dueDate = "2026-12-02",
        totalInstallments = 6,
        paidInstallments = 3,
        done = false,
        linkedAccountId = card.id
      )
    )

    val periodMsi = FinancialEngine.creditPeriodMsiChargeCents(
      account = card,
      obligations = msiObligations,
      referenceDateIso = "2026-11-22"
    )
    assertEquals("Cargo MSI del periodo debe sumar exactamente $476.87", 476_87L, periodMsi)

    val minPayment = FinancialEngine.creditMinimumPaymentCents(
      account = card,
      obligations = msiObligations,
      referenceDateIso = "2026-11-22"
    )
    assertEquals("Pago mínimo debe ser $476.87 + 3% de $10,000 ($300.00) = $776.87", 776_87L, minPayment)

    // Caso 2: Tope a deuda total cuando deuda total < (cargoMSI + 3% saldo revolvente)
    val cappedPure = FinancialEngine.creditMinimumPaymentCents(
      totalDebtCents = 400_00L,
      revolvingBalanceCents = 10_000_00L,
      msiPeriodChargeCents = 476_87L
    )
    assertEquals("Pago mínimo nunca debe superar la deuda total", 400_00L, cappedPure)

    // Caso 3: Saldo revolvente $0.00 con MSI activas ($476.87/periodo) -> mínimo = $476.87
    val zeroRevolvingCard = card.copy(balanceCents = 0L)
    val minZeroRevolving = FinancialEngine.creditMinimumPaymentCents(
      account = zeroRevolvingCard,
      obligations = msiObligations,
      referenceDateIso = "2026-11-22"
    )
    assertEquals("Con saldo revolvente $0, el pago mínimo es igual al cargo MSI del periodo", 476_87L, minZeroRevolving)

    // Caso 4: Sin deuda total -> pago mínimo $0.00
    assertEquals(
      0L,
      FinancialEngine.creditMinimumPaymentCents(
        account = card.copy(balanceCents = 0L),
        obligations = emptyList(),
        referenceDateIso = "2026-11-22"
      )
    )
  }

  @Test
  fun r6_02_purchasesSinceCutoff_filtersStrictlyAfterCutoffUpToToday() {
    val card = creditCard(id = "stori_tdc", cutoffDay = 12, paymentDueDay = 4)
    val refDate = "2026-11-22"

    val movements = listOf(
      // Antes del corte (día 5): NO cuenta
      MovementEntity(
        id = "m_before",
        date = "2026-11-05",
        type = "EXPENSE",
        amountCents = 500_00L,
        accountId = card.id,
        title = "Compra previa al corte",
        category = "Compras"
      ),
      // Exactamente el día del corte (día 12) cuando hoy es día 22: NO cuenta
      MovementEntity(
        id = "m_on_cutoff",
        date = "2026-11-12",
        type = "EXPENSE",
        amountCents = 100_00L,
        accountId = card.id,
        title = "Compra día de corte",
        category = "Compras"
      ),
      // Después del corte (día 15): SÍ cuenta
      MovementEntity(
        id = "m_after_1",
        date = "2026-11-15",
        type = "EXPENSE",
        amountCents = 350_50L,
        accountId = card.id,
        title = "Súper",
        category = "Alimentación"
      ),
      // Hoy (día 22): SÍ cuenta
      MovementEntity(
        id = "m_today",
        date = "2026-11-22",
        type = "EXPENSE",
        amountCents = 149_50L,
        accountId = card.id,
        title = "Gasolina",
        category = "Transporte"
      ),
      // Futura (día 25): NO cuenta
      MovementEntity(
        id = "m_future",
        date = "2026-11-25",
        type = "EXPENSE",
        amountCents = 999_00L,
        accountId = card.id,
        title = "Compra futura",
        category = "Compras"
      ),
      // Pago de tarjeta posterior al corte: NO cuenta (no es EXPENSE)
      MovementEntity(
        id = "m_payment",
        date = "2026-11-18",
        type = "CREDIT_PAYMENT",
        amountCents = 1_000_00L,
        accountId = "bbva_debit",
        toAccountId = card.id,
        title = "Pago tarjeta Stori",
        category = "Deudas / MSI"
      ),
      // Gasto en otra cuenta: NO cuenta
      MovementEntity(
        id = "m_other_acc",
        date = "2026-11-19",
        type = "EXPENSE",
        amountCents = 250_00L,
        accountId = "bbva_debit",
        title = "Comida débito",
        category = "Alimentación"
      )
    )

    val sinceCutoff = FinancialEngine.creditPurchasesSinceCutoffCents(
      account = card,
      movements = movements,
      referenceDateIso = refDate
    )
    assertEquals("Solo deben contar gastos del 15 ($350.50) y 22 ($149.50) = $500.00", 500_00L, sinceCutoff)

    // Regla bancaria auditada: en el día de corte exacto (2026-11-12) las compras de ese día pertenecen
    // al corte que cierra hoy, NO al siguiente ciclo, por lo que purchasesSinceCutoff es $0.00
    val onCutoffDay = FinancialEngine.creditPurchasesSinceCutoffCents(
      account = card,
      movements = movements,
      referenceDateIso = "2026-11-12"
    )
    assertEquals("En el día de corte exacto las compras pertenecen al corte que cierra hoy (post-corte = $0.00)", 0L, onCutoffDay)

    // Si la tarjeta no tiene cutoffDay, usa el día 1 del mes actual inclusive
    val noCutoffCard = card.copy(cutoffDay = null)
    val sinceMonthStart = FinancialEngine.creditPurchasesSinceCutoffCents(
      account = noCutoffCard,
      movements = movements,
      referenceDateIso = refDate
    )
    assertEquals(
      "Sin cutoffDay debe contar desde día 1 del mes: $500 + $100 + $350.50 + $149.50 = $1,100.00",
      1_100_00L,
      sinceMonthStart
    )
  }

  @Test
  fun r6_03_payCreditCard_advancesDueMsiByOne_keepsFutureUnchanged_marksCompletedDone() = runBlocking {
    val liquid = liquidBankAccount(id = "bbva_debit", balanceCents = 10_000_00L)
    val card = creditCard(
      id = "stori_tdc",
      balanceCents = 350_00L, // $350.00 revolvente facturado
      limitCents = 10_000_00L,
      cutoffDay = 12,
      paymentDueDay = 22
    )

    val msiDue = ObligationEntity(
      id = "msi_due",
      title = "MSI vencida periodo",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 100_00L,
      frequency = "MONTHLY",
      dayOfMonth = 15,
      dueDate = "2026-11-15",
      totalInstallments = 9,
      paidInstallments = 3,
      done = false,
      linkedAccountId = card.id
    )
    val msiFuture = ObligationEntity(
      id = "msi_future",
      title = "MSI futura",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 200_00L,
      frequency = "MONTHLY",
      dayOfMonth = 28,
      dueDate = "2026-11-28",
      totalInstallments = 6,
      paidInstallments = 1,
      done = false,
      linkedAccountId = card.id
    )
    val msiFinal = ObligationEntity(
      id = "msi_final",
      title = "MSI última cuota",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 150_00L,
      frequency = "MONTHLY",
      dayOfMonth = 10,
      dueDate = "2026-11-10",
      totalInstallments = 9,
      paidInstallments = 8,
      done = false,
      linkedAccountId = card.id
    )
    val cutoffNotice = ObligationEntity(
      id = "stori_cutoff",
      title = "Corte de tarjeta: Stori tdc",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 0L,
      frequency = "MONTHLY",
      dayOfMonth = 12,
      done = false,
      linkedAccountId = card.id,
      isCutoffNotice = true
    )

    db.dao().upsertAccount(liquid)
    db.dao().upsertAccount(card)
    db.dao().upsertObligations(listOf(msiDue, msiFuture, msiFinal, cutoffNotice))

    // Pago englobado de $600.00 el 2026-11-22 (orden 6.2.2):
    // - Primero baja el saldo revolvente de $350.00 a $0.00
    // - Luego avanza msiFinal ($150) y msiDue ($100) => $250 cubren MSI del periodo
    // - msiFuture ($200) permanece intacta porque $0 excedente
    val result = db.dao().payCreditCardTransaction(
      fromAccountId = liquid.id,
      creditAccountId = card.id,
      amountCents = 600_00L,
      paymentDateIso = "2026-11-22"
    )

    assertEquals(600_00L, result.amountCents)
    assertEquals(2, result.advancedMsiCount)
    assertEquals(250_00L, result.msiAdvancedCents)
    assertEquals(350_00L, result.revolvingReducedCents)

    val allMovs = db.dao().getAllMovementsList()
    assertEquals("Debe crear exactamente 1 movimiento CREDIT_PAYMENT", 1, allMovs.size)
    assertEquals("CREDIT_PAYMENT", allMovs.first().type)
    assertEquals(600_00L, allMovs.first().amountCents)
    assertEquals(liquid.id, allMovs.first().accountId)
    assertEquals(card.id, allMovs.first().toAccountId)

    // Cuenta líquida descontada y saldo revolvente en 0
    assertEquals(9_400_00L, db.dao().getAccountById(liquid.id)?.balanceCents)
    assertEquals(0L, db.dao().getAccountById(card.id)?.balanceCents)

    val obsAfter = db.dao().getAllObligationsList().associateBy { it.id }

    // MSI vencida avanzó exactamente +1 (3/9 -> 4/9) con clave de su vencimiento M-2026-11
    assertEquals(4, obsAfter["msi_due"]?.paidInstallments)
    assertEquals(false, obsAfter["msi_due"]?.done)
    assertEquals("M-2026-11", obsAfter["msi_due"]?.lastPaidKey)

    // MSI futura NO avanzó
    assertEquals(1, obsAfter["msi_future"]?.paidInstallments)
    assertEquals(false, obsAfter["msi_future"]?.done)
    assertNull(obsAfter["msi_future"]?.lastPaidKey)

    // MSI última cuota avanzó a 9/9 y quedó done = true
    assertEquals(9, obsAfter["msi_final"]?.paidInstallments)
    assertEquals(true, obsAfter["msi_final"]?.done)
    assertEquals("M-2026-11", obsAfter["msi_final"]?.lastPaidKey)

    // Aviso de corte quedó intacto
    assertEquals(false, obsAfter["stori_cutoff"]?.done)
    assertNull(obsAfter["stori_cutoff"]?.lastPaidKey)

    // Un segundo pago de $50.00 en el mismo periodo NO vuelve a avanzar msiDue más allá de 4/9;
    // se registra como abono parcial a la siguiente cuota futura más próxima
    val secondResult = db.dao().payCreditCardTransaction(
      fromAccountId = liquid.id,
      creditAccountId = card.id,
      amountCents = 50_00L,
      paymentDateIso = "2026-11-23"
    )
    assertEquals(0, secondResult.advancedMsiCount)
    assertEquals(50_00L, secondResult.partialAppliedCents)
    assertEquals(4, db.dao().getObligationById("msi_due")?.paidInstallments)
    assertEquals(0L, db.dao().getAccountById(card.id)?.balanceCents)
  }

  @Test
  fun r6_04_earlyPayment_usesDueDatePeriodKey_andRemainsCoveredOnDueDate() = runBlocking {
    val liquid = liquidBankAccount(id = "bbva_debit", balanceCents = 20_000_00L)
    val card = creditCard(
      id = "stori_tdc",
      balanceCents = 1_500_00L,
      limitCents = 10_000_00L,
      cutoffDay = 12,
      paymentDueDay = 4
    )
    val autoPayment = ObligationEntity(
      id = "stori_auto_pay",
      title = "Pago tarjeta Stori tdc",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 1_500_00L,
      frequency = "MONTHLY",
      dayOfMonth = 4,
      dueDate = "2026-12-04",
      totalInstallments = null,
      paidInstallments = 0,
      done = false,
      linkedAccountId = card.id,
      isCutoffNotice = false
    )

    db.dao().upsertAccount(liquid)
    db.dao().upsertAccount(card)
    db.dao().upsertObligation(autoPayment)

    // Pagar el 2026-11-20 un vencimiento del 2026-12-04 (pago adelantado)
    val result = db.dao().payCreditCardTransaction(
      fromAccountId = liquid.id,
      creditAccountId = card.id,
      amountCents = 1_500_00L,
      paymentDateIso = "2026-11-20"
    )

    val updatedAuto = db.dao().getObligationById(autoPayment.id)!!
    assertEquals(
      "Pago adelantado el 2026-11-20 para vencimiento 2026-12-04 debe guardar clave de diciembre (M-2026-12)",
      "M-2026-12",
      updatedAuto.lastPaidKey
    )
    assertEquals("M-2026-12", result.coveredPeriodKey)

    // Cubierto tanto el día del pago adelantado como en la fecha límite de diciembre
    assertTrue(
      "Debe mostrarse cubierto el 2026-11-20",
      FinancialEngine.isObligationPaidThisPeriod(updatedAuto, "2026-11-20")
    )
    assertTrue(
      "Debe seguir cubierto en su fecha de vencimiento 2026-12-04",
      FinancialEngine.isObligationPaidThisPeriod(updatedAuto, "2026-12-04")
    )
    // En el ciclo siguiente (enero 2027) vuelve a estar pendiente
    assertFalse(
      "En el ciclo siguiente 2027-01-04 debe volver a estar pendiente",
      FinancialEngine.isObligationPaidThisPeriod(updatedAuto, "2027-01-04")
    )

    // También validar cuando autoPayment tiene dueDate = null (solo dayOfMonth = 4 + cardCutoffDay = 12)
    val autoNoDueDate = autoPayment.copy(id = "stori_auto_no_due", dueDate = null, lastPaidKey = null)
    val computedKeyNoDue = FinancialEngine.periodKeyForPayment(
      ob = autoNoDueDate,
      paymentDateIso = "2026-11-20",
      cardCutoffDay = card.cutoffDay
    )
    assertEquals("Sin dueDate explícito pero tras el corte del día 12 también debe resolver M-2026-12", "M-2026-12", computedKeyNoDue)
  }

  @Test
  fun r6_05_bankCardUi_noConfirmButtonOnCreditObligations_andVersion620() {
    // Verificar versión >= 6.2.1 (v11) y esquema 6.json intacto
    assertTrue("VERSION_CODE debe ser >= 11", BuildConfig.VERSION_CODE >= 11)
    assertTrue(
      "VERSION_NAME debe iniciar en 6.2.x y ser >= 6.2.1 (actual=${BuildConfig.VERSION_NAME})",
      BuildConfig.VERSION_NAME.startsWith("6.2.") && BuildConfig.VERSION_NAME >= "6.2.1"
    )
    assertEquals("com.aistudio.flujocontrol.pro", BuildConfig.APPLICATION_ID)

    val schema6 = File("schemas/com.example.data.local.FlujoControlDatabase/6.json")
      .takeIf { it.exists() }
      ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/6.json")
    assertTrue("6.json debe permanecer presente sin migración", schema6.exists())
    assertTrue("6.json debe pesar más de 10 KB", schema6.length() > 10_240L)

    // Tarjeta con saldo revolvente $0 pero MSI activas -> botón "Pagar tarjeta" DEBE ser visible
    val stori = creditCard(
      id = "stori_tdc",
      balanceCents = 0L,
      limitCents = 4_300_00L,
      cutoffDay = 12,
      paymentDueDay = 4
    )
    val loan = AccountEntity(
      id = "loan_auto",
      name = "Préstamo Auto",
      bankName = "BBVA",
      type = "LOAN",
      balanceCents = 25_000_00L,
      monthlyPaymentCents = 2_500_00L,
      color = "#E65100",
      status = "ACTIVE"
    )
    val creditMsi = ObligationEntity(
      id = "amz_msi_1",
      title = "Amazon a Meses",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 476_87L,
      frequency = "MONTHLY",
      dayOfMonth = 2,
      dueDate = "2026-12-02",
      totalInstallments = 6,
      paidInstallments = 2,
      done = false,
      linkedAccountId = stori.id
    )
    val creditAutoPay = ObligationEntity(
      id = "stori_auto_pay",
      title = "Pago tarjeta Stori tdc",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 0L,
      frequency = "MONTHLY",
      dayOfMonth = 4,
      dueDate = "2026-12-04",
      totalInstallments = null,
      paidInstallments = 0,
      done = false,
      linkedAccountId = stori.id
    )
    val loanOb = ObligationEntity(
      id = "loan_ob_1",
      title = "Mensualidad Préstamo Auto",
      type = "DEBT_INSTALLMENT",
      category = "Deudas / MSI",
      amountCents = 2_500_00L,
      frequency = "MONTHLY",
      dayOfMonth = 15,
      dueDate = "2026-12-15",
      totalInstallments = 12,
      paidInstallments = 2,
      done = false,
      linkedAccountId = loan.id
    )
    val todayMove = MovementEntity(
      id = "mov_since_cutoff",
      date = FinancialEngine.todayISO(),
      type = "EXPENSE",
      amountCents = 125_00L,
      accountId = stori.id,
      title = "Compra reciente",
      category = "Compras"
    )

    val accounts = listOf(stori, loan)
    val obligations = listOf(creditMsi, creditAutoPay, loanOb)
    val movements = listOf(todayMove)
    val metrics = FinancialEngine.computeMetrics(
      accounts = accounts,
      movements = movements,
      obligations = obligations,
      budgets = emptyList(),
      goals = emptyList()
    )
    val uiState = FlujoUiState(
      accounts = accounts,
      movements = movements,
      obligations = obligations,
      metrics = metrics
    )

    var payCardClickedAccount: AccountEntity? = null
    var showAccounts by androidx.compose.runtime.mutableStateOf(true)

    composeRule.setContent {
      MaterialTheme {
        if (showAccounts) {
          AccountsScreen(
            state = uiState,
            onNewAccount = {},
            onEditAccount = {},
            onPayDebt = { payCardClickedAccount = it },
            onAdjustBalance = {},
            onToggleStatus = {},
            onDeleteAccount = {},
            onConfirmObligation = {}
          )
        } else {
          ObligationsScreen(
            state = uiState,
            onNewObligation = {},
            onEditObligation = {},
            onDeleteObligation = {},
            onConfirmObligation = {},
            onPayDebtAccount = { payCardClickedAccount = it }
          )
        }
      }
    }

    // En Cuentas -> pestaña Crédito: tarjeta estilo banco visible con los 3 indicadores + "Pagar tarjeta"
    composeRule.onNodeWithTag("accounts_tab_credit").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithText("Deuda total", substring = true).assertExists()
    composeRule.onNodeWithTag("credit_occupied_amount_${stori.id}").assertExists()
    composeRule.onNodeWithTag("credit_purchases_since_cutoff_${stori.id}")
      .assertExists()
      .assertTextContains("\$125.00", substring = true)
    composeRule.onNodeWithTag("credit_minimum_payment_${stori.id}")
      .assertExists()
      .assertTextContains("\$476.87", substring = true)

    // Botón "Pagar tarjeta" visible aunque el saldo revolvente sea $0 (hay MSI activas)
    composeRule.onNodeWithTag("pay_card_button_${stori.id}")
      .assertExists()
      .performScrollTo()
      .performClick()
    composeRule.waitForIdle()
    assertEquals(stori.id, payCardClickedAccount?.id)

    // Ningún botón "Confirmar" en obligaciones de tarjeta CREDIT dentro del desglose
    composeRule.onNodeWithTag("confirm_account_obligation_${creditMsi.id}").assertDoesNotExist()
    composeRule.onNodeWithTag("confirm_account_obligation_${creditAutoPay.id}").assertDoesNotExist()

    // Cambiar a ObligationsScreen: las obligaciones CREDIT muestran badge informativo + "Pagar tarjeta",
    // sin botón "Confirmar"; mientras que el préstamo LOAN conserva su botón "Confirmar".
    payCardClickedAccount = null
    composeRule.runOnIdle { showAccounts = false }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("confirm_obligation_${creditMsi.id}").assertDoesNotExist()
    composeRule.onNodeWithTag("confirm_obligation_${creditAutoPay.id}").assertDoesNotExist()
    composeRule.onNodeWithTag("credit_obligation_info_badge_${creditMsi.id}").assertExists()
    composeRule.onNodeWithTag("pay_credit_card_from_obligation_${creditMsi.id}")
      .assertExists()
      .performScrollTo()
      .performClick()
    composeRule.waitForIdle()
    assertEquals(stori.id, payCardClickedAccount?.id)

    // Préstamo LOAN mantiene el flujo normal de "Confirmar"
    composeRule.onNodeWithTag("confirm_obligation_${loanOb.id}").assertExists()
  }

  @Test
  fun r6_06_obligationFormDialog_installmentModes_cycleChips_andDeferralSwitch() {
    val nuCard = creditCard(
      id = "nu_dialog",
      balanceCents = 120_300L, // $1,203.00 existente
      limitCents = 400_000L,
      cutoffDay = 15,
      paymentDueDay = 25
    ).copy(name = "Nu Morada", bankName = "Nu")

    var savedEntity: ObligationEntity? = null
    var savedDeferCents: Long? = null

    composeRule.setContent {
      MaterialTheme {
        ObligationFormDialog(
          initialObligation = null,
          accounts = listOf(nuCard),
          initialDate = "2026-11-18", // Posterior al corte 15 -> debe preseleccionar 2026-12-25
          onDismiss = {},
          onSave = { savedEntity = it },
          onSaveWithDeferral = { ob, defer ->
            savedEntity = ob
            savedDeferCents = defer
          }
        )
      }
    }

    composeRule.onNodeWithText("Deuda / MSI").performScrollTo().performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("obligation_title_input").performScrollTo().performTextInput("Comida gatos")
    composeRule.onNodeWithTag("obligation_total_installments_input").performScrollTo().performTextInput("3")
    composeRule.waitForIdle()

    // Selector claro: Monto total de la compra/plan (por defecto) vs Monto de cada mensualidad
    composeRule.onNodeWithTag("installment_capture_total_chip").assertExists().assertIsSelected()
    composeRule.onNodeWithTag("installment_capture_monthly_chip").assertExists()
    composeRule.onNodeWithText("Monto total de la compra/plan", substring = true).assertExists()
    composeRule.onNodeWithText("Monto de cada mensualidad", substring = true).assertExists()

    composeRule.onNodeWithTag("obligation_amount_input").performScrollTo().performTextInput("699.45")
    composeRule.waitForIdle()

    // Vista previa en vivo: "3 pagos mensuales de $233.15 • Total: $699.45"
    composeRule.onNodeWithTag("installment_plan_preview_card").performScrollTo().assertExists()
    composeRule.onNodeWithText("3 pagos mensuales de \$233.15 • Total: \$699.45", substring = true).assertExists()

    // Compra el 18-nov > corte 15-nov -> Próximo corte (2026-12-25) preseleccionado
    composeRule.onNodeWithTag("credit_plan_current_cycle_chip").performScrollTo().assertExists()
    composeRule.onNodeWithTag("credit_plan_next_cycle_chip").performScrollTo().assertExists().assertIsSelected()
    composeRule.onNodeWithTag("obligation_first_due_date_input").assertTextContains("2026-12-25", substring = true)

    // Switch opcional "Esta compra ya estaba cargada en el saldo de la tarjeta"
    composeRule.onNodeWithText("Esta compra ya estaba cargada en el saldo de la tarjeta").performScrollTo().assertExists()
    composeRule.onNodeWithTag("defer_existing_purchase_switch").performScrollTo().performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("defer_original_amount_input").performScrollTo().performTextReplacement("650.00")
    composeRule.onNodeWithTag("save_obligation_button").performClick()
    composeRule.waitForIdle()

    assertEquals(23_315L, savedEntity?.amountCents)
    assertEquals("2026-12-25", savedEntity?.dueDate)
    assertEquals(65_000L, savedDeferCents)
  }

  @Test
  fun r6_07_creditCardVisual_bothStatementStates_andRoomSchemas6And7Over10Kb() {
    val schema6 = File("schemas/com.example.data.local.FlujoControlDatabase/6.json")
      .takeIf { it.exists() } ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/6.json")
    val schema7 = File("schemas/com.example.data.local.FlujoControlDatabase/7.json")
      .takeIf { it.exists() } ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/7.json")
    assertTrue("6.json debe existir y pesar > 10 KB", schema6.exists() && schema6.length() > 10_240L)
    assertTrue("7.json debe existir y pesar > 10 KB", schema7.exists() && schema7.length() > 10_240L)

    val todayIso = FinancialEngine.todayISO()
    val today = FinancialEngine.todayLocalDate()
    val pastCutoffDay = today.minusDays(5).dayOfMonth
    val futureDueDay = today.plusDays(6).dayOfMonth

    val cardWithDue = creditCard(
      id = "tdc_due",
      balanceCents = 250_000L, // $2,000 facturado + $500 post-corte
      limitCents = 1_500_000L,
      cutoffDay = pastCutoffDay,
      paymentDueDay = futureDueDay
    )
    val movPostCutoff = MovementEntity(
      id = "mov_post",
      date = todayIso,
      type = "EXPENSE",
      amountCents = 50_000L,
      accountId = cardWithDue.id,
      title = "Compra post-corte",
      category = "Compras"
    )
    val msiDue = ObligationEntity(
      id = "msi_due_now",
      title = "Audífonos",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 30_000L,
      frequency = "MONTHLY",
      dayOfMonth = futureDueDay,
      dueDate = today.plusDays(6).toString(),
      totalInstallments = 4,
      paidInstallments = 1,
      linkedAccountId = cardWithDue.id,
      done = false
    )

    val cardSettled = creditCard(
      id = "tdc_settled",
      balanceCents = 50_000L, // Solo $500 post-corte (corte actual cubierto)
      limitCents = 1_500_000L,
      cutoffDay = pastCutoffDay,
      paymentDueDay = futureDueDay
    )
    val movPostSettled = movPostCutoff.copy(id = "mov_post_2", accountId = cardSettled.id)
    val msiNextCycle = msiDue.copy(
      id = "msi_next_cycle",
      linkedAccountId = cardSettled.id,
      dueDate = today.plusMonths(1).plusDays(6).toString()
    )

    var showSettledCard by mutableStateOf(false)

    composeRule.setContent {
      MaterialTheme {
        if (!showSettledCard) {
          CreditCardVisual(
            account = cardWithDue,
            allObligations = listOf(msiDue),
            allMovements = listOf(movPostCutoff)
          )
        } else {
          CreditCardVisual(
            account = cardSettled,
            allObligations = listOf(msiNextCycle),
            allMovements = listOf(movPostSettled)
          )
        }
      }
    }

    // Estado 1: Corte con saldo por pagar (paymentNoInterestCents > 0)
    composeRule.onNodeWithText("Pago para no generar intereses").assertExists()
    composeRule.onNodeWithTag("credit_no_interest_breakdown_${cardWithDue.id}")
      .assertTextContains("Corte \$2,000.00 + Meses \$300.00", substring = true)
    composeRule.onNodeWithText("Pago mínimo").assertExists()
    composeRule.onNodeWithText("Próximo corte", substring = true).assertExists()
    composeRule.onNodeWithText("Deuda total", substring = true).assertExists()
    composeRule.onNodeWithText("Disponible", substring = true).assertExists()

    // Estado 2: Corte actual pagado antes de fecha límite (paymentNoInterestCents == 0)
    composeRule.runOnIdle { showSettledCard = true }
    composeRule.waitForIdle()

    composeRule.onNodeWithText("Corte al corriente (\$0.00)").assertExists()
    composeRule.onNodeWithText("Próximo estado de cuenta", substring = true).assertExists()
    composeRule.onNodeWithTag("credit_no_interest_breakdown_${cardSettled.id}")
      .assertTextContains("Compras post-corte \$500.00 + Meses \$300.00", substring = true)
    composeRule.onNodeWithText("Deuda total", substring = true).assertExists()
    composeRule.onNodeWithText("Disponible", substring = true).assertExists()
  }
}
