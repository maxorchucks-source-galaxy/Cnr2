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
}
