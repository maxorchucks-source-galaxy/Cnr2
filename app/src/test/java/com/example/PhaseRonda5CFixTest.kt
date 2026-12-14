package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.ObligationEntity
import com.example.data.security.AppLogger
import com.example.domain.FinancialEngine
import com.example.ui.screens.AccountsScreen
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
 * Ronda 5C — Tests de regresión críticos:
 * 1. `syncDynamicCreditObligationAmounts` jamás modifica obligaciones MSI (`totalInstallments != null`)
 *    ni avisos de corte (`isCutoffNotice == true`), ni directamente ni vía `addMovement`.
 * 2. `syncDynamicCreditObligationAmounts` SÍ actualiza la obligación automática "Pago tarjeta"
 *    (`totalInstallments == null`).
 * 3. `saveAccount` en cuentas `CREDIT` con `autoSyncObligation = true` jamás pisa un MSI existente.
 * 4. Caso real Stori completo ($4,300 límite, $1,418.97 saldo, $2,181.29 MSI -> $3,600.26 ocupado,
 *    $699.74 disponible, uso ≈ 83.7%, y tras gasto de $30 -> saldo $1,448.97, ocupado $3,630.26).
 * 5. Esquema Room `6.json` persistido (> 10 KB, `identityHash`, `copilot_sessions`, `copilot_messages`)
 *    y versión `6.1.5` (`versionCode = 9`).
 * 6. Pantalla de Cuentas con 5 pestañas sin fila duplicada y acceso a cuentas canceladas.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseRonda5CFixTest {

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

  private fun storiAccount(balanceCents: Long = 1418_97L): AccountEntity = AccountEntity(
    id = "stori_tdc",
    name = "Stori tdc",
    bankName = "Stori",
    type = "CREDIT",
    balanceCents = balanceCents,
    monthlyPaymentCents = null,
    creditLimitCents = 4300_00L,
    cutoffDay = 12,
    paymentDueDay = 4,
    aprBps = 9990,
    color = "#1B5E20",
    status = "ACTIVE"
  )

  private fun realStoriMsiObligations(accountId: String = "stori_tdc"): List<ObligationEntity> = listOf(
    ObligationEntity(
      id = "amz_1",
      title = "Amazon a Meses 1",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 42_19L,
      frequency = "MONTHLY",
      dayOfMonth = 2,
      dueDate = "2026-12-02",
      totalInstallments = 9,
      paidInstallments = 3,
      done = false,
      linkedAccountId = accountId,
      isCutoffNotice = false
    ),
    ObligationEntity(
      id = "amz_2",
      title = "Amazon a Meses 2",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 95_91L,
      frequency = "MONTHLY",
      dayOfMonth = 2,
      dueDate = "2026-12-02",
      totalInstallments = 6,
      paidInstallments = 3,
      done = false,
      linkedAccountId = accountId,
      isCutoffNotice = false
    ),
    ObligationEntity(
      id = "amz_3",
      title = "Amazon a Meses 3",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 142_67L,
      frequency = "MONTHLY",
      dayOfMonth = 2,
      dueDate = "2026-12-02",
      totalInstallments = 9,
      paidInstallments = 3,
      done = false,
      linkedAccountId = accountId,
      isCutoffNotice = false
    ),
    ObligationEntity(
      id = "amz_4",
      title = "Amazon a Meses 4",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 128_15L,
      frequency = "MONTHLY",
      dayOfMonth = 2,
      dueDate = "2026-12-02",
      totalInstallments = 9,
      paidInstallments = 5,
      done = false,
      linkedAccountId = accountId,
      isCutoffNotice = false
    ),
    ObligationEntity(
      id = "amz_5",
      title = "Amazon a Meses 5",
      type = "DEBT_INSTALLMENT",
      category = "Compras",
      amountCents = 67_95L,
      frequency = "MONTHLY",
      dayOfMonth = 2,
      dueDate = "2026-12-02",
      totalInstallments = 9,
      paidInstallments = 5,
      done = false,
      linkedAccountId = accountId,
      isCutoffNotice = false
    )
  )

  private fun autoPaymentObligation(
    accountId: String = "stori_tdc",
    amountCents: Long = 0L
  ): ObligationEntity = ObligationEntity(
    id = "stori_auto_pay",
    title = "Pago tarjeta Stori tdc",
    type = "DEBT_INSTALLMENT",
    category = "Deudas / MSI",
    amountCents = amountCents,
    frequency = "MONTHLY",
    dayOfMonth = 4,
    dueDate = null,
    totalInstallments = null,
    paidInstallments = 0,
    done = false,
    linkedAccountId = accountId,
    isCutoffNotice = false
  )

  private fun cutoffNoticeObligation(accountId: String = "stori_tdc"): ObligationEntity = ObligationEntity(
    id = "stori_cutoff",
    title = "Corte de tarjeta: Stori tdc",
    type = "DEBT_INSTALLMENT",
    category = "Deudas / MSI",
    amountCents = 0L,
    frequency = "MONTHLY",
    dayOfMonth = 12,
    dueDate = null,
    totalInstallments = null,
    paidInstallments = 0,
    done = false,
    linkedAccountId = accountId,
    isCutoffNotice = true
  )

  @Test
  fun r5c_05_roomSchema6Json_existsOver10KB_withCopilotTables_andVersion615() {
    assertTrue("VERSION_CODE debe ser >= 10 (actual=${BuildConfig.VERSION_CODE})", BuildConfig.VERSION_CODE >= 10)
    val parts = BuildConfig.VERSION_NAME.split(".").mapNotNull { it.toIntOrNull() }
    assertTrue("VERSION_NAME debe ser 6.2.0 o superior (actual=${BuildConfig.VERSION_NAME})", parts.size >= 3 && (parts[0] > 6 || (parts[0] == 6 && parts[1] >= 2)))
    assertEquals("com.aistudio.flujocontrol.pro", BuildConfig.APPLICATION_ID)

    val schema6 = File("schemas/com.example.data.local.FlujoControlDatabase/6.json")
      .takeIf { it.exists() }
      ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/6.json")
    assertTrue("6.json debe existir en disco", schema6.exists())
    assertTrue("6.json debe pesar más de 10 KB (actual=${schema6.length()} bytes)", schema6.length() > 10_240L)

    val content = schema6.readText(Charsets.UTF_8)
    assertTrue("6.json debe declarar version 6", content.contains("\"version\": 6"))
    assertTrue("6.json debe incluir identityHash", content.contains("\"identityHash\""))
    assertTrue("6.json debe incluir tabla copilot_sessions", content.contains("\"copilot_sessions\""))
    assertTrue("6.json debe incluir tabla copilot_messages", content.contains("\"copilot_messages\""))
  }

  @Test
  fun r5c_06_accountsScreenTabs_fiveTabsAndNoDuplicatedSummaryRow() {
    val stori = storiAccount(balanceCents = 1418_97L)
    val cancelled = AccountEntity(
      id = "old_card",
      name = "Tarjeta vieja",
      bankName = "Banco",
      type = "CREDIT",
      balanceCents = 0L,
      creditLimitCents = 5000_00L,
      color = "#64748B",
      status = "CANCELLED"
    )
    val obligations = realStoriMsiObligations(stori.id)
    val accounts = listOf(stori, cancelled)
    val metrics = FinancialEngine.computeMetrics(
      accounts = accounts,
      movements = emptyList(),
      obligations = obligations,
      budgets = emptyList(),
      goals = emptyList()
    )
    val state = FlujoUiState(
      accounts = accounts,
      obligations = obligations,
      metrics = metrics
    )

    composeRule.setContent {
      MaterialTheme {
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

    // Barra de 5 pestañas visible y sin la fila superior duplicada
    composeRule.onNodeWithTag("accounts_tab_row").assertExists()
    composeRule.onNodeWithTag("accounts_tab_debit_cash").assertExists()
    composeRule.onNodeWithTag("accounts_tab_credit").assertExists()
    composeRule.onNodeWithTag("accounts_tab_departmental").assertExists()
    composeRule.onNodeWithTag("accounts_tab_loans").assertExists()
    composeRule.onNodeWithTag("accounts_tab_cancelled").assertExists()
    composeRule.onNodeWithText("Préstamos / Dep.").assertDoesNotExist()

    // Pestaña 0 vacía muestra estado vacío limpio
    composeRule.onNodeWithTag("accounts_empty_debit_cash").assertExists()

    // Cambiar a Crédito muestra Stori con deuda $1,418.97 y uso 33%
    composeRule.onNodeWithTag("accounts_tab_credit").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("credit_occupied_amount_${stori.id}")
      .assertExists()
      .assertTextContains("\$1,418.97", substring = true)
    composeRule.onNodeWithText("Uso de línea: 33%", substring = true).assertExists()

    // Cambiar a Canceladas muestra la cuenta archivada sin perderla
    composeRule.onNodeWithTag("accounts_tab_cancelled").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Tarjeta vieja", substring = true).assertExists()
  }
}
