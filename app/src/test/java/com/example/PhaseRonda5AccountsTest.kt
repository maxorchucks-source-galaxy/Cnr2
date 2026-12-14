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
      balanceCents = 1418_97L,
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

    // Cambiar a la pestaña de Crédito para verificar el carrusel y tarjeta simple (Deuda total = $1,418.97, uso 33%)
    composeRule.onNodeWithTag("accounts_tab_credit").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("accounts_section_header_credit").assertExists()
    composeRule.onNodeWithTag("accounts_carousel_credit").assertExists()

    composeRule.onNodeWithTag("credit_occupied_amount_${stori.id}").assertExists()
    composeRule.onNodeWithText("Uso de línea: 33%", substring = true).assertExists()

    // Ni el aviso de corte ni las MSI de tarjeta CREDIT tienen botón Confirmar; se paga desde "Pagar tarjeta"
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
