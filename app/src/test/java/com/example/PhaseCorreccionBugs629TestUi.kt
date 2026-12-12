package com.example

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.util.Log
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.WishlistEntity
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.data.security.SecurityAuditLogger
import com.example.domain.FinancialEngine
import com.example.ui.components.AccountFormDialog
import com.example.ui.components.GoalFormDialog
import com.example.ui.components.PayCardDialog
import com.example.ui.screens.WishlistScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.FlujoUiState
import java.io.File
import java.util.concurrent.TimeUnit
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

/**
 * Corrección de bugs v6.2.9 / code 19 (BD v8):
 * Pruebas Robolectric y Compose UI para:
 * - Bug 1: política KEEP al abrir app (sin reenrutar inmediato), guardia en AutoBackupWorker y depuración máx. 5.
 * - Bug 2: QuickAddForegroundService declarado con specialUse y ciclo startForeground/stopSelf.
 * - Bug 3: calendarios de solo lectura (sin teclado) en Preventas/Deseos y en toda la auditoría de diálogos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseCorreccionBugs629TestUi {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase
  private lateinit var tempBackupDir: File

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences(AutoBackupManager.PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
    AiCredentialsRepository(context).clearAllApiKeys()
    FlujoControlDatabase.resetInstanceForTests()
    AppLogger.initialize(context)
    AppLogger.clearLogs(context)
    AppLogger.flushForTests()
    SecurityAuditLogger.clearEvents()

    shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    runCatching {
      WorkManager.initialize(
        context,
        Configuration.Builder().setMinimumLoggingLevel(Log.DEBUG).build()
      )
    }

    db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    tempBackupDir = File(context.cacheDir, "bugs629_backups_${System.nanoTime()}").apply {
      mkdirs()
    }
  }

  @After
  fun tearDown() {
    runCatching { WorkManager.getInstance(context).cancelAllWork() }
    QuickAddNotificationManager.setEnabled(context, false, showBlockedToast = false)
    tempBackupDir.deleteRecursively()
    db.close()
    FlujoControlDatabase.resetInstanceForTests()
  }

  @Test
  fun bug1_02_syncKeepPolicy_workerIntervalGuard_andRetentionPruningAndFailurePreservesTimestamp() = runBlocking {
    val wm = WorkManager.getInstance(context)

    // Usuario activa respaldo semanal -> programa trabajo único con flex de 1h
    AutoBackupManager.saveSettingsAndSync(
      context = context,
      enabled = true,
      frequency = AutoBackupFrequency.WEEKLY
    )
    val initialInfos = wm.getWorkInfosForUniqueWork(AutoBackupManager.UNIQUE_AUTO_BACKUP_WORK_NAME).get()
      .filter { !it.state.isFinished }
    assertEquals(1, initialInfos.size)
    val initialId = initialInfos.first().id
    assertEquals(TimeUnit.DAYS.toMillis(7), initialInfos.first().periodicityInfo?.repeatIntervalMillis)
    assertEquals(TimeUnit.HOURS.toMillis(AutoBackupManager.AUTO_BACKUP_FLEX_HOURS), initialInfos.first().periodicityInfo?.flexIntervalMillis)

    // Al abrir la app repetidas veces -> syncScheduleFromPreferences usa KEEP y conserva el MISMO Work ID
    repeat(3) {
      AutoBackupManager.syncScheduleFromPreferences(context)
    }
    val afterSyncInfos = wm.getWorkInfosForUniqueWork(AutoBackupManager.UNIQUE_AUTO_BACKUP_WORK_NAME).get()
      .filter { !it.state.isFinished }
    assertEquals(1, afterSyncInfos.size)
    assertEquals(
      "syncScheduleFromPreferences debe usar KEEP y conservar la tarea existente sin re-encolarla",
      initialId,
      afterSyncInfos.first().id
    )

    // Guardia de AutoBackupWorker: si hubo un respaldo hace 1 hora con frecuencia semanal, omite sin notificar ni escribir
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val shadowNm = shadowOf(nm)
    nm.cancelAll()

    val recentTimestamp = 1_796_634_000_000L
    context.getSharedPreferences(AutoBackupManager.PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putLong(AutoBackupManager.PREF_AUTO_BACKUP_LAST_AT_MS, recentTimestamp)
      .commit()

    val guardResult = AutoBackupWorker.runAutoBackupWork(
      appContext = context,
      runAttemptCount = 0,
      nowMillis = recentTimestamp + TimeUnit.HOURS.toMillis(1)
    )
    assertEquals(ListenableWorker.Result.success(), guardResult)
    assertNull(
      "La guardia de intervalo no debe emitir notificación cuando omite el respaldo",
      shadowNm.getNotification(AutoBackupManager.AUTO_BACKUP_NOTIFICATION_ID)
    )

    // Verificar depuración automática a máx 5 archivos y que un fallo NO sobrescribe lastBackupAtMs
    val dao = db.dao()
    dao.upsertAccount(AccountEntity(id = "acc_b1", name = "Débito", type = "DEBIT", balance = 1000.0))
    repeat(7) { i ->
      val outcome = AutoBackupManager.executeAutoBackup(
        context = context,
        daoOverride = dao,
        directoryOverride = tempBackupDir,
        nowMillis = recentTimestamp + i * 60_000L,
        postNotification = false
      )
      assertTrue(outcome is AutoBackupRunOutcome.Success)
    }
    assertEquals(5, tempBackupDir.listFiles()?.size ?: 0)
    val lastSuccessTs = AutoBackupManager.readSettings(context).lastBackupAtMs

    val badFileAsDir = File(tempBackupDir, "blocking_file").apply { writeText("x") }
    val failOutcome = AutoBackupManager.executeAutoBackup(
      context = context,
      daoOverride = dao,
      directoryOverride = badFileAsDir,
      nowMillis = lastSuccessTs + 120_000L,
      postNotification = false
    )
    assertTrue(failOutcome is AutoBackupRunOutcome.Failure)
    assertEquals(
      "Un respaldo fallido no debe sobrescribir el timestamp del último respaldo exitoso",
      lastSuccessTs,
      AutoBackupManager.readSettings(context).lastBackupAtMs
    )
  }

  @Test
  fun bug2_01_quickAddForegroundService_manifestDeclarationAndLifecycle() {
    val pm = context.packageManager
    val pkgInfo = pm.getPackageInfo(
      context.packageName,
      PackageManager.GET_SERVICES or PackageManager.GET_PERMISSIONS
    )
    val permissions = pkgInfo.requestedPermissions?.toList().orEmpty()
    assertTrue(permissions.contains(Manifest.permission.FOREGROUND_SERVICE))
    assertTrue(permissions.contains(Manifest.permission.FOREGROUND_SERVICE_SPECIAL_USE))

    val serviceInfo = pkgInfo.services?.firstOrNull {
      it.name == QuickAddForegroundService::class.java.name
    }
    assertNotNull("QuickAddForegroundService debe estar declarado en AndroidManifest.xml", serviceInfo)
    assertEquals(
      ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
      serviceInfo!!.foregroundServiceType
    )

    // Activar notificación y arrancar servicio en Robolectric
    assertTrue(QuickAddNotificationManager.setEnabled(context, true, showBlockedToast = true))
    val controller = Robolectric.buildService(
      QuickAddForegroundService::class.java,
      Intent(context, QuickAddForegroundService::class.java).apply {
        action = QuickAddForegroundService.ACTION_START_OR_REFRESH
      }
    )
    val service = controller.create().startCommand(0, 0).get()
    val shadowService = shadowOf(service)
    assertEquals(
      QuickAddNotificationManager.QUICK_ADD_NOTIFICATION_ID,
      shadowService.lastForegroundNotificationId
    )
    assertNotNull(shadowService.lastForegroundNotification)

    // Al desactivar se detiene el servicio y se cancela la notificación 9901
    QuickAddNotificationManager.setEnabled(context, false, showBlockedToast = false)
    val nm = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
    assertNull(nm.getNotification(QuickAddNotificationManager.QUICK_ADD_NOTIFICATION_ID))
    assertFalse(QuickAddNotificationManager.isEnabled(context))
  }

  @Test
  fun bug3_01_wishlistAndAuditedDialogs_useReadOnlyCalendarPickersAndSaveIsoDates() {
    var savedItem: WishlistEntity? = null
    composeRule.setContent {
      MyApplicationTheme(darkTheme = false, themeColor = "ROYAL_SAPPHIRE", themeMode = "light") {
        WishlistScreen(
          state = FlujoUiState(wishlist = emptyList()),
          onRefreshRates = {},
          onOpenCurrencyHistory = {},
          onConvertToMxn = { amt, _ -> amt },
          onSaveItem = { savedItem = it },
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {},
          onExportExcel = {}
        )
      }
    }

    // Abrir diálogo de preventa desde el FAB
    composeRule.onNodeWithTag("new_wishlist_item_button").performClick()
    composeRule.waitForIdle()

    // Verificar que los campos de fecha son de solo lectura (sin entrada manual por teclado)
    val today = FinancialEngine.todayISO()
    val isReadOnly = SemanticsMatcher.expectValue(SemanticsProperties.IsEditable, false)
    composeRule.onNodeWithTag("wishlist_preorder_date_input").performScrollTo().assert(isReadOnly)
    composeRule.onNodeWithTag("wishlist_release_date_input").performScrollTo().assert(isReadOnly)

    // Abrir el DatePicker M3 desde el botón de calendario de Fecha reserva y confirmar
    composeRule.onNodeWithTag("wishlist_preorder_date_input_picker_btn").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("date_picker_confirm_button").assertIsDisplayed().performClick()
    composeRule.waitForIdle()

    // Abrir DatePicker M3 en Fecha de salida, confirmar y luego limpiar con "Limpiar fecha" para permitir vacío
    composeRule.onNodeWithTag("wishlist_release_date_input_picker_btn").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("date_picker_confirm_button").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_release_date_input_clear_btn").performScrollTo().performClick()
    composeRule.waitForIdle()

    // Llenar título y precio, guardar y validar formato ISO YYYY-MM-DD + releaseDate vacío permitido
    composeRule.onNodeWithTag("wishlist_title_input").performScrollTo().performTextInput("Figura Prueba")
    composeRule.onNodeWithTag("wishlist_price_input").performScrollTo().performTextInput("1500")
    composeRule.onNodeWithTag("save_wishlist_button").performClick()
    composeRule.waitForIdle()

    assertNotNull(savedItem)
    assertEquals("PREORDER", savedItem!!.type)
    assertEquals(today, savedItem!!.preorderDate)
    assertTrue(FinancialEngine.isValidIsoDate(savedItem!!.preorderDate))
    assertEquals("", savedItem!!.releaseDate)
  }

  @Test
  fun bug3_02_auditedDialogs_payCreditCardGoalAndAccountUseDatePickerFields() {
    val cardAccount = AccountEntity(
      id = "card_1",
      name = "TDC Prueba",
      type = "CREDIT",
      balance = 1200.0,
      creditLimit = 10000.0
    )
    val debitAccount = AccountEntity(
      id = "deb_1",
      name = "Débito",
      type = "DEBIT",
      balance = 5000.0
    )

    composeRule.setContent {
      MyApplicationTheme(darkTheme = false, themeColor = "ROYAL_SAPPHIRE", themeMode = "light") {
        PayCardDialog(
          debtAccount = cardAccount,
          liquidAccounts = listOf(debitAccount),
          accountCategories = emptyList(),
          obligations = emptyList(),
          onDismiss = {},
          onPay = { _, _, _, _, _ -> }
        )
      }
    }
    composeRule.onNodeWithTag("pay_card_date_input_picker_btn").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("date_picker_confirm_button").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
  }

  @Test
  fun bug3_03_goalAndAccountDialogs_useDatePickerFields() {
    composeRule.setContent {
      MyApplicationTheme(darkTheme = false, themeColor = "ROYAL_SAPPHIRE", themeMode = "light") {
        GoalFormDialog(
          initialGoal = null,
          liquidAccounts = emptyList(),
          onDismiss = {},
          onSave = { _, _ -> }
        )
      }
    }
    composeRule.onNodeWithTag("goal_deadline_input_picker_btn").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("date_picker_confirm_button").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
  }

  @Test
  fun bug3_04_accountFormDialog_creditEndDateUsesDatePickerField() {
    composeRule.setContent {
      MyApplicationTheme(darkTheme = false, themeColor = "ROYAL_SAPPHIRE", themeMode = "light") {
        AccountFormDialog(
          initialAccount = AccountEntity(
            id = "c_1",
            name = "TDC",
            type = "CREDIT",
            balance = 500.0,
            creditLimit = 5000.0
          ),
          accountCategories = emptyList(),
          onDismiss = {},
          onSave = { _, _, _, _, _ -> },
          onAddCategory = { _, _, _, _ -> },
          onDeleteCategory = {}
        )
      }
    }
    composeRule.onNodeWithTag("credit_end_date_input_picker_btn").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("date_picker_confirm_button").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithContentDescription("Limpiar fecha").assertIsDisplayed()
  }
}
