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
import com.example.ui.screens.AccountsScreen
import com.example.ui.screens.ObligationsScreen
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Pruebas conservadas de Ronda 6 tras simplificación manual de tarjetas en v6.2.17:
 * - Cálculo de periodo de pago adelantado (`periodKeyForPayment`)
 * - UI sin botón Confirmar en obligaciones CREDIT (manteniendo Confirmar en LOAN) y esquemas Room 6/7.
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
  fun r6_04_earlyPayment_usesDueDatePeriodKey_andRemainsCoveredOnDueDate() {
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

    val paidDec = autoPayment.copy(lastPaidKey = "M-2026-12")
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(paidDec, "2026-11-20", card))
    assertTrue(FinancialEngine.isObligationPaidThisPeriod(paidDec, "2026-12-04", card))
    assertFalse(FinancialEngine.isObligationPaidThisPeriod(paidDec, "2027-01-04", card))

    val autoNoDueDate = autoPayment.copy(id = "stori_auto_no_due", dueDate = null, lastPaidKey = null)
    val computedKeyNoDue = FinancialEngine.periodKeyForPayment(
      ob = autoNoDueDate,
      paymentDateIso = "2026-11-20",
      cardCutoffDay = card.cutoffDay
    )
    assertEquals("Sin dueDate explícito pero tras el corte del día 12 debe resolver M-2026-12", "M-2026-12", computedKeyNoDue)
  }

  @Test
  fun r6_05_roomSchemas6And7Over10Kb_andCreditMsiHasNoConfirmButton() {
    val schema6 = File("schemas/com.example.data.local.FlujoControlDatabase/6.json")
      .takeIf { it.exists() } ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/6.json")
    val schema7 = File("schemas/com.example.data.local.FlujoControlDatabase/7.json")
      .takeIf { it.exists() } ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/7.json")
    assertTrue("6.json debe existir y pesar > 10 KB", schema6.exists() && schema6.length() > 10_240L)
    assertTrue("7.json debe existir y pesar > 10 KB", schema7.exists() && schema7.length() > 10_240L)

    val stori = creditCard(id = "stori_tdc", balanceCents = 0L, limitCents = 4_300_00L, cutoffDay = 12, paymentDueDay = 4)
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
    val accounts = listOf(stori, loan)
    val obligations = listOf(creditMsi, loanOb)
    val uiState = FlujoUiState(
      accounts = accounts,
      obligations = obligations,
      metrics = FinancialEngine.computeMetrics(accounts, emptyList(), obligations, emptyList(), emptyList())
    )

    composeRule.setContent {
      MaterialTheme {
        ObligationsScreen(
          state = uiState,
          onNewObligation = {},
          onEditObligation = {},
          onDeleteObligation = {},
          onConfirmObligation = {},
          onPayDebtAccount = {}
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("confirm_obligation_${creditMsi.id}").assertDoesNotExist()
    composeRule.onNodeWithTag("confirm_obligation_${loanOb.id}").assertExists()
  }
}
