package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.security.AppLogger
import com.example.domain.FinancialEngine
import com.example.ui.screens.AccountsScreen
import com.example.ui.screens.DashboardScreen
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import java.time.LocalDate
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Ronda 6.2.3 — Sincronización de pagos de préstamos / créditos departamentales
 * con sus obligaciones programadas vinculadas, reconciliación idempotente,
 * reversión segura al borrar movimientos y consistencia visual de estados.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhaseRonda623LoanSyncTest {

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

  private fun buildLiquid(
    id: String = "deb_bbva",
    balanceCents: Long = 5_000_000L // $50,000.00
  ) = AccountEntity(
    id = id,
    name = "BBVA Débito",
    bankName = "BBVA",
    type = "DEBIT",
    balanceCents = balanceCents,
    color = "#10b981",
    status = "ACTIVE"
  )

  private fun buildCoppelLoan(
    id: String = "loan_coppel",
    balanceCents: Long = 2_605_600L // $26,056.00
  ) = AccountEntity(
    id = id,
    name = "Préstamo Coppel",
    bankName = "Coppel",
    type = "LOAN",
    balanceCents = balanceCents,
    totalOriginalCents = 3_908_400L,
    monthlyPaymentCents = 325_700L, // $3,257.00
    paymentDueDay = 4,
    color = "#eab308",
    status = "ACTIVE"
  )

  private fun buildLoanObligation(
    id: String = "ob_coppel",
    linkedAccountId: String = "loan_coppel",
    amountCents: Long = 325_700L, // $3,257.00
    dueDate: String = "2026-12-04",
    dayOfMonth: Int = 4,
    lastPaidKey: String? = null,
    totalInstallments: Int? = 12,
    paidInstallments: Int? = 4
  ) = ObligationEntity(
    id = id,
    title = "pago préstamo coppel",
    type = "DEBT_INSTALLMENT",
    category = "Deudas / MSI",
    amountCents = amountCents,
    frequency = "MONTHLY",
    dayOfMonth = dayOfMonth,
    dueDate = dueDate,
    totalInstallments = totalInstallments,
    paidInstallments = paidInstallments,
    linkedAccountId = linkedAccountId,
    lastPaidKey = lastPaidKey,
    done = false
  )

  @Test
  fun test1_payCardOnLoan_marksDecemberPeriodCovered_setsObligationId_andAdvancesInstallment() = runBlocking {
    val dao = db.dao()
    val debit = buildLiquid()
    val loan = buildCoppelLoan()
    val ob = buildLoanObligation()

    dao.upsertAccount(debit)
    dao.upsertAccount(loan)
    dao.upsertObligation(ob)

    vm.payCard(
      fromAccountId = debit.id,
      toDebtAccountId = loan.id,
      amount = 3257.00,
      date = "2026-12-03",
      category = "Deudas / MSI"
    )

    assertTrue(
      "payCard debe registrar el movimiento en IO",
      awaitCondition { runBlocking { dao.getAllMovementsList().size == 1 } }
    )

    val mov = dao.getAllMovementsList().single()
    assertEquals("CREDIT_PAYMENT", mov.type)
    assertEquals(325_700L, mov.amountCents)
    assertEquals(loan.id, mov.toAccountId)
    assertEquals(ob.id, mov.obligationId)

    val updatedOb = dao.getObligationById(ob.id)!!
    assertEquals("M-2026-12", updatedOb.lastPaidKey)
    assertEquals(5, updatedOb.paidInstallments)
    assertFalse(updatedOb.done)
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(updatedOb, "2026-12-04", loan))

    assertEquals(5_000_000L - 325_700L, dao.getAccountById(debit.id)!!.balanceCents)
    assertEquals(2_605_600L - 325_700L, dao.getAccountById(loan.id)!!.balanceCents)
  }

  @Test
  fun test2_earlyPaymentOnNov20_forDec4DueDate_usesDueDateKeyAndRemainsCoveredOnDec4() = runBlocking {
    val dao = db.dao()
    val debit = buildLiquid()
    val loan = buildCoppelLoan()
    val ob = buildLoanObligation(dueDate = "2026-12-04", lastPaidKey = null, totalInstallments = null, paidInstallments = null)

    dao.upsertAccount(debit)
    dao.upsertAccount(loan)
    dao.upsertObligation(ob)

    vm.payCard(
      fromAccountId = debit.id,
      toDebtAccountId = loan.id,
      amount = 3257.00,
      date = "2026-11-20",
      category = "Deudas / MSI"
    )

    assertTrue(awaitCondition { runBlocking { dao.getAllMovementsList().size == 1 } })

    val updatedOb = dao.getObligationById(ob.id)!!
    assertEquals("Debe guardar M-2026-12 (vencimiento), no M-2026-11 (día pago)", "M-2026-12", updatedOb.lastPaidKey)
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(updatedOb, "2026-11-20", loan))
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(updatedOb, "2026-12-04", loan))
    assertFalse("En enero 2027 debe volver a estar pendiente", FinancialEngine.isObligationPaidThisPeriod(updatedOb, "2027-01-04", loan))
  }

  @Test
  fun test3_partialPayment1000Of3257_recordsMovementWithoutMarkingPeriodCovered() = runBlocking {
    val dao = db.dao()
    val debit = buildLiquid()
    val loan = buildCoppelLoan()
    val ob = buildLoanObligation()

    dao.upsertAccount(debit)
    dao.upsertAccount(loan)
    dao.upsertObligation(ob)

    vm.payCard(
      fromAccountId = debit.id,
      toDebtAccountId = loan.id,
      amount = 1000.00,
      date = "2026-12-03",
      category = "Deudas / MSI"
    )

    assertTrue(awaitCondition { runBlocking { dao.getAllMovementsList().size == 1 } })

    val mov = dao.getAllMovementsList().single()
    assertEquals(100_000L, mov.amountCents)
    assertEquals(ob.id, mov.obligationId)

    val obAfter = dao.getObligationById(ob.id)!!
    assertNull("Abono parcial no debe marcar periodo cubierto", obAfter.lastPaidKey)
    assertEquals("Abono parcial no debe avanzar cuota", 4, obAfter.paidInstallments)
    assertFalse(FinancialEngine.isObligationPaidThisPeriod(obAfter, "2026-12-04", loan))
    assertEquals(2_605_600L - 100_000L, dao.getAccountById(loan.id)!!.balanceCents)
  }

  @Test
  fun test4_deletePaymentMovement_clearsMatchingLastPaidKey_andPreservesDifferentPeriod() = runBlocking {
    val dao = db.dao()
    val debit = buildLiquid()
    val loan = buildCoppelLoan()
    val ob = buildLoanObligation()

    dao.upsertAccount(debit)
    dao.upsertAccount(loan)
    dao.upsertObligation(ob)

    // 4a. Pago de diciembre -> borrar -> lastPaidKey limpio (null) y obligación pendiente
    val payRes = dao.payNonCreditDebtTransaction(
      fromAccountId = debit.id,
      toDebtAccountId = loan.id,
      amountCents = 325_700L,
      paymentDateIso = "2026-12-03"
    )
    assertEquals("M-2026-12", dao.getObligationById(ob.id)!!.lastPaidKey)
    assertEquals(5, dao.getObligationById(ob.id)!!.paidInstallments)

    assertTrue(dao.deleteMovementTransaction(payRes.movementId))
    val obAfterDelete = dao.getObligationById(ob.id)!!
    assertNull("Al borrar el pago que cubrió el periodo, lastPaidKey debe limpiarse", obAfterDelete.lastPaidKey)
    assertEquals(4, obAfterDelete.paidInstallments)
    assertFalse(FinancialEngine.isObligationPaidThisPeriod(obAfterDelete, "2026-12-04", loan))
    assertEquals(5_000_000L, dao.getAccountById(debit.id)!!.balanceCents)
    assertEquals(2_605_600L, dao.getAccountById(loan.id)!!.balanceCents)

    // 4b. Si otra obligación ya tiene lastPaidKey de otro periodo (M-2027-01),
    // borrar un movimiento de diciembre NO debe borrar el periodo posterior.
    val resDec = dao.payNonCreditDebtTransaction(
      fromAccountId = debit.id,
      toDebtAccountId = loan.id,
      amountCents = 325_700L,
      paymentDateIso = "2026-12-03"
    )
    val obMid = dao.getObligationById(ob.id)!!
    dao.upsertObligation(obMid.copy(lastPaidKey = "M-2027-01", paidInstallments = 6))

    assertTrue(dao.deleteMovementTransaction(resDec.movementId))
    val obPreserved = dao.getObligationById(ob.id)!!
    assertEquals("M-2027-01", obPreserved.lastPaidKey)
    assertEquals(6, obPreserved.paidInstallments)
  }

  @Test
  fun test5_loanAccountWithoutLinkedObligation_recordsMovementWithoutError() = runBlocking {
    val dao = db.dao()
    val debit = buildLiquid()
    val loan = buildCoppelLoan()

    dao.upsertAccount(debit)
    dao.upsertAccount(loan)

    vm.payCard(
      fromAccountId = debit.id,
      toDebtAccountId = loan.id,
      amount = 1500.00,
      date = "2026-12-03",
      category = "Deudas / MSI"
    )

    assertTrue(awaitCondition { runBlocking { dao.getAllMovementsList().size == 1 } })

    val mov = dao.getAllMovementsList().single()
    assertNull(mov.obligationId)
    assertEquals(150_000L, mov.amountCents)
    assertEquals(5_000_000L - 150_000L, dao.getAccountById(debit.id)!!.balanceCents)
    assertEquals(2_605_600L - 150_000L, dao.getAccountById(loan.id)!!.balanceCents)
  }

  @Test
  fun test6_reconciliation_linksExistingPriorPaymentAndIsIdempotentAcrossRepeatedRuns() = runBlocking {
    val dao = db.dao()
    val debit = buildLiquid()
    val loan = buildCoppelLoan(balanceCents = 2_279_900L)
    val ob = buildLoanObligation(lastPaidKey = null, totalInstallments = 12, paidInstallments = 4)

    val existingPriorPayment = MovementEntity(
      id = "mov_prior_dec3",
      date = "2026-12-03",
      type = "CREDIT_PAYMENT",
      amountCents = 325_700L,
      accountId = debit.id,
      toAccountId = loan.id,
      title = "Abono a Préstamo Coppel",
      category = "Deudas / MSI",
      obligationId = null
    )

    dao.upsertAccount(debit)
    dao.upsertAccount(loan)
    dao.upsertObligation(ob)
    dao.insertMovement(existingPriorPayment)

    // Primera ejecución de reconciliación
    val firstCount = dao.reconcilePendingNonCreditObligationsTransaction(referenceDateIso = "2026-12-04")
    assertEquals(1, firstCount)

    val obAfter = dao.getObligationById(ob.id)!!
    assertEquals("M-2026-12", obAfter.lastPaidKey)
    assertEquals(5, obAfter.paidInstallments)
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(obAfter, "2026-12-04", loan))

    val allMovsAfterFirst = dao.getAllMovementsList()
    assertEquals("No debe crear movimientos nuevos", 1, allMovsAfterFirst.size)
    assertEquals(ob.id, allMovsAfterFirst.single().obligationId)
    assertEquals(2_279_900L, dao.getAccountById(loan.id)!!.balanceCents)

    // Segunda ejecución de reconciliación (idempotente)
    val secondCount = dao.reconcilePendingNonCreditObligationsTransaction(referenceDateIso = "2026-12-04")
    assertEquals(0, secondCount)
    assertEquals(1, dao.getAllMovementsList().size)
    assertEquals(5, dao.getObligationById(ob.id)!!.paidInstallments)
    assertEquals("M-2026-12", dao.getObligationById(ob.id)!!.lastPaidKey)
  }

  @Test
  fun test7_uiLabelsAndVisibility_dashboardAbonarLabel_andAccountsBreakdownPendingVsPaid_andVersion623() {
    assertTrue("VERSION_CODE debe ser >= 13", BuildConfig.VERSION_CODE >= 13)
    assertTrue(
      "VERSION_NAME debe iniciar en 6.2.x y ser >= 6.2.3 (actual=${BuildConfig.VERSION_NAME})",
      BuildConfig.VERSION_NAME.startsWith("6.2.") && BuildConfig.VERSION_NAME >= "6.2.3"
    )

    val today = LocalDate.now()
    val tomorrow = today.plusDays(1)
    val todayIso = FinancialEngine.todayISO()

    val loan = buildCoppelLoan(id = "loan_ui").copy(paymentDueDay = tomorrow.dayOfMonth)
    val pendingOb = buildLoanObligation(
      id = "ob_ui",
      linkedAccountId = loan.id,
      dueDate = tomorrow.toString(),
      dayOfMonth = tomorrow.dayOfMonth,
      lastPaidKey = null
    )

    val metricsPending = FinancialEngine.computeMetrics(
      accounts = listOf(loan),
      movements = emptyList(),
      obligations = listOf(pendingOb),
      budgets = emptyList(),
      goals = emptyList()
    )

    var showAccounts by mutableStateOf(false)
    var isPaidState by mutableStateOf(false)

    composeRule.setContent {
      MaterialTheme {
        val currentOb = if (isPaidState) {
          pendingOb.copy(lastPaidKey = FinancialEngine.periodKey(pendingOb, tomorrow.toString()), paidInstallments = 5)
        } else {
          pendingOb
        }
        val state = FlujoUiState(
          accounts = listOf(loan),
          obligations = listOf(currentOb),
          metrics = if (isPaidState) {
            FinancialEngine.computeMetrics(listOf(loan), emptyList(), listOf(currentOb), emptyList(), emptyList())
          } else {
            metricsPending
          }
        )
        if (!showAccounts) {
          DashboardScreen(
            state = state,
            onNavigate = {},
            onOpenNewAccount = {},
            onOpenNewMovement = {},
            onLoadDemo = {},
            onConfirmObligation = {},
            onPayDebtAccount = {}
          )
        } else {
          AccountsScreen(
            state = state,
            onNewAccount = {},
            onEditAccount = {},
            onPayDebt = {},
            onAdjustBalance = {},
            onToggleStatus = {},
            onDeleteAccount = {},
            onConfirmObligation = {}
          )
        }
      }
    }

    composeRule.waitForIdle()
    // 1. En Inicio ("Próximos 14 días"): botón dice "Abonar" (no "Abonar TDC") para LOAN pendiente
    composeRule.onNodeWithTag("dashboard_abonar_debt_${pendingOb.id}")
      .performScrollTo()
      .assertIsDisplayed()
    composeRule.onNodeWithText("Abonar TDC", substring = true).assertDoesNotExist()
    composeRule.onNodeWithText("Abonar", substring = false).assertIsDisplayed()

    // 2. En Cuentas -> Préstamos -> Pendiente muestra etiqueta "Pendiente" + botón explícito "Confirmar"
    showAccounts = true
    composeRule.runOnIdle { }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("accounts_tab_loans").performScrollTo().performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithText("Pendiente", substring = false).assertExists()
    composeRule.onNodeWithTag("confirm_account_obligation_${pendingOb.id}")
      .assertExists()
      .assertTextEquals("Confirmar")

    // 3. Cuando la obligación queda cubierta este periodo (todayIso cubierto):
    // muestra "Cubierto" y NO muestra botón "Confirmar"
    isPaidState = true
    assertTrue(
      FinancialEngine.isObligationPaidThisPeriod(
        pendingOb.copy(lastPaidKey = FinancialEngine.periodKey(pendingOb, tomorrow.toString())),
        todayIso,
        loan
      )
    )
    composeRule.runOnIdle { }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Cubierto", substring = false).assertExists()
    composeRule.onNodeWithTag("confirm_account_obligation_${pendingOb.id}").assertDoesNotExist()
  }
}
