package com.example

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Looper
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.PreMigrationBackupManager
import com.example.data.security.AppLogger
import com.example.data.security.ExportShareHelper
import com.example.data.security.SecurityAuditLogger
import com.example.domain.AppScreen
import com.example.domain.BackupAndAiHelper
import com.example.domain.FinancialEngine
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.FlujoUiState
import com.example.widget.FlujoQuickWidgetProvider
import com.example.widget.QuickMovementWidgetActivity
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseRonda41Test {

  @get:Rule
  val composeTestRule = createEmptyComposeRule()

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    FlujoControlDatabase.resetInstanceForTests()
    FlujoControlDatabase.testPromotionFailureInjector = null
    FlujoControlDatabase.testPostMoveFailureInjector = null
    FlujoControlDatabase.testBackupWriteFailureInjector = null
    QuickAddNotificationManager.lastBlockedReasonForTests = null
    AppLogger.maxFileBytesForTests = AppLogger.DEFAULT_MAX_FILE_BYTES
    AppLogger.simulateDiskFailureForTests = false
    AppLogger.initialize(context)
    AppLogger.clearLogs(context)
    AppLogger.flushForTests()
    SecurityAuditLogger.clearEvents()
    shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    val nm = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
    nm.setNotificationsEnabled(true)
    ShadowToast.reset()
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
    FlujoControlDatabase.testPostMoveFailureInjector = null
    FlujoControlDatabase.testBackupWriteFailureInjector = null
    QuickAddNotificationManager.setEnabled(context, false, showBlockedToast = false)
    QuickAddNotificationManager.lastBlockedReasonForTests = null
    AppLogger.maxFileBytesForTests = AppLogger.DEFAULT_MAX_FILE_BYTES
    AppLogger.simulateDiskFailureForTests = false
    FlujoControlDatabase.resetInstanceForTests()
    context.deleteDatabase(FlujoControlDatabase.RECOVERY_DB_NAME)
    shadowOf(Looper.getMainLooper()).idle()
    androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
  }

  // ==========================================================
  // PUNTO 1 — Versión 6.1.1 y esquema Room v5 real (no vacío)
  // ==========================================================

  @Test
  fun r41_p1_version611_andSchema5JsonNonEmptyWithIdentityHash() {
    assertTrue(BuildConfig.VERSION_CODE >= 10)
    val parts = BuildConfig.VERSION_NAME.split(".").mapNotNull { it.toIntOrNull() }
    assertTrue("VERSION_NAME debe ser 6.2.0 o superior (actual=${BuildConfig.VERSION_NAME})", parts.size >= 3 && (parts[0] > 6 || (parts[0] == 6 && parts[1] >= 2)))

    val schema5 = File("schemas/com.example.data.local.FlujoControlDatabase/5.json")
      .takeIf { it.exists() }
      ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/5.json")
    assertTrue("El esquema Room 5.json debe existir", schema5.exists())
    assertTrue("El esquema 5.json no puede estar vacío (0 bytes)", schema5.length() > 1000L)
    val schemaText = schema5.readText(Charsets.UTF_8)
    assertTrue(schemaText.contains("\"version\": 5"))
    assertTrue(schemaText.contains("\"identityHash\": \"b26511cb2bd693cfc6a7c7cf685f4dcb\""))
    assertTrue(schemaText.contains("isCutoffNotice"))
    assertTrue(schemaText.contains("notification_logs"))
  }

  // ==========================================================
  // PUNTO 2 — Exportar JSON: pre-chequeo, AppLogger y Compartir
  // ==========================================================

  @Test
  fun r41_p2_resolveActivityNull_logsEventAndShowsSpecificMessage() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).create()
    val activity = controller.get()
    try {
      activity.customResolveExportActivityForTests = { null }
      activity.saveDocumentFile("flujocontrol_test.json", "{\"test\":1}", "application/json")
      shadowOf(Looper.getMainLooper()).idle()
      AppLogger.flushForTests(3000)

      val msg = activity.lastExportFeedbackForTests ?: ShadowToast.getTextOfLatestToast().orEmpty()
      assertTrue(
        "Debe mostrar el mensaje específico indicando usar Compartir respaldo: $msg",
        msg.contains("no tiene un gestor de archivos disponible", ignoreCase = true) &&
          msg.contains("Compartir respaldo", ignoreCase = true)
      )

      val logs = AppLogger.readRecentLines(context, 50).joinToString("\n")
      assertTrue(
        "AppLogger debe registrar el resolveActivity nulo: $logs",
        logs.contains("resolveActivity nulo")
      )
    } finally {
      controller.destroy()
      shadowOf(Looper.getMainLooper()).idle()
      androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
    }
  }

  @Test
  fun r41_p2_launchThrowsActivityNotFoundException_loggedToAppLoggerAndAudit() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).create()
    val activity = controller.get()
    try {
      activity.customResolveExportActivityForTests = {
        ComponentName("com.android.documentsui", "com.android.documentsui.picker.PickActivity")
      }
      activity.customLaunchExportForTests = { _, _ ->
        throw ActivityNotFoundException("No SAF handler found for ACTION_CREATE_DOCUMENT")
      }
      activity.saveDocumentFile("flujocontrol_test.json", "{\"test\":1}", "application/json")
      shadowOf(Looper.getMainLooper()).idle()
      AppLogger.flushForTests(3000)

      val logs = AppLogger.readRecentLines(context, 50).joinToString("\n")
      assertTrue(
        "AppLogger debe registrar ActivityNotFoundException: $logs",
        logs.contains("ActivityNotFoundException")
      )
      assertTrue(
        "El archivo físico app_log.txt también debe contener el fallo",
        File(AppLogger.getLogsDirectory(context), AppLogger.CURRENT_LOG_FILE_NAME)
          .readText(Charsets.UTF_8)
          .contains("ActivityNotFoundException")
      )
    } finally {
      controller.destroy()
      shadowOf(Looper.getMainLooper()).idle()
      androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
    }
  }

  @Test
  fun r41_p2_shareBackup_generatesActionSendWithJsonWithoutOpeningSafPicker() {
    val jsonBody = """{"version":3,"accounts":[]}"""
    val intent = ExportShareHelper.createShareDocumentIntent(
      context = context,
      fileName = "flujocontrol_respaldo_v3_2026-11-16.json",
      content = jsonBody,
      mimeType = "application/json"
    )
    assertNotNull("Debe generar Intent.ACTION_SEND válido", intent)
    assertEquals(Intent.ACTION_SEND, intent!!.action)
    assertEquals("application/json", intent.type)
    assertTrue((intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

    @Suppress("DEPRECATION")
    val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
    assertNotNull("Intent ACTION_SEND debe adjuntar EXTRA_STREAM", uri)
    val uriText = uri.toString()
    assertTrue(
      "La URI de FileProvider debe estar acotada exclusivamente a shared_exports/: $uriText",
      uriText.contains("shared_exports") && uriText.endsWith(".json")
    )

    val readBack = context.contentResolver.openInputStream(uri!!)?.bufferedReader()?.readText()
    assertEquals("El JSON adjunto debe coincidir exactamente", jsonBody, readBack)
  }

  // ==========================================================
  // PUNTO 3 — Constancia numérica exacta en migración 4 -> 5
  // ==========================================================

  @Test
  fun r41_p3_migration4To5_preservesExactCountsPerAccountSumsAndBalances_andLogsAuditSummary(): Unit = runBlocking {
    val dbName = "migration_audit_v4_v5.db"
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

    legacy.execSQL("INSERT INTO accounts VALUES ('acc_deb','Débito','BBVA','DEBIT',150050,NULL,NULL,NULL,NULL,NULL,NULL,NULL,NULL,'#10b981',NULL,'ACTIVE')")
    legacy.execSQL("INSERT INTO accounts VALUES ('acc_tdc','TDC Oro','Nu','CREDIT',45025,NULL,100000,1000000,12,28,NULL,NULL,NULL,'#3b82f6',NULL,'ACTIVE')")
    legacy.execSQL("INSERT INTO movements VALUES ('m_1','2026-11-01','INCOME',200000,'acc_deb',NULL,'Nómina','Salario',NULL,NULL,NULL)")
    legacy.execSQL("INSERT INTO movements VALUES ('m_2','2026-11-02','EXPENSE',49950,'acc_deb',NULL,'Súper','Alimentos',NULL,NULL,NULL)")
    legacy.execSQL("INSERT INTO movements VALUES ('m_3','2026-11-03','EXPENSE',45025,'acc_tdc',NULL,'Amazon','Compras',NULL,NULL,NULL)")
    legacy.execSQL("INSERT INTO obligations VALUES ('ob_cut','Corte de tarjeta: TDC Oro','DEBT_INSTALLMENT','Deudas',100000,'MONTHLY',12,NULL,NULL,NULL,0,'CASH_DEBIT_ONLY','acc_tdc',NULL,0,1,1,9,NULL)")
    legacy.execSQL("INSERT INTO obligations VALUES ('ob_pay','Pago TDC Oro','DEBT_INSTALLMENT','Deudas',100000,'MONTHLY',28,NULL,NULL,NULL,0,'CASH_DEBIT_ONLY','acc_tdc',NULL,0,1,1,9,NULL)")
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

    val accounts = migratedDb.dao().getAllAccountsList().associateBy { it.id }
    val movements = migratedDb.dao().getAllMovementsList()
    val obligations = migratedDb.dao().getAllObligationsList().associateBy { it.id }

    assertEquals(2, accounts.size)
    assertEquals(150050L, accounts["acc_deb"]?.balanceCents)
    assertEquals(45025L, accounts["acc_tdc"]?.balanceCents)

    assertEquals(3, movements.size)
    val sumByAccount = movements.groupBy { it.accountId }.mapValues { (_, list) -> list.sumOf { it.amountCents } }
    assertEquals(249950L, sumByAccount["acc_deb"])
    assertEquals(45025L, sumByAccount["acc_tdc"])

    assertTrue(obligations["ob_cut"]!!.isCutoffNotice)
    assertFalse(obligations["ob_pay"]!!.isCutoffNotice)

    AppLogger.flushForTests(3000)
    val logText = AppLogger.readRecentLines(context, 40).joinToString("\n")
    assertTrue(
      "AppLogger debe registrar constancia exacta de Migración 4→5 sin cambios: $logText",
      logText.contains("Migración 4→5:") && logText.contains("3 movimientos") &&
        logText.contains("2 cuentas") && logText.contains("sin cambios en importes")
    )

    migratedDb.close()
    context.deleteDatabase(dbName)
    Unit
  }

  // ==========================================================
  // PUNTO 4 — Visor de 150 líneas asíncrono + fallos de exportar en log
  // ==========================================================

  @Test
  fun r41_p4_logViewerShowsOver60LinesAsynchronously_andSubtitleExplainsScope() {
    for (idx in 1..120) {
      AppLogger.i("ViewerTest", "LINEA_VISOR_%03d".format(idx))
    }
    assertTrue(AppLogger.flushForTests(3000))

    ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
      scenario.onActivity { act ->
        act.setContentView(
          ComposeView(act).apply {
            setContent {
              MyApplicationTheme(darkTheme = true) {
                SettingsScreen(
                  state = FlujoUiState(currentScreen = AppScreen.SETTINGS),
                  onToggleTheme = {},
                  onSaveAiConfig = { _, _, _, _, _, _ -> },
                  onTestGeminiConnection = { _, _, _, _ -> },
                  onOpenCategoryManager = {},
                  onTestImmediateNotification = {},
                  onAlertUpcoming7Days = {},
                  onScheduleNotification = { _, _, _ -> }
                )
              }
            }
          }
        )
      }

      composeTestRule.waitForIdle()
      composeTestRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("app_logs_viewer"))

      var foundLine5 = false
      for (attempt in 0 until 100) {
        shadowOf(Looper.getMainLooper()).idle()
        composeTestRule.waitForIdle()
        if (composeTestRule.onAllNodesWithText("LINEA_VISOR_005", substring = true).fetchSemanticsNodes().isNotEmpty()) {
          foundLine5 = true
          break
        }
        Thread.sleep(50)
      }
      assertTrue(
        "El visor debe mostrar líneas más allá de las primeras 60 (p. ej. LINEA_VISOR_005 entre 120)",
        foundLine5
      )
      assertTrue(
        "El subtítulo del registro debe explicar qué registra",
        composeTestRule.onAllNodesWithText("errores de BD", substring = true).fetchSemanticsNodes().isNotEmpty()
      )
      assertTrue(
        "El botón Exportar log no bloquea el visor",
        composeTestRule.onAllNodesWithText("Exportar log", substring = true).fetchSemanticsNodes().isNotEmpty()
      )
    }
  }

  // ==========================================================
  // PUNTO 5 — Notificación permanente con RemoteViews + 3 acciones + aviso permiso
  // ==========================================================

  @Test
  fun r41_p5_quickAddNotification_hasCollapsedAndExpandedRemoteViewsWith3Buttons(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    db.dao().upsertAccount(AccountEntity(id = "a_qa_r41", name = "Nómina", type = "DEBIT", balanceCents = 4850_00L))

    assertTrue(QuickAddNotificationManager.setEnabled(context, true))
    val notif = QuickAddNotificationManager.buildAndPublish(context)
    assertNotNull(notif)

    // 1. Vista colapsada SIN desplegar: saldo + 2 botones visibles ("＋ Gasto", "⇄ Transferir")
    @Suppress("DEPRECATION")
    val collapsedRemoteViews = notif!!.contentView
    assertNotNull("Debe incluir RemoteViews colapsado visible sin desplegar", collapsedRemoteViews)
    val root = FrameLayout(context)
    val collapsedView = collapsedRemoteViews!!.apply(context, root)
    val balanceTv = collapsedView.findViewById<TextView>(R.id.notif_quick_balance)
    val btnExpense = collapsedView.findViewById<TextView>(R.id.notif_btn_expense)
    val btnTransfer = collapsedView.findViewById<TextView>(R.id.notif_btn_transfer)
    assertNotNull(balanceTv)
    assertTrue(balanceTv.text.toString().contains("4,850"))
    assertEquals("＋ Gasto", btnExpense.text.toString())
    assertEquals("⇄ Transferir", btnTransfer.text.toString())

    // 2. Vista desplegada: los 3 botones incluyendo "＋ Ingreso"
    @Suppress("DEPRECATION")
    val expandedRemoteViews = notif.bigContentView
    assertNotNull("Debe incluir RemoteViews expandido con los 3 botones", expandedRemoteViews)
    val expandedView = expandedRemoteViews!!.apply(context, root)
    assertEquals("＋ Ingreso", expandedView.findViewById<TextView>(R.id.notif_btn_income_exp).text.toString())
    assertEquals("＋ Gasto", expandedView.findViewById<TextView>(R.id.notif_btn_expense_exp).text.toString())
    assertEquals("⇄ Transferir", expandedView.findViewById<TextView>(R.id.notif_btn_transfer_exp).text.toString())

    // 3. Acciones nativas: INCOME y EXPENSE llevan RemoteInput hacia NotificationActionReceiver;
    // TRANSFER con 1 sola cuenta (sin par) abre el formulario flotante QuickMovementWidgetActivity
    assertEquals(3, notif.actions?.size ?: 0)
    assertEquals("INCOME", shadowOf(notif.actions[0].actionIntent).savedIntent.getStringExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE))
    assertTrue((notif.actions[0].remoteInputs?.size ?: 0) == 1)
    assertEquals("EXPENSE", shadowOf(notif.actions[1].actionIntent).savedIntent.getStringExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE))
    assertTrue((notif.actions[1].remoteInputs?.size ?: 0) == 1)
    assertEquals("TRANSFER", shadowOf(notif.actions[2].actionIntent).savedIntent.getStringExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE))
    assertEquals(QuickMovementWidgetActivity::class.java.name, shadowOf(notif.actions[2].actionIntent).savedIntent.component?.className)
    Unit
  }

  @Test
  fun r41_p5_quickAddNotification_withoutPermission_logsReasonAndNotifiesUser() {
    shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    val startedOk = QuickAddNotificationManager.setEnabled(context, true, showBlockedToast = true)
    assertFalse("Sin permiso POST_NOTIFICATIONS no debe reportar publicación exitosa", startedOk)

    shadowOf(Looper.getMainLooper()).idle()
    AppLogger.flushForTests(3000)

    val toastMsg = ShadowToast.getTextOfLatestToast() ?: QuickAddNotificationManager.lastBlockedReasonForTests.orEmpty()
    assertTrue(
      "Debe avisar al usuario qué activar: $toastMsg",
      toastMsg.contains("permiso de notificaciones", ignoreCase = true)
    )
    val logs = AppLogger.readRecentLines(context, 40).joinToString("\n")
    assertTrue("Debe registrar el motivo en AppLogger: $logs", logs.contains("permiso de notificaciones", ignoreCase = true))
  }

  @Test
  fun r41_p5_quickMovementWidgetActivity_savingExpenseUpdatesNotificationBalance(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    db.dao().upsertAccount(AccountEntity(id = "acc_qa_upd", name = "Débito QA", type = "DEBIT", balanceCents = 2000_00L))
    QuickAddNotificationManager.setEnabled(context, true)
    QuickAddNotificationManager.buildAndPublish(context)

    val nm = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
    val initialNotif = nm.getNotification(QuickAddNotificationManager.QUICK_ADD_NOTIFICATION_ID)
    assertNotNull(initialNotif)
    assertTrue(
      initialNotif!!.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString().orEmpty().contains("2,000")
    )

    val launchIntent = Intent(context, QuickMovementWidgetActivity::class.java).apply {
      putExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE, "EXPENSE")
    }
    ActivityScenario.launch<QuickMovementWidgetActivity>(launchIntent).use {
      composeTestRule.waitUntil(timeoutMillis = 5000) {
        composeTestRule.onAllNodesWithText("Guardar", substring = true).fetchSemanticsNodes().isNotEmpty()
      }
      composeTestRule.onNodeWithTag("movement_amount_input").performTextInput("350")
      composeTestRule.onNodeWithTag("movement_title_input").performTextInput("Cena")
      composeTestRule.onNodeWithTag("save_movement_button").performClick()

      var updatedText = ""
      var tries = 0
      while (!updatedText.contains("1,650") && tries < 60) {
        Thread.sleep(40)
        shadowOf(Looper.getMainLooper()).idle()
        updatedText = nm.getNotification(QuickAddNotificationManager.QUICK_ADD_NOTIFICATION_ID)
          ?.extras?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString().orEmpty()
        tries++
      }
      assertTrue(
        "Al guardar $350 desde QuickMovementWidgetActivity la notificación debe actualizar a $1,650 (actual=$updatedText)",
        updatedText.contains("1,650")
      )
    }
    Unit
  }

  // ==========================================================
  // PUNTO 6 — Mensajes honestos de RecoveredOnly y fallo post-move
  // ==========================================================

  @Test
  fun r41_p6_recoveredOnlyMessage_containsLiteralWarningVuelveARestaurarTrasReiniciar(): Unit = runBlocking {
    val primaryFile = context.getDatabasePath(PreMigrationBackupManager.DB_NAME)
    primaryFile.parentFile?.mkdirs()
    primaryFile.writeBytes("CORRUPT_HEADER".toByteArray())

    val validJson = BackupAndAiHelper.exportBackupJson(
      userName = "R41",
      accounts = listOf(AccountEntity(id = "a_r6", name = "Debito", type = "DEBIT", balanceCents = 1000_00L)),
      accountCategories = emptyList(),
      movements = emptyList(),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      wishlist = emptyList()
    )
    val bundle = BackupAndAiHelper.parseBackupJson(validJson, strictValidation = true)
    FlujoControlDatabase.restoreIntoRecoveryDatabase(context, bundle)

    // Falla ANTES de mover a primaria -> debe devolver RecoveredOnly
    FlujoControlDatabase.testPromotionFailureInjector = {
      throw IllegalStateException("Renombrado previo bloqueado")
    }
    val result = FlujoControlDatabase.promoteRecoveryDatabaseToPrimary(context, validJson)
    assertTrue("Debe devolver RecoveredOnly", result is FlujoControlDatabase.PromotionResult.RecoveredOnly)
    val reason = (result as FlujoControlDatabase.PromotionResult.RecoveredOnly).reason
    assertTrue(
      "El mensaje de RecoveredOnly debe incluir literalmente 'vuelve a restaurar tras reiniciar': $reason",
      reason.contains("vuelve a restaurar tras reiniciar")
    )
    Unit
  }

  @Test
  fun r41_p6_postMoveFailure_doesNotClaimRecoveryFileMissing(): Unit = runBlocking {
    val primaryFile = context.getDatabasePath(PreMigrationBackupManager.DB_NAME)
    primaryFile.parentFile?.mkdirs()
    primaryFile.writeBytes("CORRUPT_POST_MOVE".toByteArray())

    val validJson = BackupAndAiHelper.exportBackupJson(
      userName = "R41PostMove",
      accounts = listOf(AccountEntity(id = "a_pm", name = "Debito", type = "DEBIT", balanceCents = 1500_00L)),
      accountCategories = emptyList(),
      movements = emptyList(),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      wishlist = emptyList()
    )
    val bundle = BackupAndAiHelper.parseBackupJson(validJson, strictValidation = true)
    FlujoControlDatabase.restoreIntoRecoveryDatabase(context, bundle)

    // Falla DESPUÉS de haber movido los archivos de recuperación hacia primaryFile
    FlujoControlDatabase.testPostMoveFailureInjector = {
      throw IllegalStateException("Fallo simulado al reabrir primaria tras mover archivos")
    }
    val result = FlujoControlDatabase.promoteRecoveryDatabaseToPrimary(context, validJson)
    assertTrue("Debe devolver PromotionResult.Failed en fallo post-move", result is FlujoControlDatabase.PromotionResult.Failed)
    val reason = (result as FlujoControlDatabase.PromotionResult.Failed).reason
    assertFalse(
      "En fallo post-move NO debe decir que el archivo de recuperación ya no está disponible: $reason",
      reason.contains("archivo de recuperación ya no está disponible", ignoreCase = true)
    )
    assertTrue(
      "Debe aclarar honestamente que los datos ya fueron movidos a primaria: $reason",
      reason.contains("movidos a la base de datos primaria")
    )
    Unit
  }

  @Test
  fun r41_p2_android11NullResolveActivityDoesNotBlockExportOrRestore_andLaunchesDirectly() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).create()
    val activity = controller.get()
    try {
      var exportLaunchedWith: Pair<String, String>? = null
      var restoreLaunchedMimeTypes: Array<String>? = null
      activity.customResolveExportActivityForTests = null
      activity.customLaunchExportForTests = { name, mime -> exportLaunchedWith = name to mime }
      activity.customLaunchRestoreForTests = { mimes -> restoreLaunchedMimeTypes = mimes }

      // En Robolectric sin app externa registrada, resolveActivity(packageManager) devuelve null (similar a Android 11+ sin caché)
      // Debe intentar abrir igualmente sin abortar prematuramente.
      activity.saveDocumentFile("flujo_test.json", "{\"ok\":true}", "application/json")
      assertEquals("flujo_test.json" to "application/json", exportLaunchedWith)
      assertNull("No debe fijar mensaje de error si el launcher se ejecutó", activity.lastExportFeedbackForTests)

      activity.launchRestoreDocumentPicker()
      assertNotNull("launchRestoreDocumentPicker debe invocar el selector sin bloquear por resolveActivity == null", restoreLaunchedMimeTypes)
      assertTrue(restoreLaunchedMimeTypes!!.contains("application/json"))

      // Ahora simular ausencia real de gestor lanzando ActivityNotFoundException en restaurar
      activity.customLaunchRestoreForTests = {
        throw ActivityNotFoundException("No handler for OPEN_DOCUMENT")
      }
      activity.launchRestoreDocumentPicker()
      shadowOf(Looper.getMainLooper()).idle()
      val toast = ShadowToast.getTextOfLatestToast().orEmpty()
      assertTrue(
        "Solo ante ActivityNotFoundException real debe avisar ausencia de gestor al restaurar: $toast",
        toast.contains("no tiene un gestor de archivos disponible", ignoreCase = true)
      )
    } finally {
      controller.destroy()
      shadowOf(Looper.getMainLooper()).idle()
      androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
    }
  }

  @Test
  fun r41_p2_manifestDeclaresQueriesForSafShareAndHttps() {
    val candidates = listOf(
      File("src/main/AndroidManifest.xml"),
      File("app/src/main/AndroidManifest.xml")
    )
    val manifestFile = candidates.firstOrNull { it.exists() }
    assertNotNull("Debe existir AndroidManifest.xml", manifestFile)
    val xml = manifestFile!!.readText(Charsets.UTF_8)
    assertTrue("Debe declarar <queries> para Android 11+", xml.contains("<queries>"))
    assertTrue("Debe declarar CREATE_DOCUMENT en <queries>", xml.contains("android.intent.action.CREATE_DOCUMENT"))
    assertTrue("Debe declarar OPEN_DOCUMENT en <queries>", xml.contains("android.intent.action.OPEN_DOCUMENT"))
    assertTrue("Debe declarar GET_CONTENT en <queries>", xml.contains("android.intent.action.GET_CONTENT"))
    assertTrue("Debe declarar ACTION_SEND en <queries>", xml.contains("android.intent.action.SEND"))
    assertTrue("Debe declarar ACTION_VIEW https en <queries>", xml.contains("android.intent.action.VIEW") && xml.contains("android:scheme=\"https\""))
  }

  @Test
  fun r41_p2_realActivityResultLaunchers_doNotThrow16BitRequestCodeException() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).create()
    val activity = controller.get()
    try {
      activity.customResolveExportActivityForTests = null
      activity.customLaunchExportForTests = null
      activity.customLaunchRestoreForTests = null

      val activityShadow = shadowOf(activity)
      // Probar los 4 tipos de exportación a través de los launchers reales de ActivityResultRegistry
      activity.saveDocumentFile("real_backup.json", "{\"v\":3}", "application/json")
      val jsonLaunched = activityShadow.nextStartedActivityForResult
      assertNotNull("CreateDocument JSON debe lanzar startActivityForResult real sin error 16-bit", jsonLaunched)
      assertEquals(Intent.ACTION_CREATE_DOCUMENT, jsonLaunched.intent.action)

      activity.saveDocumentFile("real_movs.csv", "a,b\n1,2", "text/csv")
      val csvLaunched = activityShadow.nextStartedActivityForResult
      assertNotNull("CreateDocument CSV debe lanzar startActivityForResult real sin error 16-bit", csvLaunched)
      assertEquals(Intent.ACTION_CREATE_DOCUMENT, csvLaunched.intent.action)

      activity.saveDocumentFile("real_enc.flujo", "ENC", "application/octet-stream")
      val flujoLaunched = activityShadow.nextStartedActivityForResult
      assertNotNull("CreateDocument .flujo debe lanzar startActivityForResult real sin error 16-bit", flujoLaunched)
      assertEquals(Intent.ACTION_CREATE_DOCUMENT, flujoLaunched.intent.action)

      activity.saveDocumentFile("real_rep.html", "<html></html>", "text/html")
      val htmlLaunched = activityShadow.nextStartedActivityForResult
      assertNotNull("CreateDocument HTML debe lanzar startActivityForResult real sin error 16-bit", htmlLaunched)
      assertEquals(Intent.ACTION_CREATE_DOCUMENT, htmlLaunched.intent.action)

      activity.launchRestoreDocumentPicker()
      val restoreLaunched = activityShadow.nextStartedActivityForResult
      assertNotNull("OpenDocument Restaurar debe lanzar startActivityForResult real sin error 16-bit", restoreLaunched)
      assertEquals(Intent.ACTION_OPEN_DOCUMENT, restoreLaunched.intent.action)

      AppLogger.flushForTests(3000)
      val logs = AppLogger.readRecentLines(context, 60).joinToString("\n")
      assertFalse(
        "No debe existir IllegalArgumentException ni error 16-bit en el log: $logs",
        logs.contains("lower 16 bits", ignoreCase = true) || logs.contains("IllegalArgumentException")
      )
      assertNull("No debe fijar mensaje de error de exportación tras lanzamientos exitosos", activity.lastExportFeedbackForTests)
    } finally {
      controller.destroy()
      shadowOf(Looper.getMainLooper()).idle()
      androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
    }
  }
}
