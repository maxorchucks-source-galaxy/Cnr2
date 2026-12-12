package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.ObligationEntity
import com.example.data.security.AppLogger
import com.example.domain.FinancialEngine
import com.example.ui.screens.DashboardScreen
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Corrección v6.2.11 / versionCode 21 (BD v8):
 * Verifica que las obligaciones vencidas sin pagar (mensual, semanal, bimestral y única):
 * 1. Mantengan visible su fecha real vencida en `nextUnpaidDueDateIso` hasta confirmarse el pago.
 * 2. Se incluyan en `computeMetrics(...).overdue` y `next14`.
 * 3. Al pagarse con atraso desde `confirmObligation` / `periodKeyForPayment`, registren la clave
 *    del periodo vencido y avancen correctamente al siguiente periodo.
 * 4. Se muestren como "Vencido" con botones Confirmar/Abonar en UI y sin duplicar avisos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseCorreccionVencidos631Test {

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
  fun vencido_01_monthlyDue11_unpaidOnDec12AndDec28_showsDec11_andAdvancesAfterPayment() {
    val unpaidMonthly = ObligationEntity(
      id = "ob_m_11",
      title = "Renta departamento",
      type = "EXPENSE",
      category = "Vivienda",
      amountCents = 8500_00L,
      frequency = "MONTHLY",
      dayOfMonth = 11,
      dueDate = null,
      lastPaidKey = null,
      done = false
    )

    assertEquals(
      "Mensual día 11 sin pagar al 12 dic debe seguir marcando 2026-12-11",
      "2026-12-11",
      FinancialEngine.nextUnpaidDueDateIso(unpaidMonthly, referenceDateIso = "2026-12-12")
    )
    assertEquals(
      "Mensual día 11 sin pagar a fin de mes (28 dic) debe seguir exigiendo 2026-12-11",
      "2026-12-11",
      FinancialEngine.nextUnpaidDueDateIso(unpaidMonthly, referenceDateIso = "2026-12-28")
    )

    val paidNov = unpaidMonthly.copy(lastPaidKey = "M-2026-11")
    assertEquals(
      "Pagada solo hasta noviembre, al 12 dic debe seguir exigiendo 2026-12-11",
      "2026-12-11",
      FinancialEngine.nextUnpaidDueDateIso(paidNov, referenceDateIso = "2026-12-12")
    )

    val explicitDecDue = unpaidMonthly.copy(dueDate = "2026-12-11")
    assertEquals(
      "Con dueDate 2026-12-11 sin pagar incluso en enero debe seguir marcando 2026-12-11",
      "2026-12-11",
      FinancialEngine.nextUnpaidDueDateIso(explicitDecDue, referenceDateIso = "2027-01-05")
    )

    val paidDec = unpaidMonthly.copy(lastPaidKey = "M-2026-12")
    assertEquals(
      "Tras cubrir M-2026-12, el próximo vencimiento debe avanzar a 2027-01-11",
      "2027-01-11",
      FinancialEngine.nextUnpaidDueDateIso(paidDec, referenceDateIso = "2026-12-12")
    )
  }

  @Test
  fun vencido_02_weeklyDueMonday_unpaidOnTuesdayAndSunday_showsMissedMonday_andAdvancesAfterPayment() {
    // 2026-12-07 es lunes (dayOfWeek = 1 en esquema 0=Dom..6=Sáb), 2026-12-08 es martes
    val weeklyMon = ObligationEntity(
      id = "ob_w_mon",
      title = "Clase semanal",
      type = "EXPENSE",
      category = "Educación",
      amountCents = 400_00L,
      frequency = "WEEKLY",
      dayOfWeek = 1,
      dueDate = null,
      lastPaidKey = null,
      done = false
    )

    assertEquals(
      "Semanal del lunes 7 sin pagar el martes 8 debe mostrar 2026-12-07, no 2026-12-14",
      "2026-12-07",
      FinancialEngine.nextUnpaidDueDateIso(weeklyMon, referenceDateIso = "2026-12-08")
    )

    val paidPrevWeek = weeklyMon.copy(lastPaidKey = "W-2026-11-29")
    assertEquals(
      "Pagada semana anterior (W-2026-11-29), al domingo 13 dic debe seguir mostrando lunes 7 vencido",
      "2026-12-07",
      FinancialEngine.nextUnpaidDueDateIso(paidPrevWeek, referenceDateIso = "2026-12-13")
    )

    val paidDec07Week = weeklyMon.copy(lastPaidKey = "W-2026-12-06")
    assertEquals(
      "Tras pagar W-2026-12-06, debe avanzar al lunes siguiente 2026-12-14",
      "2026-12-14",
      FinancialEngine.nextUnpaidDueDateIso(paidDec07Week, referenceDateIso = "2026-12-08")
    )
  }

  @Test
  fun vencido_03_bimonthlyUnpaidPastDue_staysOnUnpaidBimester_andAdvancesAfterPayment() {
    val bimonthly = ObligationEntity(
      id = "ob_bi_11",
      title = "Luz CFE",
      type = "EXPENSE",
      category = "Servicios",
      amountCents = 920_00L,
      frequency = "BIMONTHLY",
      dayOfMonth = 11,
      anchorMonth = 12,
      dueDate = null,
      lastPaidKey = null,
      done = false
    )

    assertEquals(
      "Bimestral del 11 dic sin pagar el 12 dic debe mostrar 2026-12-11",
      "2026-12-11",
      FinancialEngine.nextUnpaidDueDateIso(bimonthly, referenceDateIso = "2026-12-12")
    )
    assertEquals(
      "En mes intermedio (enero 2027) sin haber pagado diciembre debe seguir exigiendo 2026-12-11",
      "2026-12-11",
      FinancialEngine.nextUnpaidDueDateIso(bimonthly, referenceDateIso = "2027-01-05")
    )

    val paidKeyDec = FinancialEngine.periodKey(bimonthly, "2026-12-11")
    val paidBimonthly = bimonthly.copy(lastPaidKey = paidKeyDec)
    assertEquals(
      "Tras pagar el bimestre de diciembre debe avanzar a febrero 2027-02-11",
      "2027-02-11",
      FinancialEngine.nextUnpaidDueDateIso(paidBimonthly, referenceDateIso = "2026-12-12")
    )
  }

  @Test
  fun vencido_04_computeMetrics_putsUnpaidPastMonthlyIntoOverdueAndNext14_andClearsWhenPaid() {
    val debit = AccountEntity(
      id = "acc_deb",
      name = "Débito",
      type = "DEBIT",
      balanceCents = 10000_00L
    )
    val obUnpaid = ObligationEntity(
      id = "ob_internet",
      title = "Internet",
      type = "EXPENSE",
      category = "Servicios",
      amountCents = 699_00L,
      frequency = "MONTHLY",
      dayOfMonth = 11,
      lastPaidKey = null,
      done = false
    )
    val cutoffNoticePast = ObligationEntity(
      id = "ob_cutoff",
      title = "Corte tarjeta",
      type = "EXPENSE",
      category = "Tarjetas",
      amountCents = 0L,
      frequency = "MONTHLY",
      dayOfMonth = 10,
      isCutoffNotice = true,
      done = false
    )

    val metricsUnpaid = FinancialEngine.computeMetrics(
      accounts = listOf(debit),
      movements = emptyList(),
      obligations = listOf(obUnpaid, cutoffNoticePast),
      budgets = emptyList(),
      goals = emptyList(),
      referenceDateIso = "2026-12-12"
    )

    assertEquals(1, metricsUnpaid.overdue.size)
    assertEquals("ob_internet", metricsUnpaid.overdue.first().obligation.id)
    assertEquals("2026-12-11", metricsUnpaid.overdue.first().due)
    assertEquals(-1, metricsUnpaid.overdue.first().days)
    assertFalse(metricsUnpaid.overdue.first().paid)
    assertTrue(
      "La obligación vencida sin pagar debe permanecer en next14 hasta cubrirse",
      metricsUnpaid.next14.any { it.obligation.id == "ob_internet" && it.due == "2026-12-11" }
    )

    val obPaid = obUnpaid.copy(lastPaidKey = "M-2026-12")
    val metricsPaid = FinancialEngine.computeMetrics(
      accounts = listOf(debit),
      movements = emptyList(),
      obligations = listOf(obPaid, cutoffNoticePast),
      budgets = emptyList(),
      goals = emptyList(),
      referenceDateIso = "2026-12-12"
    )

    assertTrue("Tras marcar M-2026-12 como pagada, overdue debe vaciarse", metricsPaid.overdue.isEmpty())
    assertFalse(metricsPaid.next14.any { it.obligation.id == "ob_internet" })
    assertTrue(
      "Al cubrir el pago vencido debe subir el puntaje de puntualidad",
      metricsPaid.scoreBreakdown.pillarPunctuality > metricsUnpaid.scoreBreakdown.pillarPunctuality
    )
  }

  @Test
  fun vencido_05_confirmObligationOnDec12_forDec11Due_recordsM202612AndAdvancesToJan11() = runBlocking {
    val ob = ObligationEntity(
      id = "ob_loan_month",
      title = "Mensualidad Préstamo",
      type = "EXPENSE",
      category = "Préstamos",
      amountCents = 1200_00L,
      frequency = "MONTHLY",
      dayOfMonth = 11,
      lastPaidKey = "M-2026-11",
      done = false
    )

    // Verificación directa de las funciones intactas del motor
    assertEquals("2026-12-11", FinancialEngine.dueDateForPaymentPeriodKey(ob, "2026-12-12"))
    assertEquals("M-2026-12", FinancialEngine.periodKeyForPayment(ob, "2026-12-12"))

    val dao = db.dao()
    dao.upsertAccount(
      AccountEntity(
        id = "acc_cash_pay",
        name = "Cuenta Nómina",
        type = "DEBIT",
        balanceCents = 5000_00L
      )
    )
    dao.upsertObligation(ob)

    val vm = MainViewModel(dao, context)
    vm.confirmObligation(
      obligation = ob,
      accountId = "acc_cash_pay",
      date = "2026-12-12"
    )

    var updatedOb: ObligationEntity? = null
    for (attempt in 0 until 40) {
      delay(50)
      val candidate = dao.getObligationById("ob_loan_month")
      if (candidate?.lastPaidKey == "M-2026-12") {
        updatedOb = candidate
        break
      }
    }

    assertEquals("M-2026-12", updatedOb?.lastPaidKey)
    val movements = dao.getAllMovementsList()
    assertEquals(1, movements.size)
    assertEquals("2026-12-12", movements.first().date)
    assertEquals(1200_00L, movements.first().amountCents)
    assertEquals(3800_00L, dao.getAccountById("acc_cash_pay")?.balanceCents)
    assertEquals(
      "2027-01-11",
      FinancialEngine.nextUnpaidDueDateIso(updatedOb!!, referenceDateIso = "2026-12-12")
    )
  }

  @Test
  fun vencido_06_onceUnpaidPastDue_staysOverdueAndPendingUntilDone() {
    val onceOb = ObligationEntity(
      id = "ob_once_11",
      title = "Renovación anual",
      type = "EXPENSE",
      category = "Servicios",
      amountCents = 550_00L,
      frequency = "ONCE",
      dueDate = "2026-12-11",
      done = false
    )

    assertEquals(
      "2026-12-11",
      FinancialEngine.nextUnpaidDueDateIso(onceOb, referenceDateIso = "2026-12-12")
    )
    assertFalse(FinancialEngine.isObligationPaidThisPeriod(onceOb, referenceDateIso = "2026-12-12"))

    val metrics = FinancialEngine.computeMetrics(
      accounts = listOf(AccountEntity(id = "a1", name = "Efectivo", type = "CASH", balanceCents = 2000_00L)),
      movements = emptyList(),
      obligations = listOf(onceOb),
      budgets = emptyList(),
      goals = emptyList(),
      referenceDateIso = "2026-12-12"
    )
    assertEquals(1, metrics.overdue.size)
    assertEquals(-1, metrics.overdue.first().days)
  }

  @Test
  fun vencido_07_reminderDedup_uiOverdueVisibility_andVersionMetadata() {
    val yesterday = FinancialEngine.todayLocalDate().minusDays(1)
    val yesterdayIso = yesterday.format(DateTimeFormatter.ISO_LOCAL_DATE)
    val shortYesterday = FinancialEngine.formatShortDayMonth(yesterdayIso)

    val loanAcc = AccountEntity(
      id = "acc_loan_1",
      name = "Préstamo Auto",
      type = "LOAN",
      balanceCents = 15000_00L
    )
    val obOverdue = ObligationEntity(
      id = "ob_ui_overdue",
      title = "Mensualidad Auto",
      type = "DEBT_INSTALLMENT",
      category = "Transporte",
      amountCents = 2500_00L,
      frequency = "MONTHLY",
      dayOfMonth = yesterday.dayOfMonth,
      dueDate = yesterdayIso,
      linkedAccountId = loanAcc.id,
      totalInstallments = 12,
      paidInstallments = 2,
      done = false
    )

    val prefs = context.getSharedPreferences("flujo_notified_periods", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    assertTrue(
      "Primer aviso por periodo vencido debe permitirse",
      ReminderNotificationWorker.markAndCheckShouldNotifyThisPeriod(context, obOverdue)
    )
    assertFalse(
      "Segundo aviso por el mismo vencimiento vencido debe deduplicarse",
      ReminderNotificationWorker.markAndCheckShouldNotifyThisPeriod(context, obOverdue)
    )

    val computedMetrics = FinancialEngine.computeMetrics(
      accounts = listOf(loanAcc),
      movements = emptyList(),
      obligations = listOf(obOverdue),
      budgets = emptyList(),
      goals = emptyList()
    )
    val uiState = FlujoUiState(
      accounts = listOf(loanAcc),
      obligations = listOf(obOverdue),
      metrics = computedMetrics
    )

    var showObligations by androidx.compose.runtime.mutableStateOf(true)
    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        if (showObligations) {
          ObligationsScreen(
            state = uiState,
            onNewObligation = {},
            onEditObligation = {},
            onDeleteObligation = {},
            onConfirmObligation = {}
          )
        } else {
          DashboardScreen(
            state = uiState,
            onNavigate = {},
            onOpenNewAccount = {},
            onOpenNewMovement = {},
            onLoadDemo = {},
            onConfirmObligation = {},
            onPayDebtAccount = {}
          )
        }
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Atrasado • hace 1d").assertIsDisplayed()
    composeRule.onNodeWithText("Vencido el $shortYesterday", substring = true).assertIsDisplayed()
    composeRule.onNodeWithTag("confirm_obligation_${obOverdue.id}").assertIsDisplayed()
    composeRule.onNodeWithTag("abonar_obligation_${obOverdue.id}").assertIsDisplayed()

    showObligations = false
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("dashboard_overdue_banner").assertIsDisplayed()

    assertEquals(21, BuildConfig.VERSION_CODE)
    assertEquals("6.2.11", BuildConfig.VERSION_NAME)
    assertEquals(8, FlujoControlDatabase.CURRENT_VERSION)
  }
}
