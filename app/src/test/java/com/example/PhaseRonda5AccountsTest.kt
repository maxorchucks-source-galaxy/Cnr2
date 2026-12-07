package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.local.AccountEntity
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.FinancialEngine
import com.example.ui.screens.AccountsScreen
import com.example.viewmodel.FlujoUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.roundToInt

/**
 * Ronda 5A — Tests matemáticos exactos del crédito ocupado por MSI y rediseño de Cuentas
 * con carrusel horizontal (`FlujoControl Pro 6.1.4`, `versionCode = 8`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseRonda5AccountsTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun makeAccount(
    id: String,
    name: String,
    type: String,
    balanceCents: Long = 0L,
    creditLimitCents: Long? = null,
    totalOriginalCents: Long? = null,
    monthlyPaymentCents: Long? = null,
    cutoffDay: Int? = null,
    paymentDueDay: Int? = null,
    aprBps: Int? = null,
    bankName: String = "",
    color: String = "#166534",
    status: String = "ACTIVE"
  ) = AccountEntity(
    id = id,
    name = name,
    bankName = bankName,
    type = type,
    balanceCents = balanceCents,
    totalOriginalCents = totalOriginalCents,
    monthlyPaymentCents = monthlyPaymentCents,
    creditLimitCents = creditLimitCents,
    cutoffDay = cutoffDay,
    paymentDueDay = paymentDueDay,
    aprBps = aprBps,
    color = color,
    status = status
  )

  private fun makeObligation(
    id: String,
    title: String,
    amountCents: Long,
    linkedAccountId: String?,
    type: String = "DEBT_INSTALLMENT",
    totalInstallments: Int? = null,
    paidInstallments: Int? = 0,
    done: Boolean = false,
    isCutoffNotice: Boolean = false,
    dueDate: String = "2026-12-02"
  ) = ObligationEntity(
    id = id,
    title = title,
    type = type,
    amountCents = amountCents,
    dueDate = dueDate,
    frequency = "MONTHLY",
    linkedAccountId = linkedAccountId,
    category = "Compras",
    totalInstallments = totalInstallments,
    paidInstallments = paidInstallments,
    done = done,
    isCutoffNotice = isCutoffNotice
  )

  @Test
  fun r5a_01_msiRemainingPrincipalCents_exactRulesAndExclusions() {
    val accId = "tdc_main"
    val obligations = listOf(
      // Válida: amount 1500.00, total 12, pagadas 3 -> 9 * 1500.00 = 13500.00
      makeObligation(
        id = "msi_valid",
        title = "Laptop 12 MSI",
        amountCents = 1500_00L,
        linkedAccountId = accId,
        totalInstallments = 12,
        paidInstallments = 3
      ),
      // Pagadas 12/12 -> 0
      makeObligation(
        id = "msi_fully_paid",
        title = "Audífonos pagados",
        amountCents = 500_00L,
        linkedAccountId = accId,
        totalInstallments = 12,
        paidInstallments = 12
      ),
      // done == true aunque falten cuotas -> 0
      makeObligation(
        id = "msi_done",
        title = "Silla liquidada",
        amountCents = 800_00L,
        linkedAccountId = accId,
        totalInstallments = 6,
        paidInstallments = 2,
        done = true
      ),
      // totalInstallments == null (ej. recordatorio automático Pago tarjeta X) -> 0
      makeObligation(
        id = "auto_card_payment",
        title = "Pago tarjeta TDC",
        amountCents = 2500_00L,
        linkedAccountId = accId,
        totalInstallments = null,
        paidInstallments = 0
      ),
      // isCutoffNotice == true aunque tenga installments -> 0
      makeObligation(
        id = "cutoff_notice",
        title = "Corte de tarjeta: TDC",
        amountCents = 1000_00L,
        linkedAccountId = accId,
        totalInstallments = 12,
        paidInstallments = 1,
        isCutoffNotice = true
      ),
      // Obligación de otra cuenta -> 0
      makeObligation(
        id = "other_account_msi",
        title = "TV otra tarjeta",
        amountCents = 2000_00L,
        linkedAccountId = "tdc_other",
        totalInstallments = 12,
        paidInstallments = 0
      ),
      // Tipo distinto a DEBT_INSTALLMENT -> 0
      makeObligation(
        id = "service_bill",
        title = "Streaming",
        type = "EXPENSE",
        amountCents = 300_00L,
        linkedAccountId = accId,
        totalInstallments = 12,
        paidInstallments = 1
      )
    )

    assertEquals(13500_00L, FinancialEngine.msiRemainingPrincipalCents(obligations, accId))
    assertEquals(0L, FinancialEngine.msiRemainingPrincipalCents(listOf(obligations[1]), accId))
    assertEquals(0L, FinancialEngine.msiRemainingPrincipalCents(listOf(obligations[2]), accId))
    assertEquals(0L, FinancialEngine.msiRemainingPrincipalCents(listOf(obligations[3]), accId))
    assertEquals(0L, FinancialEngine.msiRemainingPrincipalCents(listOf(obligations[4]), accId))
    assertEquals(0L, FinancialEngine.msiRemainingPrincipalCents(listOf(obligations[5]), accId))
  }

  @Test
  fun r5a_02_creditOccupiedAndAvailable_balancePlusMsi_exactUtilization() {
    val card = makeAccount(
      id = "tdc_1",
      name = "BBVA Azul",
      type = "CREDIT",
      balanceCents = 5000_00L,
      creditLimitCents = 20000_00L
    )
    val obligations = listOf(
      makeObligation(
        id = "msi_1",
        title = "Compra MSI",
        amountCents = 1500_00L,
        linkedAccountId = card.id,
        totalInstallments = 12,
        paidInstallments = 3
      )
    )

    // saldo 5000 + MSI 13500 = 18500; disponible 1500; uso 92.5%
    assertEquals(18500_00L, FinancialEngine.creditOccupiedCents(card, obligations))
    assertEquals(1500_00L, FinancialEngine.creditAvailableCents(card, obligations))
    assertEquals(92.5, FinancialEngine.creditUtilizationPct(card, obligations), 0.0001)
    assertEquals(92.5, FinancialEngine.creditDisplayUtilizationPct(card, obligations), 0.0001)
  }

  @Test
  fun r5a_03_payingOneMsiInstallmentFreesCreditAutomatically() {
    val card = makeAccount(
      id = "tdc_1",
      name = "BBVA Azul",
      type = "CREDIT",
      balanceCents = 5000_00L,
      creditLimitCents = 20000_00L
    )
    val beforePayment = listOf(
      makeObligation(
        id = "msi_1",
        title = "Compra MSI",
        amountCents = 1500_00L,
        linkedAccountId = card.id,
        totalInstallments = 12,
        paidInstallments = 3
      )
    )
    val afterPayment = listOf(
      beforePayment.first().copy(paidInstallments = 4)
    )

    assertEquals(13500_00L, FinancialEngine.msiRemainingPrincipalCents(beforePayment, card.id))
    assertEquals(18500_00L, FinancialEngine.creditOccupiedCents(card, beforePayment))

    // Con pagadas = 4 -> restante = 8 * 1500 = 12000 -> ocupado = 5000 + 12000 = 17000
    assertEquals(12000_00L, FinancialEngine.msiRemainingPrincipalCents(afterPayment, card.id))
    assertEquals(17000_00L, FinancialEngine.creditOccupiedCents(card, afterPayment))
    assertEquals(3000_00L, FinancialEngine.creditAvailableCents(card, afterPayment))
  }

  @Test
  fun r5a_04_overLimitCapsDisplayPctAt100ButKeepsRealAmounts() {
    val card = makeAccount(
      id = "tdc_over",
      name = "TDC Sobregirada",
      type = "CREDIT",
      balanceCents = 10000_00L,
      creditLimitCents = 20000_00L
    )
    val obligations = listOf(
      makeObligation(
        id = "msi_big",
        title = "Compra grande MSI",
        amountCents = 1500_00L,
        linkedAccountId = card.id,
        totalInstallments = 10,
        paidInstallments = 0
      )
    )

    // Ocupado real = 10000 + 15000 = 25000 con límite 20000
    assertEquals(25000_00L, FinancialEngine.creditOccupiedCents(card, obligations))
    assertEquals(0L, FinancialEngine.creditAvailableCents(card, obligations))
    assertEquals(125.0, FinancialEngine.creditUtilizationPct(card, obligations), 0.0001)
    assertEquals(100.0, FinancialEngine.creditDisplayUtilizationPct(card, obligations), 0.0001)
  }

  @Test
  fun r5a_05_computeMetrics_noDoubleCountingForDebtCardsAndNetWorth() {
    val credit = makeAccount(
      id = "tdc_1",
      name = "TDC Principal",
      type = "CREDIT",
      balanceCents = 5000_00L,
      creditLimitCents = 20000_00L
    )
    val debit = makeAccount(
      id = "deb_1",
      name = "Nómina",
      type = "DEBIT",
      balanceCents = 10000_00L
    )
    val msiObligation = makeObligation(
      id = "msi_1",
      title = "Laptop 12 MSI",
      amountCents = 1500_00L,
      linkedAccountId = credit.id,
      totalInstallments = 12,
      paidInstallments = 3
    )
    val goal = GoalEntity(
      id = "g1",
      name = "Fondo",
      targetCents = 20000_00L,
      savedCents = 2500_00L,
      deadline = "2027-01-01"
    )

    // Sin metas: patrimonio neto = 10000 - 18500 = -8500
    val metricsNoGoals = FinancialEngine.computeMetrics(
      accounts = listOf(credit, debit),
      movements = emptyList(),
      obligations = listOf(msiObligation),
      budgets = emptyList(),
      goals = emptyList()
    )
    assertEquals(18500.0, metricsNoGoals.debtCards, 0.001)
    assertEquals(18500.0, metricsNoGoals.debt, 0.001)
    assertEquals(-8500.0, metricsNoGoals.netWorth, 0.001)
    assertEquals(92.5, metricsNoGoals.utilization, 0.001)
    assertEquals(92.5, metricsNoGoals.displayUtilization, 0.001)

    // Con metas: patrimonio neto = 10000 - 18500 + 2500 = -6000
    val metricsWithGoal = FinancialEngine.computeMetrics(
      accounts = listOf(credit, debit),
      movements = emptyList(),
      obligations = listOf(msiObligation),
      budgets = emptyList(),
      goals = listOf(goal)
    )
    assertEquals(18500.0, metricsWithGoal.debtCards, 0.001)
    assertEquals(-6000.0, metricsWithGoal.netWorth, 0.001)
  }

  @Test
  fun r5a_06_realUserCase_storiTdcFromScreenshots() {
    val stori = makeAccount(
      id = "stori_tdc",
      name = "Stori tdc",
      bankName = "Stori",
      type = "CREDIT",
      balanceCents = 0L,
      creditLimitCents = 4300_00L,
      cutoffDay = 12,
      paymentDueDay = 4,
      aprBps = 9990,
      color = "#1B5E20"
    )
    val obligations = listOf(
      // Aviso de corte (excluido)
      makeObligation(
        id = "stori_cutoff",
        title = "Corte de tarjeta: Stori tdc",
        amountCents = 0L,
        linkedAccountId = stori.id,
        totalInstallments = null,
        paidInstallments = 0,
        isCutoffNotice = true,
        dueDate = "2026-12-12"
      ),
      // Recordatorio automático Pago tarjeta (excluido por totalInstallments == null)
      makeObligation(
        id = "stori_payment",
        title = "Pago tarjeta Stori tdc",
        amountCents = 0L,
        linkedAccountId = stori.id,
        totalInstallments = null,
        paidInstallments = 0,
        isCutoffNotice = false,
        dueDate = "2026-12-04"
      ),
      // 5 compras MSI exactas de las capturas del usuario:
      // 6 * 42.19 = 253.14 | 3 * 95.91 = 287.73 | 6 * 142.67 = 856.02
      // 4 * 128.15 = 512.60 | 4 * 67.95 = 271.80 -> Total exacto: 2,181.29
      makeObligation(
        id = "amz_1",
        title = "Amazon meses",
        amountCents = 42_19L,
        linkedAccountId = stori.id,
        totalInstallments = 9,
        paidInstallments = 3
      ),
      makeObligation(
        id = "amz_2",
        title = "Amazon meses 2",
        amountCents = 95_91L,
        linkedAccountId = stori.id,
        totalInstallments = 6,
        paidInstallments = 3
      ),
      makeObligation(
        id = "amz_3",
        title = "Amazon meses 3",
        amountCents = 142_67L,
        linkedAccountId = stori.id,
        totalInstallments = 9,
        paidInstallments = 3
      ),
      makeObligation(
        id = "amz_4",
        title = "Amazon meses 4",
        amountCents = 128_15L,
        linkedAccountId = stori.id,
        totalInstallments = 9,
        paidInstallments = 5
      ),
      makeObligation(
        id = "amz_5",
        title = "Amazon meses 5",
        amountCents = 67_95L,
        linkedAccountId = stori.id,
        totalInstallments = 9,
        paidInstallments = 5
      )
    )

    val msiCents = FinancialEngine.msiRemainingPrincipalCents(obligations, stori.id)
    val occupiedCents = FinancialEngine.creditOccupiedCents(stori, obligations)
    val availableCents = FinancialEngine.creditAvailableCents(stori, obligations)
    val displayPct = FinancialEngine.creditDisplayUtilizationPct(stori, obligations)

    assertEquals(2181_29L, msiCents)
    assertEquals(2181_29L, occupiedCents)
    assertEquals(2118_71L, availableCents)
    assertEquals(51, displayPct.roundToInt())

    val metrics = FinancialEngine.computeMetrics(
      accounts = listOf(stori),
      movements = emptyList(),
      obligations = obligations,
      budgets = emptyList(),
      goals = emptyList()
    )
    assertEquals(2181.29, metrics.debtCards, 0.001)
    assertEquals(2181.29, metrics.debt, 0.001)
    assertEquals(51, metrics.displayUtilization.roundToInt())
  }

  @Test
  fun r5a_07_loanAndDepartmentalCredit_doNotAddMsiToOccupiedDebt() {
    val loan = makeAccount(
      id = "loan_1",
      name = "Préstamo Auto",
      type = "LOAN",
      balanceCents = 80000_00L,
      totalOriginalCents = 120000_00L
    )
    val dept = makeAccount(
      id = "dept_1",
      name = "Liverpool",
      type = "DEPARTMENTAL_CREDIT",
      balanceCents = 6500_00L,
      creditLimitCents = 15000_00L
    )
    val deptLegacy = makeAccount(
      id = "dept_legacy",
      name = "Coppel",
      type = "CREDIT_DEPT",
      balanceCents = 3200_00L,
      creditLimitCents = 10000_00L
    )
    val obligations = listOf(
      makeObligation(
        id = "loan_inst",
        title = "Mensualidad Auto",
        amountCents = 5000_00L,
        linkedAccountId = loan.id,
        totalInstallments = 24,
        paidInstallments = 8
      ),
      makeObligation(
        id = "dept_inst",
        title = "Ropa Liverpool MSI",
        amountCents = 1000_00L,
        linkedAccountId = dept.id,
        totalInstallments = 6,
        paidInstallments = 1
      ),
      makeObligation(
        id = "dept_legacy_inst",
        title = "Mueble Coppel",
        amountCents = 400_00L,
        linkedAccountId = deptLegacy.id,
        totalInstallments = 12,
        paidInstallments = 4
      )
    )

    // Ninguno suma MSI a su saldo porque su saldo YA es la deuda total
    assertEquals(80000_00L, FinancialEngine.creditOccupiedCents(loan, obligations))
    assertEquals(6500_00L, FinancialEngine.creditOccupiedCents(dept, obligations))
    assertEquals(3200_00L, FinancialEngine.creditOccupiedCents(deptLegacy, obligations))

    val metrics = FinancialEngine.computeMetrics(
      accounts = listOf(loan, dept, deptLegacy),
      movements = emptyList(),
      obligations = obligations,
      budgets = emptyList(),
      goals = emptyList()
    )
    assertEquals(0.0, metrics.debtCards, 0.001)
    assertEquals(89700.0, metrics.debtLoans, 0.001)
    assertEquals(89700.0, metrics.debt, 0.001)
  }

  @Test
  fun r5a_08_accountsScreen_rendersCategorizedCarouselsStoriBreakdownAndHistory() {
    val debit = makeAccount(
      id = "deb_1",
      name = "Nómina BBVA",
      bankName = "BBVA",
      type = "DEBIT",
      balanceCents = 15000_00L,
      color = "#1D4ED8"
    )
    val stori = makeAccount(
      id = "stori_tdc",
      name = "Stori tdc",
      bankName = "Stori",
      type = "CREDIT",
      balanceCents = 0L,
      creditLimitCents = 4300_00L,
      cutoffDay = 12,
      paymentDueDay = 4,
      aprBps = 9990,
      color = "#1B5E20"
    )
    val liverpool = makeAccount(
      id = "dept_liv",
      name = "Liverpool",
      bankName = "Liverpool",
      type = "DEPARTMENTAL_CREDIT",
      balanceCents = 3000_00L,
      creditLimitCents = 10000_00L,
      color = "#BE185D"
    )
    val obligations = listOf(
      makeObligation(
        id = "stori_cutoff",
        title = "Corte de tarjeta: Stori tdc",
        amountCents = 0L,
        linkedAccountId = stori.id,
        totalInstallments = null,
        isCutoffNotice = true
      ),
      makeObligation(
        id = "amz_1",
        title = "Amazon meses",
        amountCents = 42_19L,
        linkedAccountId = stori.id,
        totalInstallments = 9,
        paidInstallments = 3
      ),
      makeObligation(
        id = "amz_2",
        title = "Amazon meses 2",
        amountCents = 95_91L,
        linkedAccountId = stori.id,
        totalInstallments = 6,
        paidInstallments = 3
      ),
      makeObligation(
        id = "amz_3",
        title = "Amazon meses 3",
        amountCents = 142_67L,
        linkedAccountId = stori.id,
        totalInstallments = 9,
        paidInstallments = 3
      ),
      makeObligation(
        id = "amz_4",
        title = "Amazon meses 4",
        amountCents = 128_15L,
        linkedAccountId = stori.id,
        totalInstallments = 9,
        paidInstallments = 5
      ),
      makeObligation(
        id = "amz_5",
        title = "Amazon meses 5",
        amountCents = 67_95L,
        linkedAccountId = stori.id,
        totalInstallments = 9,
        paidInstallments = 5
      ),
      makeObligation(
        id = "liv_msi",
        title = "Tenis Liverpool",
        amountCents = 500_00L,
        linkedAccountId = liverpool.id,
        totalInstallments = 6,
        paidInstallments = 2
      )
    )
    val movements = listOf(
      MovementEntity(
        id = "mov_1",
        type = "INCOME",
        title = "Quincena",
        amountCents = 15000_00L,
        date = "2026-11-15",
        accountId = debit.id,
        category = "Nómina"
      ),
      MovementEntity(
        id = "mov_2",
        type = "EXPENSE",
        title = "Supermercado",
        amountCents = 850_00L,
        date = "2026-11-18",
        accountId = stori.id,
        category = "Alimentación"
      )
    )

    val accounts = listOf(debit, stori, liverpool)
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

    composeRule.setContent {
      MaterialTheme {
        AccountsScreen(
          state = uiState,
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

    // Pestaña 0 (Débito y efectivo) activa inicialmente con su cabecera, carrusel e historial
    composeRule.onNodeWithTag("accounts_tab_row").assertExists()
    composeRule.onNodeWithTag("accounts_tab_debit_cash").assertExists()
    composeRule.onNodeWithTag("accounts_tab_credit").assertExists()
    composeRule.onNodeWithTag("accounts_section_header_debit_cash").assertExists()
    composeRule.onNodeWithTag("accounts_carousel_debit_cash").assertExists()

    // Historial con filtro "Todo" clickeable en la cuenta de débito activa
    composeRule.onNodeWithTag("history_filter_all_${debit.id}").assertExists().performClick()
    composeRule.onNodeWithTag("history_period_total_${debit.id}").assertExists()

    // Cambiar a la pestaña de Crédito para verificar el carrusel y desglose Stori tdc
    composeRule.onNodeWithTag("accounts_tab_credit").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("accounts_section_header_credit").assertExists()
    composeRule.onNodeWithTag("accounts_carousel_credit").assertExists()

    // Caso real Stori tdc: muestra desglose "Saldo $0.00 + Meses $2,181.29" y uso 51%
    composeRule.onNodeWithTag("credit_msi_breakdown_${stori.id}").assertExists()
    composeRule.onNodeWithText("Saldo \$0.00 + Meses \$2,181.29", substring = true).assertExists()
    composeRule.onNodeWithText("Uso de línea: 51%", substring = true).assertExists()

    // Ronda 6: ni el aviso de corte ni las MSI de tarjeta CREDIT tienen botón Confirmar; se paga desde "Pagar tarjeta"
    composeRule.onNodeWithTag("confirm_account_obligation_stori_cutoff").assertDoesNotExist()
    composeRule.onNodeWithTag("confirm_account_obligation_amz_1").assertDoesNotExist()
    composeRule.onNodeWithTag("pay_card_button_${stori.id}").assertExists()
  }

  @Test
  fun r5a_09_versionCodeAndVersionName_bumpedTo8And614() {
    assertTrue(BuildConfig.VERSION_CODE >= 10)
    val parts = BuildConfig.VERSION_NAME.split(".").mapNotNull { it.toIntOrNull() }
    assertTrue("VERSION_NAME debe ser 6.2.0 o superior (actual=${BuildConfig.VERSION_NAME})", parts.size >= 3 && (parts[0] > 6 || (parts[0] == 6 && parts[1] >= 2)))
    assertTrue(BuildConfig.APPLICATION_ID == "com.aistudio.flujocontrol.pro")
  }
}
