package com.example

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.AccountingValidationException
import com.example.data.local.BudgetEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.NotificationLogEntity
import com.example.data.local.ObligationEntity
import com.example.data.local.PreMigrationBackupManager
import com.example.data.security.AppLogLevel
import com.example.data.security.AppLogger
import com.example.domain.AppScreen
import com.example.domain.BackupAndAiHelper
import com.example.domain.ExchangeRateRepository
import com.example.domain.FinancialEngine
import com.example.ui.screens.NotificationsScreen
import com.example.ui.screens.ObligationsScreen
import com.example.ui.screens.groupNotificationLogs
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import com.example.widget.FlujoCompactWidgetProvider
import com.example.widget.FlujoInsightsWidgetProvider
import com.example.widget.FlujoQuickWidgetProvider
import com.example.widget.FlujoSummaryWidgetProvider
import com.example.widget.QuickMovementWidgetActivity
import com.example.widget.WidgetPreferences
import com.example.widget.WidgetSkin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseRonda4Test {

  @get:Rule
  val composeTestRule = createEmptyComposeRule()

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    FlujoControlDatabase.resetInstanceForTests()
    FlujoControlDatabase.testPromotionFailureInjector = null
    FlujoControlDatabase.testBackupWriteFailureInjector = null
    ExchangeRateRepository.customHttpClientForTests = null
    ExchangeRateRepository.customRatesUrlForTests = null
    ExchangeRateRepository.lastRefreshInvokeCountForTests = 0
    AppLogger.maxFileBytesForTests = AppLogger.DEFAULT_MAX_FILE_BYTES
    AppLogger.simulateDiskFailureForTests = false
    AppLogger.initialize(context)
    AppLogger.clearLogs(context)
    AppLogger.flushForTests()
    shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    try {
      val cacheField = androidx.core.content.FileProvider::class.java.getDeclaredField("sCache")
      cacheField.isAccessible = true
      (cacheField.get(null) as? MutableMap<*, *>)?.clear()
    } catch (_: Throwable) {
    }
  }

  @After
  fun tearDown() {
    FlujoControlDatabase.testPromotionFailureInjector = null
    FlujoControlDatabase.testBackupWriteFailureInjector = null
    ExchangeRateRepository.customHttpClientForTests = null
    ExchangeRateRepository.customRatesUrlForTests = null
    AppLogger.maxFileBytesForTests = AppLogger.DEFAULT_MAX_FILE_BYTES
    AppLogger.simulateDiskFailureForTests = false
    QuickAddNotificationManager.setEnabled(context, false)
    FlujoControlDatabase.resetInstanceForTests()
    context.deleteDatabase(FlujoControlDatabase.RECOVERY_DB_NAME)
  }

  // ==========================================================
  // PUNTO 0 — Diagnóstico honesto de promoción y respaldos
  // ==========================================================

  @Test
  fun p0_forcedPromotionFailure_returnsFailureOrRecoveredOnly_andUiNeverShowsSuccessMessage(): Unit = runBlocking {
    val appContext = context.applicationContext
    val primaryFile = appContext.getDatabasePath(PreMigrationBackupManager.DB_NAME)
    primaryFile.parentFile?.mkdirs()
    val originalCorrupted = "CORRUPT_HEADER_P0".toByteArray(Charsets.UTF_8)
    primaryFile.writeBytes(originalCorrupted)

    // Limpiar respaldos previos para probar también 0b
    PreMigrationBackupManager.listPreMigrationBackups(appContext).forEach { it.delete() }

    val validJson = BackupAndAiHelper.exportBackupJson(
      userName = "PruebaP0",
      accounts = listOf(AccountEntity(id = "a_p0", name = "Debito P0", type = "DEBIT", balanceCents = 2500_00L)),
      accountCategories = emptyList(),
      movements = emptyList(),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      wishlist = emptyList()
    )

    // Caso A (0b): Fallo al escribir respaldo JSON cuando no hay respaldo previo -> Failed, primary intacto
    FlujoControlDatabase.testBackupWriteFailureInjector = { throw java.io.IOException("Disco lleno simulado") }
    val failBackupResult = FlujoControlDatabase.promoteRecoveryDatabaseToPrimary(appContext, backupJsonToSave = validJson)
    assertTrue("0b debe retornar Failed si falla el respaldo sin backup previo", failBackupResult is FlujoControlDatabase.PromotionResult.Failed)
    assertEquals(String(originalCorrupted), primaryFile.readText(Charsets.UTF_8))
    FlujoControlDatabase.testBackupWriteFailureInjector = null

    // Caso B (0c): !recoveryFile.exists() -> Failed y NUNCA abre BD_NAME vacía
    val noRecoveryResult = FlujoControlDatabase.promoteRecoveryDatabaseToPrimary(appContext, backupJsonToSave = validJson)
    assertTrue("0c debe retornar Failed si no existe recoveryFile", noRecoveryResult is FlujoControlDatabase.PromotionResult.Failed)
    assertEquals(String(originalCorrupted), primaryFile.readText(Charsets.UTF_8))

    // Caso C (0a): UI de error en MainActivity con fallo forzado de promoción -> nunca muestra mensaje de éxito
    PreMigrationBackupManager.writeAndRotateBackupFiles(appContext.filesDir, 5, validJson, System.currentTimeMillis())
    FlujoControlDatabase.testPromotionFailureInjector = { throw IllegalStateException("Error forzado de rename") }

    ActivityScenario.launch(MainActivity::class.java).use {
      composeTestRule.waitForIdle()
      composeTestRule.mainClock.autoAdvance = false
      try {
        composeTestRule.onNodeWithTag("db_error_restore_button").assertExists().performClick()
        var attempts = 0
        while (attempts < 60) {
          shadowOf(Looper.getMainLooper()).idle()
          composeTestRule.mainClock.advanceTimeByFrame()
          shadowOf(Looper.getMainLooper()).idle()
          val hasFalseSuccess = composeTestRule
            .onAllNodesWithText("Respaldo restaurado y promovido a base de datos primaria", substring = true)
            .fetchSemanticsNodes()
            .isNotEmpty()
          assertFalse("JAMÁS debe mostrarse éxito de promoción cuando falla", hasFalseSuccess)
          val hasHonestNotice = composeTestRule
            .onAllNodesWithText("No se pudo promover", substring = true)
            .fetchSemanticsNodes()
            .isNotEmpty()
          if (hasHonestNotice) break
          Thread.sleep(50)
          attempts++
        }
      } finally {
        composeTestRule.mainClock.autoAdvance = true
        shadowOf(Looper.getMainLooper()).idle()
      }
    }
    Unit
  }

  // ==========================================================
  // PUNTO 1 — Fecha de corte informativa vs fecha de pago
  // ==========================================================

  @Test
  fun p1_creditCardAutoSync_createsPaymentAndCutoffObligationsWithDistinctFlags(): Unit = runBlocking {
    val db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val dao = db.dao()
    val vm = MainViewModel(dao, context)

    val card = AccountEntity(
      id = "tdc_azul",
      name = "TDC Azul",
      type = "CREDIT",
      balanceCents = 4200_00L,
      creditLimitCents = 20000_00L,
      monthlyPaymentCents = 1500_00L,
      cutoffDay = 12,
      paymentDueDay = 28
    )

    vm.saveAccount(
      account = card,
      isNew = true,
      autoSyncObligation = true,
      obligationCategory = "Deudas",
      autoSyncCutoffReminder = true
    )

    var obs: List<ObligationEntity> = emptyList()
    var tries = 0
    while (obs.size < 2 && tries < 60) {
      Thread.sleep(40)
      shadowOf(Looper.getMainLooper()).idle()
      obs = dao.getAllObligationsList()
      tries++
    }

    assertEquals("Debe generar 2 obligaciones separadas (pago + corte)", 2, obs.size)
    val paymentOb = obs.firstOrNull { !it.isCutoffNotice }
    val cutoffOb = obs.firstOrNull { it.isCutoffNotice }
    assertNotNull("Debe existir obligación de pago con isCutoffNotice = false", paymentOb)
    assertNotNull("Debe existir aviso de corte con isCutoffNotice = true", cutoffOb)
    assertEquals(28, paymentOb!!.dayOfMonth)
    assertEquals(12, cutoffOb!!.dayOfMonth)

    val msgCutoff = NotificationReceiver.buildMessageForObligation(cutoffOb, hideAmounts = false, paymentDueDay = 28)
    assertTrue("El aviso de corte debe aclarar que NO es pago", msgCutoff.contains("Esto no es un pago", ignoreCase = true))
    assertTrue("El aviso de corte debe mencionar la fecha límite de pago", msgCutoff.contains("28"))
    db.close()
  }

  @Test
  fun p1_confirmCutoffObligation_isRejectedWithZeroMovements(): Unit = runBlocking {
    val db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val dao = db.dao()
    val debit = AccountEntity(id = "acc_deb_1", name = "Débito Principal", type = "DEBIT", balanceCents = 8000_00L)
    val tdc = AccountEntity(
      id = "acc_tdc_1",
      name = "TDC Oro",
      type = "CREDIT",
      balanceCents = 3000_00L,
      creditLimitCents = 15000_00L,
      cutoffDay = 10,
      paymentDueDay = 25
    )
    dao.upsertAccount(debit)
    dao.upsertAccount(tdc)

    val cutoffOb = ObligationEntity(
      id = "ob_cutoff_1",
      title = "Corte de tarjeta: TDC Oro",
      type = "DEBT_INSTALLMENT",
      category = "Deudas",
      amountCents = 3000_00L,
      frequency = "MONTHLY",
      dayOfMonth = 10,
      linkedAccountId = tdc.id,
      isCutoffNotice = true
    )
    dao.upsertObligation(cutoffOb)

    val vm = MainViewModel(dao, context)
    val uiCollector = launch { vm.uiState.collect {} }
    try {
      delay(20)
      shadowOf(Looper.getMainLooper()).idle()
      vm.confirmObligation(cutoffOb, accountId = debit.id, categoryOverride = "Deudas")

      var tries = 0
      while (vm.uiState.value.errorMessage == null && tries < 80) {
        delay(30)
        shadowOf(Looper.getMainLooper()).idle()
        tries++
      }

      assertEquals(
        "La fecha de corte es solo un aviso, no se puede confirmar ni pagar; el pago se confirma en la fecha de pago",
        vm.uiState.value.errorMessage
      )
    } finally {
      uiCollector.cancel()
    }
    assertEquals("No debe crear movimientos al intentar confirmar corte", 0, dao.getAllMovementsList().size)
    assertNull("No debe modificar lastPaidKey del aviso de corte", dao.getObligationById(cutoffOb.id)!!.lastPaidKey)

    // Defensa directa en DAO también debe lanzar AccountingValidationException
    val dummyMov = MovementEntity(
      id = "mov_bad_cutoff",
      date = FinancialEngine.todayISO(),
      type = "CREDIT_PAYMENT",
      amountCents = 3000_00L,
      accountId = debit.id,
      toAccountId = tdc.id,
      title = "Intento inválido",
      category = "Deudas",
      obligationId = cutoffOb.id
    )
    try {
      dao.confirmObligationTransaction(dummyMov, cutoffOb, allowOverdraft = false)
      fail("confirmObligationTransaction debe rechazar obligaciones isCutoffNotice = true")
    } catch (_: AccountingValidationException) {
    }
    db.close()
  }

  @Test
  fun p1_confirmPaymentAfterCutoff_createsOneCreditPaymentAndLeavesCutoffPending(): Unit = runBlocking {
    val db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val dao = db.dao()
    val debit = AccountEntity(id = "acc_deb_pay", name = "Cuenta Nómina", type = "DEBIT", balanceCents = 10000_00L)
    val tdc = AccountEntity(
      id = "acc_tdc_pay",
      name = "TDC Platino",
      type = "CREDIT",
      balanceCents = 4500_00L,
      creditLimitCents = 25000_00L,
      cutoffDay = 8,
      paymentDueDay = 24
    )
    dao.upsertAccount(debit)
    dao.upsertAccount(tdc)

    val cutoffOb = ObligationEntity(
      id = "ob_cut_pay",
      title = "Corte de tarjeta: TDC Platino",
      type = "DEBT_INSTALLMENT",
      category = "Deudas",
      amountCents = 2000_00L,
      frequency = "MONTHLY",
      dayOfMonth = 8,
      linkedAccountId = tdc.id,
      isCutoffNotice = true
    )
    val paymentOb = ObligationEntity(
      id = "ob_due_pay",
      title = "Pago tarjeta TDC Platino",
      type = "DEBT_INSTALLMENT",
      category = "Deudas",
      amountCents = 2000_00L,
      frequency = "MONTHLY",
      dayOfMonth = 24,
      linkedAccountId = tdc.id,
      isCutoffNotice = false
    )
    dao.upsertObligation(cutoffOb)
    dao.upsertObligation(paymentOb)

    val vm = MainViewModel(dao, context)
    vm.confirmObligation(paymentOb, accountId = debit.id, categoryOverride = "Deudas")

    var moves: List<MovementEntity> = emptyList()
    var tries = 0
    while (moves.isEmpty() && tries < 50) {
      Thread.sleep(40)
      shadowOf(Looper.getMainLooper()).idle()
      moves = dao.getAllMovementsList()
      tries++
    }

    assertEquals("Debe crear exactamente 1 movimiento CREDIT_PAYMENT", 1, moves.size)
    assertEquals("CREDIT_PAYMENT", moves[0].type)
    assertEquals(2000_00L, moves[0].amountCents)
    assertNull("El aviso de corte permanece intacto sin lastPaidKey", dao.getObligationById(cutoffOb.id)!!.lastPaidKey)
    assertNotNull("La obligación de pago sí registra lastPaidKey", dao.getObligationById(paymentOb.id)!!.lastPaidKey)
    assertEquals(8000_00L, dao.getAccountById(debit.id)!!.balanceCents)
    assertEquals(2500_00L, dao.getAccountById(tdc.id)!!.balanceCents)

    // Validar UI en ObligationsScreen: el corte muestra "Aviso de corte" y no botón Confirmar
    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
      composeTestRule.waitForIdle()
      scenario.onActivity { activity ->
        activity.setContentView(
          ComposeView(activity).apply {
            setContent {
              MyApplicationTheme(darkTheme = true) {
                ObligationsScreen(
                  state = FlujoUiState(obligations = listOf(cutoffOb, paymentOb), accounts = listOf(debit, tdc)),
                  onNewObligation = {},
                  onEditObligation = {},
                  onDeleteObligation = {},
                  onConfirmObligation = {},
                  onToggleReminder = {},
                  onOpenSettingsNotifications = {},
                  onOpenAccounts = {}
                )
              }
            }
          }
        )
      }
      composeTestRule.waitForIdle()
      composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("view_card_cutoff_${cutoffOb.id}"))
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("cutoff_notice_badge_${cutoffOb.id}").assertIsDisplayed()
      composeTestRule.onNodeWithTag("view_card_cutoff_${cutoffOb.id}").assertIsDisplayed()
    }
    db.close()
  }

  @Test
  fun p1_migration4To5_setsIsCutoffNoticeAndCreatesNotificationLogsWithoutLosingData(): Unit = runBlocking {
    val dbName = "test_migration_4_to_5.db"
    context.deleteDatabase(dbName)
    val dbFile = context.getDatabasePath(dbName)
    dbFile.parentFile?.mkdirs()

    val legacy = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
    legacy.execSQL("CREATE TABLE IF NOT EXISTS accounts (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, bankName TEXT NOT NULL, type TEXT NOT NULL, balance INTEGER NOT NULL, totalOriginal INTEGER, monthlyPayment INTEGER, creditLimit INTEGER, cutoffDay INTEGER, paymentDueDay INTEGER, endDate TEXT, apr INTEGER, catAnual INTEGER, color TEXT NOT NULL, imageUrl TEXT, status TEXT NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS account_categories (id TEXT NOT NULL PRIMARY KEY, accountId TEXT NOT NULL, name TEXT NOT NULL, type TEXT NOT NULL, icon TEXT NOT NULL)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_account_categories_accountId ON account_categories (accountId)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS movements (id TEXT NOT NULL PRIMARY KEY, date TEXT NOT NULL, type TEXT NOT NULL, amount INTEGER NOT NULL, accountId TEXT NOT NULL, toAccountId TEXT, title TEXT NOT NULL, category TEXT NOT NULL, obligationId TEXT, goalId TEXT, receipt TEXT)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_movements_date ON movements (date)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_movements_accountId ON movements (accountId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_movements_toAccountId ON movements (toAccountId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_movements_type_date ON movements (type, date)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS obligations (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, type TEXT NOT NULL, category TEXT NOT NULL, amount INTEGER NOT NULL, frequency TEXT NOT NULL, dayOfMonth INTEGER, dayOfWeek INTEGER, dueDate TEXT, totalInstallments INTEGER, paidInstallments INTEGER, paymentRestriction TEXT NOT NULL, linkedAccountId TEXT, lastPaidKey TEXT, done INTEGER NOT NULL, reminderEnabled INTEGER NOT NULL, reminderDaysBefore INTEGER NOT NULL, reminderHour INTEGER NOT NULL, anchorMonth INTEGER)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_obligations_linkedAccountId ON obligations (linkedAccountId)")
    legacy.execSQL("CREATE INDEX IF NOT EXISTS index_obligations_done ON obligations (done)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS budgets (category TEXT NOT NULL PRIMARY KEY, monthlyLimit INTEGER NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS goals (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, target INTEGER NOT NULL, saved INTEGER NOT NULL, deadline TEXT NOT NULL)")
    legacy.execSQL("CREATE TABLE IF NOT EXISTS wishlist (id TEXT NOT NULL PRIMARY KEY, type TEXT NOT NULL, title TEXT NOT NULL, store TEXT NOT NULL, preorderDate TEXT NOT NULL, releaseDate TEXT NOT NULL, currency TEXT NOT NULL, price INTEGER NOT NULL, url TEXT NOT NULL, notes TEXT NOT NULL, status TEXT NOT NULL, finalPaidAmountMxn INTEGER)")

    legacy.execSQL("INSERT INTO accounts VALUES ('a1','TDC Test','Banco','CREDIT',500000,NULL,100000,1500000,12,27,NULL,NULL,NULL,'#3b82f6',NULL,'ACTIVE')")
    legacy.execSQL("INSERT INTO obligations VALUES ('ob_cut','Corte de tarjeta: TDC Test','DEBT_INSTALLMENT','Deudas',100000,'MONTHLY',12,NULL,NULL,NULL,0,'CASH_DEBIT_ONLY','a1',NULL,0,1,1,9,NULL)")
    legacy.execSQL("INSERT INTO obligations VALUES ('ob_pay','Pago tarjeta TDC Test','DEBT_INSTALLMENT','Deudas',100000,'MONTHLY',27,NULL,NULL,NULL,0,'CASH_DEBIT_ONLY','a1',NULL,0,1,1,9,NULL)")
    legacy.execSQL("INSERT INTO movements VALUES ('m1','2026-11-01','EXPENSE',25000,'a1',NULL,'Café','Alimentos',NULL,NULL,NULL)")
    legacy.version = 4
    legacy.close()

    val migratedDb = Room.databaseBuilder(context, FlujoControlDatabase::class.java, dbName)
      .addMigrations(
        FlujoControlDatabase.MIGRATION_4_5,
        FlujoControlDatabase.MIGRATION_5_6,
        FlujoControlDatabase.MIGRATION_6_7,
        FlujoControlDatabase.MIGRATION_7_8
      )
      .allowMainThreadQueries()
      .build()

    val migratedCutoff = migratedDb.dao().getObligationById("ob_cut")
    val migratedPay = migratedDb.dao().getObligationById("ob_pay")
    assertNotNull(migratedCutoff)
    assertNotNull(migratedPay)
    assertTrue("Migración 4->5 debe marcar isCutoffNotice=1 en 'Corte de tarjeta%'", migratedCutoff!!.isCutoffNotice)
    assertFalse("Migración 4->5 debe dejar isCutoffNotice=0 en obligaciones de pago", migratedPay!!.isCutoffNotice)
    assertEquals(1, migratedDb.dao().getAllMovementsList().size)
    assertEquals(25000L, migratedDb.dao().getAllMovementsList()[0].amountCents)

    // Tabla notification_logs debe existir y funcionar
    migratedDb.dao().upsertNotificationLog(
      NotificationLogEntity(
        id = "nl_mig",
        obligationId = "ob_pay",
        title = "Prueba",
        body = "Cuerpo",
        kind = "PAYMENT",
        scheduledAt = 1000L,
        sentAt = 1000L,
        status = "SENT",
        createdAt = 1000L
      )
    )
    assertEquals(1, migratedDb.dao().getAllNotificationLogsList().size)

    migratedDb.close()
    context.deleteDatabase(dbName)
    Unit
  }

  // ==========================================================
  // PUNTO 2 — Notificación permanente de acceso rápido
  // ==========================================================

  @Test
  fun p2_quickAddNotification_enablePostsOngoingWith2Actions_andDisableCancels(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    db.dao().upsertAccount(AccountEntity(id = "a_qa", name = "Efectivo", type = "CASH", balanceCents = 3250_00L))

    QuickAddNotificationManager.setEnabled(context, true)
    val notif = QuickAddNotificationManager.buildAndPublish(context)
    assertNotNull("Debe construir y publicar notificación de acceso rápido", notif)
    assertTrue("Debe ser persistente (FLAG_ONGOING_EVENT)", (notif!!.flags and Notification.FLAG_ONGOING_EVENT) != 0)
    assertEquals("Debe tener exactamente 3 acciones rápidas", 3, notif.actions?.size ?: 0)
    assertEquals("＋ Ingreso", notif.actions[0].title.toString())
    assertEquals("＋ Gasto", notif.actions[1].title.toString())
    assertEquals("⇄ Transferir", notif.actions[2].title.toString())

    val extrasText = notif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    assertTrue("Debe mostrar disponible formateado ($3,250): $extrasText", extrasText.contains("Disponible:") && extrasText.contains("3,250"))

    // Acción ＋ Gasto ahora usa PendingIntent de broadcast hacia NotificationActionReceiver con RemoteInput
    val gastoAction = notif.actions[1]
    assertTrue("La acción de gasto debe incluir RemoteInput KEY_AMOUNT", gastoAction.remoteInputs?.any { it.resultKey == QuickAddNotificationManager.KEY_AMOUNT } == true)
    val gastoShadowPi = shadowOf(gastoAction.actionIntent)
    val savedIntent = gastoShadowPi.savedIntent
    assertEquals(NotificationActionReceiver::class.java.name, savedIntent.component?.className)
    assertEquals(NotificationActionReceiver.ACTION_QUICK_ADD_REPLY, savedIntent.action)
    assertEquals("EXPENSE", savedIntent.getStringExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE))

    // Desactivar cancela la notificación del NotificationManager
    QuickAddNotificationManager.setEnabled(context, false)
    val nm = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
    assertNull(
      "Al desactivar el toggle debe cancelarse la notificación 9901",
      nm.getNotification(QuickAddNotificationManager.QUICK_ADD_NOTIFICATION_ID)
    )
  }

  @Test
  fun p2_zeroBatteryDrain_noServiceStartForegroundOrPeriodicWorkForQuickAdd() {
    val pm = context.packageManager
    val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SERVICES)
    val declaredServices = pkgInfo.services?.map { it.name }.orEmpty()
    assertTrue(
      "No debe existir ningún Service declarado para QuickAddNotification (encontrados: $declaredServices)",
      declaredServices.none { it.contains("QuickAdd", ignoreCase = true) || it.contains("Notification", ignoreCase = true) }
    )

    val qaFile = File("src/main/java/com/example/QuickAddNotificationManager.kt")
      .takeIf { it.exists() }
      ?: File("app/src/main/java/com/example/QuickAddNotificationManager.kt")
    if (qaFile.exists()) {
      val srcWithoutComments = qaFile.readText(Charsets.UTF_8)
        .replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
        .replace(Regex("//[^\\n]*"), "")
      assertFalse(srcWithoutComments.contains("startForeground"))
      assertFalse(srcWithoutComments.contains("PeriodicWorkRequest"))
      assertFalse(srcWithoutComments.contains("WakeLock"))
    }
  }

  // ==========================================================
  // PUNTO 3 — Widgets multi-módulo, skins y 7 módulos
  // ==========================================================

  @Test
  fun p3_allFourWidgetLayoutsInflate_summaryMatchesHealthBreakdown_andSkinUpdatesLayout(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    val dao = db.dao()
    dao.upsertAccount(AccountEntity(id = "w_deb", name = "Cuenta Widget", type = "DEBIT", balanceCents = 6400_00L))
    dao.upsertBudget(BudgetEntity(category = "Alimentos", monthlyLimitCents = 3000_00L))
    dao.upsertGoal(
      GoalEntity(
        id = "g_w",
        name = "Emergencia",
        targetCents = 10000_00L,
        savedCents = 4000_00L,
        deadline = FinancialEngine.todayISO()
      )
    )

    val metrics = FinancialEngine.computeMetrics(
      dao.getAllAccountsList(),
      dao.getAllMovementsList(),
      dao.getAllObligationsList(),
      dao.getAllBudgetsList(),
      dao.getAllGoalsList()
    )
    val expectedBreakdown = FinancialEngine.computeHealthScoreBreakdown(
      metrics,
      dao.getAllBudgetsList(),
      dao.getAllGoalsList()
    )

    val root = FrameLayout(context)

    WidgetPreferences.setSkin(context, WidgetSkin.DARK)
    val compactView = FlujoCompactWidgetProvider.buildRemoteViews(context).apply(context, root)
    val quickView = FlujoQuickWidgetProvider.buildRemoteViews(context).apply(context, root)
    val summaryView = FlujoSummaryWidgetProvider.buildRemoteViews(context).apply(context, root)
    val insightsView = FlujoInsightsWidgetProvider.buildRemoteViews(context).apply(context, root)

    assertNotNull(compactView.findViewById<TextView>(R.id.widget_compact_balance))
    assertTrue(compactView.findViewById<TextView>(R.id.widget_compact_balance).text.toString().contains("6,400"))
    assertNotNull(quickView.findViewById<View>(R.id.btn_widget_expense))
    assertNotNull(quickView.findViewById<View>(R.id.btn_widget_transfer))

    val scoreTextView = summaryView.findViewById<TextView>(R.id.widget_summary_health_score)
    assertEquals("Salud: ${expectedBreakdown.totalScore}/100", scoreTextView.text.toString())
    val darkScoreColor = scoreTextView.currentTextColor

    val progressBar = summaryView.findViewById<ProgressBar>(R.id.widget_summary_goal_progress)
    assertEquals(40, progressBar.progress)

    assertNotNull(insightsView.findViewById<ImageView>(R.id.widget_insights_chart_img).drawable)
    assertNotNull(insightsView.findViewById<ImageView>(R.id.widget_insights_calendar_img).drawable)

    // Cambiar skin a LIGHT y verificar cambio efectivo de color de texto (WCAG AA sobre claro vs oscuro)
    WidgetPreferences.setSkin(context, WidgetSkin.LIGHT)
    val lightSummaryView = FlujoSummaryWidgetProvider.buildRemoteViews(context).apply(context, root)
    val lightScoreColor = lightSummaryView.findViewById<TextView>(R.id.widget_summary_health_score).currentTextColor
    assertNotEquals("El color aplicado debe cambiar entre skin DARK y skin LIGHT", darkScoreColor, lightScoreColor)
    assertEquals(WidgetSkin.LIGHT.positiveTextHex, lightScoreColor)

    // Skin ACCENT
    WidgetPreferences.setSkin(context, WidgetSkin.ACCENT)
    val accentSummaryView = FlujoSummaryWidgetProvider.buildRemoteViews(context).apply(context, root)
    assertEquals(
      WidgetSkin.ACCENT.positiveTextHex,
      accentSummaryView.findViewById<TextView>(R.id.widget_summary_health_score).currentTextColor
    )
    Unit
  }

  @Test
  fun p3_currencyWidgetManualRefreshButton_triggersExchangeRateFetch(): Unit = runBlocking {
    val jsonResp = """{"result":"success","rates":{"MXN":19.87,"EUR":0.90,"JPY":150.0}}"""
    ExchangeRateRepository.customHttpClientForTests = OkHttpClient.Builder()
      .addInterceptor { chain ->
        val req: Request = chain.request()
        Response.Builder()
          .request(req)
          .protocol(Protocol.HTTP_1_1)
          .code(200)
          .message("OK")
          .body(jsonResp.toResponseBody("application/json".toMediaType()))
          .build()
      }
      .build()

    val receiver = NotificationActionReceiver()
    receiver.onReceive(context, Intent(NotificationActionReceiver.ACTION_REFRESH_CURRENCY_WIDGET))

    var tries = 0
    while (ExchangeRateRepository.lastRefreshInvokeCountForTests == 0 && tries < 50) {
      Thread.sleep(40)
      tries++
    }
    Thread.sleep(80)

    assertTrue("El botón Actualizar del widget debe disparar fetchAndPersistLiveRates", ExchangeRateRepository.lastRefreshInvokeCountForTests >= 1)
    val cached = ExchangeRateRepository.readCachedRates(context)
    assertEquals(19.87, cached.usdToMxn, 0.001)
    assertTrue(cached.isLive)

    val root = FrameLayout(context)
    val insightsView = FlujoInsightsWidgetProvider.buildRemoteViews(context).apply(context, root)
    val ratesText = insightsView.findViewById<TextView>(R.id.widget_insights_rates_title).text.toString()
    assertTrue("El widget de divisas debe reflejar USD $19.87, fue: $ratesText", ratesText.contains("19.87"))
    Unit
  }

  // ==========================================================
  // PUNTO 4 — Campana, centro de avisos y NotificationLogEntity
  // ==========================================================

  @Test
  fun p4_notificationLogLifecycle_scheduled_sent_read_dismissed_and3SectionsGrouping(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    val dao = db.dao()
    val vm = MainViewModel(dao, context)
    val uiCollector = launch { vm.uiState.collect {} }
    try {
      val ob = ObligationEntity(
        id = "ob_bell_1",
        title = "Renta Depto",
        type = "EXPENSE",
        category = "Hogar",
        amountCents = 9500_00L,
        frequency = "MONTHLY",
        dayOfMonth = 5
      )
      dao.upsertObligation(ob)

      // 1. Programar -> SCHEDULED
      val schedId = NotificationLogTracker.recordScheduled(context, ob, System.currentTimeMillis() + 86_400_000L)
      assertNotNull(schedId)
      assertEquals("SCHEDULED", dao.getNotificationLogById(schedId!!)!!.status)

      // 2. Disparar -> pasa a SENT y aparece en badge no leído
      val sentId = NotificationLogTracker.recordSent(
        context = context,
        obligationId = ob.id,
        title = "Pago próximo: Renta Depto",
        body = "Vence pronto",
        kind = "PAYMENT",
        explicitLogId = schedId
      )
      assertEquals(schedId, sentId)
      assertEquals("SENT", dao.getNotificationLogById(sentId)!!.status)

      // Enviar otra notificación enviada + otra para descartar
      val readCandidateId = NotificationLogTracker.recordSent(
        context = context,
        obligationId = ob.id,
        title = "Recordatorio 2",
        body = "Para leer",
        kind = "REMINDER"
      )
      val dismissCandidateId = NotificationLogTracker.recordSent(
        context = context,
        obligationId = ob.id,
        title = "Recordatorio 3",
        body = "Para descartar",
        kind = "REMINDER"
      )

      var tries = 0
      while (vm.uiState.value.unreadNotificationsCount < 3 && tries < 60) {
        Thread.sleep(40)
        shadowOf(Looper.getMainLooper()).idle()
        tries++
      }
      assertEquals("Badge debe mostrar 3 avisos SENT no leídos", 3, vm.uiState.value.unreadNotificationsCount)

      // 3. Tocar notificación -> pasa a READ y baja el badge
      NotificationLogTracker.markRead(context, readCandidateId)
      tries = 0
      while (vm.uiState.value.unreadNotificationsCount != 2 && tries < 60) {
        Thread.sleep(40)
        shadowOf(Looper.getMainLooper()).idle()
        tries++
      }
      assertEquals("READ", dao.getNotificationLogById(readCandidateId)!!.status)
      assertEquals(2, vm.uiState.value.unreadNotificationsCount)

      // 4. Descartar mediante NotificationActionReceiver (DeleteIntent) -> pasa a DISMISSED
      val receiver = NotificationActionReceiver()
      receiver.onReceive(
        context,
        Intent(NotificationActionReceiver.ACTION_NOTIFICATION_DISMISSED).apply {
          putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_LOG_ID, dismissCandidateId)
        }
      )
      tries = 0
      while (dao.getNotificationLogById(dismissCandidateId)!!.status != "DISMISSED" && tries < 60) {
        Thread.sleep(40)
        shadowOf(Looper.getMainLooper()).idle()
        tries++
      }
      assertEquals("DISMISSED", dao.getNotificationLogById(dismissCandidateId)!!.status)

      // Agregar una notificación SCHEDULED adicional para probar Activas = SCHEDULED + SENT
      val ob2 = ob.copy(id = "ob_bell_2", title = "Internet Fibra")
      dao.upsertObligation(ob2)
      val extraSchedId = NotificationLogTracker.recordScheduled(context, ob2, System.currentTimeMillis() + 172_800_000L)!!

      // 5. Agrupación en 3 secciones (Activas, Pasadas, Perdidas) y renderizado en NotificationsScreen
      val allLogs = dao.getAllNotificationLogsList()
      val grouped = groupNotificationLogs(allLogs)
      assertTrue("Activas contiene SENT y SCHEDULED", grouped.activas.any { it.id == sentId } && grouped.activas.any { it.id == extraSchedId })
      assertTrue("Pasadas contiene READ", grouped.pasadas.any { it.id == readCandidateId })
      assertTrue("Perdidas contiene DISMISSED", grouped.perdidas.any { it.id == dismissCandidateId })

      ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        composeTestRule.waitForIdle()
        scenario.onActivity { activity ->
          activity.setContentView(
            ComposeView(activity).apply {
              setContent {
                MyApplicationTheme(darkTheme = true) {
                  NotificationsScreen(
                    notificationLogs = allLogs,
                    obligations = listOf(ob, ob2),
                    onConfirmObligation = {},
                    onMarkRead = {},
                    onMarkAllRead = {}
                  )
                }
              }
            }
          )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("notif_section_activas"))
        composeTestRule.onNodeWithTag("notif_section_activas").assertExists()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("notif_section_pasadas"))
        composeTestRule.onNodeWithTag("notif_section_pasadas").assertExists()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("notif_section_perdidas"))
        composeTestRule.onNodeWithTag("notif_section_perdidas").assertExists()
      }

      // Abrir la campana desde el ViewModel deja el contador en 0
      vm.navigateTo(AppScreen.NOTIFICATIONS)
      tries = 0
      while (vm.uiState.value.unreadNotificationsCount != 0 && tries < 60) {
        Thread.sleep(30)
        shadowOf(Looper.getMainLooper()).idle()
        tries++
      }
      assertEquals("Abrir la campana reinicia el contador no leído en 0", 0, vm.uiState.value.unreadNotificationsCount)
    } finally {
      uiCollector.cancel()
    }
    Unit
  }

  // ==========================================================
  // PUNTO 5 — AppLogger persistente asíncrono y sanitización
  // ==========================================================

  @Test
  fun p5_appLogger_100ConcurrentThreadsWriteToFileWithoutBlockingMain() {
    AppLogger.initialize(context)
    val startLatch = CountDownLatch(1)
    val doneLatch = CountDownLatch(100)
    for (i in 0 until 100) {
      Thread {
        startLatch.await()
        AppLogger.i("ConcurrencyTest", "evento_concurrente_$i")
        doneLatch.countDown()
      }.start()
    }
    startLatch.countDown()
    assertTrue("100 hilos deben encolar logs sin bloquearse", doneLatch.await(3, TimeUnit.SECONDS))
    assertTrue("Single-writer debe vaciar cola en <= 3s", AppLogger.flushForTests(3000))

    val logFile = File(AppLogger.getLogsDirectory(context), AppLogger.CURRENT_LOG_FILE_NAME)
    assertTrue("El archivo app_log.txt debe existir", logFile.exists())
    val content = logFile.readText(Charsets.UTF_8)
    assertTrue(content.contains("evento_concurrente_0"))
    assertTrue(content.contains("evento_concurrente_99"))
  }

  @Test
  fun p5_appLogger_rotationKeepsMax2Files() {
    AppLogger.initialize(context)
    AppLogger.maxFileBytesForTests = 1200L
    repeat(80) { idx ->
      AppLogger.w("RotateTest", "Entrada_larga_para_forzar_rotacion_numero_${idx}_" + "X".repeat(60))
    }
    assertTrue(AppLogger.flushForTests(3000))
    val dir = AppLogger.getLogsDirectory(context)
    val logFiles = dir.listFiles()?.filter { it.name.endsWith(".txt") }.orEmpty()
    assertTrue("Debe mantener un máximo de 2 archivos de log tras rotación, encontrados: ${logFiles.map { it.name }}", logFiles.size <= 2)
    assertTrue("Debe existir app_log.txt", File(dir, AppLogger.CURRENT_LOG_FILE_NAME).exists())
    assertTrue("Debe existir archivo rotado app_log.1.txt", File(dir, AppLogger.ROTATED_LOG_FILE_NAME).exists())
  }

  @Test
  fun p5_appLogger_exportUsesFileProviderScopedToLogsTxtOnly() {
    AppLogger.initialize(context)
    AppLogger.i("ExportTest", "evento para compartir")
    val shareIntent = AppLogger.createShareLogIntent(context)
    assertNotNull("createShareLogIntent debe retornar ACTION_SEND válido", shareIntent)
    assertEquals(Intent.ACTION_SEND, shareIntent!!.action)
    assertEquals("text/plain", shareIntent.type)
    assertTrue((shareIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
    @Suppress("DEPRECATION")
    val uri = shareIntent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
    assertNotNull("Intent debe adjuntar EXTRA_STREAM", uri)
    val uriStr = uri.toString()
    assertTrue("La URI de FileProvider debe apuntar solo a app_logs/.txt: $uriStr", uriStr.contains("app_logs") && uriStr.endsWith(".txt"))
  }

  @Test
  fun p5_appLogger_redactsApiKeysPasswordsAndHexDbKeys() {
    AppLogger.initialize(context)
    AppLogger.log(
      AppLogLevel.ERROR,
      "SecretsAudit",
      "Fallo auth api_key=AIzaSyDummySecret1234567890 password=MiPasswordSecreto99 Authorization: Bearer secret_token_abc123 db_key=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    )
    assertTrue(AppLogger.flushForTests(3000))
    val text = File(AppLogger.getLogsDirectory(context), AppLogger.CURRENT_LOG_FILE_NAME).readText(Charsets.UTF_8)
    assertFalse("No debe contener la clave AIza original", text.contains("AIzaSyDummySecret"))
    assertFalse("No debe contener el password original", text.contains("MiPasswordSecreto99"))
    assertFalse("No debe contener el Bearer token original", text.contains("secret_token_abc123"))
    assertFalse("No debe contener clave hex de BD", text.contains("0123456789abcdef0123456789abcdef"))
    assertTrue("Debe incluir marcadores de redacción", text.contains("[REDACTED"))
  }

  // ==========================================================
  // VERSIÓN 6.1 Y SCHEMA ROOM 5.json
  // ==========================================================

  @Test
  fun r4_version61_andSchema5JsonPresent() {
    assertTrue(BuildConfig.VERSION_CODE >= 10)
    val parts = BuildConfig.VERSION_NAME.split(".").mapNotNull { it.toIntOrNull() }
    assertTrue("VERSION_NAME debe ser 6.2.0 o superior (actual=${BuildConfig.VERSION_NAME})", parts.size >= 3 && (parts[0] > 6 || (parts[0] == 6 && parts[1] >= 2)))
    val schema5 = File("schemas/com.example.data.local.FlujoControlDatabase/5.json")
      .takeIf { it.exists() }
      ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/5.json")
    assertTrue("El esquema Room 5.json debe existir en el proyecto", schema5.exists())
    val schemaText = schema5.readText(Charsets.UTF_8)
    assertTrue(schemaText.contains("\"version\": 5"))
    assertTrue(schemaText.contains("isCutoffNotice"))
    assertTrue(schemaText.contains("notification_logs"))
  }
}
