package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.local.NotificationLogEntity
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.data.security.SecurityAuditLogger
import com.example.domain.FinancialEngine
import com.example.domain.FinancialMetrics
import com.example.domain.HomePrivacyAndSummaryFormatter
import com.example.ui.screens.AccountsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.NotificationsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.formatNotificationDayHeader
import com.example.ui.screens.formatRelativeNotificationTime
import com.example.ui.screens.groupNotificationsByDay
import com.example.ui.screens.sortNotificationsDescending
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.ExchangeRatesState
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
 * Ronda 1 (base 6.2.5 / BD v8):
 * - Privacidad en Inicio (hideAmountsOnHome persistente + ojo + switch en Ajustes)
 * - Encabezado TopAppBar completo en 360dp y 400dp + píldoras de 2 líneas hasta 7 dígitos
 * - Campana en esquina superior derecha con badge "9+" máx.
 * - Orden cronológico descendente de notificaciones, agrupación Hoy/Ayer/Fecha y diálogo compacto
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h900dp-xhdpi")
class PhaseRonda626Ronda1Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase
  private val activeCollectorJobs = mutableListOf<Job>()

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
    context.getSharedPreferences(ReminderNotificationWorker.PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
    AiCredentialsRepository(context).clearAllApiKeys()
    FlujoControlDatabase.resetInstanceForTests()
    AppLogger.initialize(context)
    AppLogger.clearLogs(context)
    AppLogger.flushForTests()
    SecurityAuditLogger.clearEvents()
    db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
  }

  @After
  fun tearDown() {
    activeCollectorJobs.forEach { it.cancel() }
    activeCollectorJobs.clear()
    db.close()
    FlujoControlDatabase.resetInstanceForTests()
  }

  private fun activateUiState(vm: MainViewModel) {
    val job = CoroutineScope(Dispatchers.Main.immediate).launch {
      vm.uiState.collect {}
    }
    activeCollectorJobs += job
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

  // =========================================================================
  // 1. Formateo oculto vs normal + alcance solo Inicio (no Cuentas)
  // =========================================================================

  @Test
  fun test1_homePrivacyFormatting_masksHomeSummaryOnly_andLeavesAccountsVisible() {
    assertEquals(
      "$ ••••••",
      HomePrivacyAndSummaryFormatter.formatHomeAmount(15420.50, hideAmounts = true, includeDecimals = true)
    )
    assertEquals(
      FinancialEngine.money(15420.50),
      HomePrivacyAndSummaryFormatter.formatHomeAmount(15420.50, hideAmounts = false, includeDecimals = true)
    )
    assertEquals(
      "LIQUIDEZ HOY: $ ••••••",
      HomePrivacyAndSummaryFormatter.formatLabeledHomeAmount("LIQUIDEZ HOY", 15420.50, hideAmounts = true)
    )
    assertEquals(
      "DEUDA TOTAL: ${FinancialEngine.money0(3200.0)}",
      HomePrivacyAndSummaryFormatter.formatLabeledHomeAmount("DEUDA TOTAL", 3200.0, hideAmounts = false, includeDecimals = false)
    )
    assertEquals(
      "DISPONIBLE HOY\n$ ••••••",
      HomePrivacyAndSummaryFormatter.composeSummaryPillText("DISPONIBLE HOY", 15420.50, hideAmounts = true)
    )

    val sampleAccount = AccountEntity(
      id = "acc_1",
      name = "Nómina BBVA",
      type = "DEBIT",
      balanceCents = 1542050L,
      creditLimitCents = 0L,
      aprBps = 0,
      status = "ACTIVE"
    )
    val hiddenHomeState = FlujoUiState(
      accounts = listOf(sampleAccount),
      metrics = FinancialMetrics(
        liquid = 15420.50,
        debt = 3200.0,
        debtCards = 3200.0,
        incM = 22000.0,
        expM = 6579.50,
        netWorth = 12220.50,
        projectedEOM = 14000.0,
        score = 82,
        activeAccounts = listOf(sampleAccount)
      ),
      hideAmountsOnHome = true
    )

    var showAccounts by mutableStateOf(false)
    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        Box(modifier = Modifier.width(360.dp).fillMaxSize()) {
          if (!showAccounts) {
            DashboardScreen(
              state = hiddenHomeState,
              onNavigate = {},
              onOpenNewAccount = {},
              onOpenNewMovement = {},
              onLoadDemo = {},
              onConfirmObligation = {},
              onPayDebtAccount = {},
              onToggleHideAmountsOnHome = {}
            )
          } else {
            AccountsScreen(
              state = hiddenHomeState,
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
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("dashboard_kpi_liquid_value").assertTextEquals("$ ••••••")
    composeRule.onNodeWithTag("dashboard_kpi_debt_value").assertTextEquals("$ ••••••")
    composeRule.onNodeWithTag("dashboard_kpi_flow_value").assertTextEquals("$ ••••••")
    composeRule.onNodeWithTag("dashboard_kpi_patrimony_label").assertTextEquals("Patrimonio $ ••••••")
    composeRule.onNodeWithText("LIQUIDEZ HOY").assertIsDisplayed()
    composeRule.onNodeWithText("DEUDA TOTAL").assertIsDisplayed()
    composeRule.onNodeWithText("FLUJO DEL MES").assertIsDisplayed()
    composeRule.onNodeWithText("SALUD FINANCIERA").assertIsDisplayed()

    // En Cuentas los saldos reales siguen visibles aunque hideAmountsOnHome = true
    showAccounts = true
    composeRule.waitForIdle()
    composeRule.onAllNodesWithText(FinancialEngine.money(15420.50), substring = true).onFirst().assertIsDisplayed()
  }

  // =========================================================================
  // 2. Persistencia de hideAmountsOnHome y sincronización ojo <-> Ajustes
  // =========================================================================

  @Test
  fun test2_hideAmountsOnHome_persistsAcrossViewModels_andSyncsBetweenEyeAndSettings() {
    val vm1 = MainViewModel(db.dao(), context)
    activateUiState(vm1)
    assertTrue(awaitCondition { !vm1.uiState.value.isDbLoading })
    assertFalse("Por defecto hideAmountsOnHome debe ser false", vm1.uiState.value.hideAmountsOnHome)

    // Activar desde toggle (botón ojo)
    vm1.toggleHideAmountsOnHome()
    assertTrue(awaitCondition { vm1.uiState.value.hideAmountsOnHome })

    // Nueva instancia simula reinicio de app -> debe recordar true
    val vm2 = MainViewModel(db.dao(), context)
    activateUiState(vm2)
    assertTrue(awaitCondition { !vm2.uiState.value.isDbLoading && vm2.uiState.value.hideAmountsOnHome })

    // Apagar desde setter (switch de Ajustes) y validar nueva instancia
    vm2.setHideAmountsOnHome(false)
    assertTrue(awaitCondition { !vm2.uiState.value.hideAmountsOnHome })

    val vm3 = MainViewModel(db.dao(), context)
    activateUiState(vm3)
    assertTrue(awaitCondition { !vm3.uiState.value.isDbLoading })
    assertFalse(vm3.uiState.value.hideAmountsOnHome)

    // Verificar sincronización UI real: tocar ojo en Dashboard y ver switch ON en Settings
    var showSettings by mutableStateOf(false)
    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        val uiState by vm3.uiState.collectAsState()
        Box(modifier = Modifier.width(400.dp).fillMaxSize()) {
          if (!showSettings) {
            DashboardScreen(
              state = uiState,
              onNavigate = {},
              onOpenNewAccount = {},
              onOpenNewMovement = {},
              onLoadDemo = {},
              onConfirmObligation = {},
              onPayDebtAccount = {},
              onToggleHideAmountsOnHome = { vm3.toggleHideAmountsOnHome() }
            )
          } else {
            SettingsScreen(
              state = uiState,
              onToggleTheme = {},
              onSelectThemeColor = {},
              onSelectCustomThemeColor = {},
              onSelectThemeMode = {},
              onToggleTelemetryBar = {},
              onToggleCurrencyBar = {},
              onSaveAiConfig = { _, _, _, _, _, _ -> },
              onTestGeminiConnection = { _, _, _, _ -> },
              onOpenCategoryManager = {},
              onTestImmediateNotification = {},
              onAlertUpcoming7Days = {},
              onScheduleNotification = { _, _, _ -> },
              onToggleHideAmountsOnHome = { vm3.setHideAmountsOnHome(it) }
            )
          }
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("dashboard_hide_amounts_eye_btn").performClick()
    assertTrue(awaitCondition { vm3.uiState.value.hideAmountsOnHome })

    showSettings = true
    composeRule.waitForIdle()
    composeRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("hide_amounts_on_home_switch"))
    composeRule.onNodeWithTag("hide_amounts_on_home_switch").assertIsDisplayed().assertIsOn()
    composeRule.onNodeWithTag("hide_amounts_on_home_switch").performClick()
    assertTrue(awaitCondition { !vm3.uiState.value.hideAmountsOnHome })
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("hide_amounts_on_home_switch").assertIsOff()
  }

  // =========================================================================
  // 3. Ordenamiento descendente, agrupación Hoy/Ayer/Fecha y DAO read
  // =========================================================================

  @Test
  fun test3_notifications_strictDescendingSorting_dayGrouping_andDaoReadState() = runBlocking {
    val zoneId = ZoneId.of("America/Mexico_City")
    val nowMs = LocalDate.of(2026, 12, 6).atTime(14, 0).atZone(zoneId).toInstant().toEpochMilli()

    fun makeLog(id: String, title: String, epochMs: Long, status: String = "SENT") = NotificationLogEntity(
      id = id,
      obligationId = null,
      title = title,
      body = "Detalle completo para $title",
      kind = "PAYMENT",
      status = status,
      scheduledAt = epochMs,
      sentAt = epochMs,
      createdAt = epochMs - 10_000L
    )

    val n4Days = makeLog("n_dec2", "Cargo Netflix", LocalDate.of(2026, 12, 2).atTime(10, 0).atZone(zoneId).toInstant().toEpochMilli(), status = "READ")
    val n2Hours = makeLog("n_2h", "Renta Depto", nowMs - 2 * 3_600_000L, status = "SENT")
    val nYesterday = makeLog("n_yest", "Luz CFE", LocalDate.of(2026, 12, 5).atTime(18, 0).atZone(zoneId).toInstant().toEpochMilli(), status = "SENT")
    val n5Min = makeLog("n_5m", "Tarjeta Nu", nowMs - 5 * 60_000L, status = "SENT")
    val nDec4 = makeLog("n_dec4", "Internet", LocalDate.of(2026, 12, 4).atTime(9, 30).atZone(zoneId).toInstant().toEpochMilli(), status = "MISSED")

    val unsorted = listOf(n4Days, n2Hours, nYesterday, n5Min, nDec4)
    val sorted = sortNotificationsDescending(unsorted)
    assertEquals(listOf("n_5m", "n_2h", "n_yest", "n_dec4", "n_dec2"), sorted.map { it.id })

    val dayGroups = groupNotificationsByDay(unsorted, nowMs = nowMs, zoneId = zoneId)
    assertEquals(listOf("Hoy", "Ayer", "4 de diciembre", "2 de diciembre"), dayGroups.map { it.header })
    assertEquals(listOf("n_5m", "n_2h"), dayGroups[0].items.map { it.id })
    assertEquals(listOf("n_yest"), dayGroups[1].items.map { it.id })
    assertEquals(listOf("n_dec4"), dayGroups[2].items.map { it.id })
    assertEquals(listOf("n_dec2"), dayGroups[3].items.map { it.id })

    assertEquals("hace 5 min", formatRelativeNotificationTime(n5Min.sentAt!!, nowMs = nowMs, zoneId = zoneId))
    assertEquals("hace 2 h", formatRelativeNotificationTime(n2Hours.sentAt!!, nowMs = nowMs, zoneId = zoneId))
    assertEquals("ayer", formatRelativeNotificationTime(nYesterday.sentAt!!, nowMs = nowMs, zoneId = zoneId))
    assertEquals("4 dic", formatRelativeNotificationTime(nDec4.sentAt!!, nowMs = nowMs, zoneId = zoneId))
    assertEquals("4 de diciembre", formatNotificationDayHeader(nDec4.sentAt!!, nowMs = nowMs, zoneId = zoneId))

    // DAO persiste orden descendente y marcado como leída individual y masivo
    val dao = db.dao()
    unsorted.forEach { dao.upsertNotificationLog(it) }
    val fromDb = dao.getAllNotificationLogsList()
    assertEquals(listOf("n_5m", "n_2h", "n_yest", "n_dec4", "n_dec2"), fromDb.map { it.id })

    dao.markNotificationLogRead("n_5m")
    assertEquals("READ", dao.getNotificationLogById("n_5m")!!.status)

    dao.markAllSentNotificationsRead()
    val afterAllRead = dao.getAllNotificationLogsList()
    assertTrue("Todas las enviadas/perdidas deben quedar en READ", afterAllRead.all { it.status == "READ" })
  }

  // =========================================================================
  // 4. Píldoras hasta 7 dígitos, TopBar 360dp/400dp, Campana 9+ y Lista compacta
  // =========================================================================

  @Test
  fun test4_summaryPills_topBar360dpAnd400dp_bellBadge_andCompactNotificationsDialog() {
    val liquidPill = HomePrivacyAndSummaryFormatter.buildSummaryPillContent("DISPONIBLE HOY", 1_234_567.0, hideAmounts = false)
    val debtPill = HomePrivacyAndSummaryFormatter.buildSummaryPillContent("DEUDAS", 9_999_999.0, hideAmounts = false)
    assertEquals(FinancialEngine.money0(1_234_567.0), liquidPill.amountText)
    assertEquals(FinancialEngine.money0(9_999_999.0), debtPill.amountText)
    assertFalse(liquidPill.amountText.contains("..."))
    assertFalse(debtPill.amountText.contains("..."))

    assertNull(HomePrivacyAndSummaryFormatter.formatUnreadBellBadge(0))
    assertEquals("5", HomePrivacyAndSummaryFormatter.formatUnreadBellBadge(5))
    assertEquals("9", HomePrivacyAndSummaryFormatter.formatUnreadBellBadge(9))
    assertEquals("9+", HomePrivacyAndSummaryFormatter.formatUnreadBellBadge(10))
    assertEquals("9+", HomePrivacyAndSummaryFormatter.formatUnreadBellBadge(27))

    val now = System.currentTimeMillis()
    val unreadLog = NotificationLogEntity(
      id = "log_unread_1",
      obligationId = null,
      title = "Pago Tarjeta Oro",
      body = "Recuerda pagar antes del corte para evitar cargos moratorios e intereses del periodo actual.",
      kind = "PAYMENT",
      status = "SENT",
      scheduledAt = now - 300_000L,
      sentAt = now - 300_000L,
      createdAt = now - 310_000L
    )
    val readLog = NotificationLogEntity(
      id = "log_read_2",
      obligationId = null,
      title = "Servicio Agua",
      body = "Confirmado sin adeudos.",
      kind = "PAYMENT",
      status = "READ",
      scheduledAt = now - 86_400_000L,
      sentAt = now - 86_400_000L,
      createdAt = now - 86_410_000L
    )
    val markedIds = mutableListOf<String>()
    var markAllClicked = false

    var currentWidthDp by mutableStateOf<Int?>(360) // 360 -> TopBar 360dp, 400 -> TopBar 400dp, null -> NotificationsScreen
    var bellClicks = 0

    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        val widthDp = currentWidthDp
        if (widthDp != null) {
          Box(
            modifier = Modifier
              .width(widthDp.dp)
              .testTag("topbar_container_$widthDp")
          ) {
            NativeTopBar(
              liquid = 1_234_567.0,
              debt = 9_999_999.0,
              hideAmounts = false,
              isDarkTheme = true,
              showTelemetryBar = false,
              showCurrencyBar = false,
              exchangeRates = ExchangeRatesState(),
              unreadNotificationsCount = 12,
              onRefreshRates = {},
              onOpenCurrencyHistory = {},
              onOpenDrawer = {},
              onOpenCopilot = {},
              onOpenNotifications = { bellClicks++ },
              onToggleTheme = {},
              onNewMovement = {}
            )
          }
        } else {
          Box(modifier = Modifier.width(360.dp).fillMaxSize()) {
            NotificationsScreen(
              notificationLogs = listOf(readLog, unreadLog),
              obligations = emptyList(),
              onConfirmObligation = {},
              onMarkRead = { markedIds += it },
              onMarkAllRead = { markAllClicked = true }
            )
          }
        }
      }
    }

    // Verificar en ancho angosto 360dp y en ancho normal 400dp
    listOf(360, 400).forEach { widthDp ->
      currentWidthDp = widthDp
      composeRule.waitForIdle()
      val rootBounds = composeRule.onNodeWithTag("topbar_container_$widthDp").getUnclippedBoundsInRoot()
      val titleNode = composeRule.onNodeWithTag("topbar_brand_title")
      val bellNode = composeRule.onNodeWithTag("topbar_notifications_bell_btn")
      val badgeNode = composeRule.onNodeWithTag("topbar_notifications_badge", useUnmergedTree = true)
      val liquidAmountNode = composeRule.onNodeWithTag("topbar_pill_liquid_amount")
      val debtAmountNode = composeRule.onNodeWithTag("topbar_pill_debt_amount")

      titleNode.assertIsDisplayed().assertTextEquals("FlujoControl Pro")
      bellNode.assertIsDisplayed()
      badgeNode.assertIsDisplayed()
      composeRule.onNodeWithText("9+", useUnmergedTree = true).assertIsDisplayed()
      liquidAmountNode.assertIsDisplayed().assertTextEquals(FinancialEngine.money0(1_234_567.0))
      debtAmountNode.assertIsDisplayed().assertTextEquals(FinancialEngine.money0(9_999_999.0))

      val titleBounds = titleNode.getUnclippedBoundsInRoot()
      val bellBounds = bellNode.getUnclippedBoundsInRoot()
      val copilotBounds = composeRule.onNodeWithTag("topbar_copilot_btn").getUnclippedBoundsInRoot()
      val liquidBounds = liquidAmountNode.getUnclippedBoundsInRoot()
      val debtBounds = debtAmountNode.getUnclippedBoundsInRoot()

      assertTrue("Título no debe invadir botones derechos en ${widthDp}dp", titleBounds.right <= copilotBounds.left + 1.dp)
      assertTrue("Campana debe estar a la derecha del título en ${widthDp}dp", bellBounds.left >= titleBounds.right)
      assertTrue("Campana debe caber dentro de ${widthDp}dp", bellBounds.right <= rootBounds.right + 1.dp)
      assertTrue("Monto líquido de 7 dígitos no debe salirse en ${widthDp}dp", liquidBounds.right <= rootBounds.right)
      assertTrue("Monto deuda de 7 dígitos no debe salirse en ${widthDp}dp", debtBounds.right <= rootBounds.right)

      bellNode.performClick()
    }
    assertEquals(2, bellClicks)

    // Verificar pantalla NotificationsScreen: filas compactas, punto no leído, marcar leída al tocar y diálogo
    currentWidthDp = null
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("notif_mark_all_read_btn").assertIsDisplayed().performClick()
    assertTrue(markAllClicked)

    composeRule.onNodeWithTag("notif_day_header_Hoy").assertIsDisplayed()
    composeRule.onNodeWithTag("notif_day_header_Ayer").assertIsDisplayed()
    composeRule.onNodeWithTag("notif_item_log_unread_1").assertIsDisplayed().performClick()
    assertEquals(listOf("log_unread_1"), markedIds)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("notif_detail_close_btn").assertIsDisplayed().performClick()
  }
}
