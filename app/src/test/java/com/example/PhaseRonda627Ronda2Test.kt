package com.example

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import android.util.Log
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.data.security.SecurityAuditLogger
import com.example.domain.BackupAndAiHelper
import com.example.domain.FinancialEngine
import com.example.ui.components.MovementFormDialog
import com.example.ui.components.ObligationFormDialog
import com.example.ui.components.resolvePreselectedMovementAccountId
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Ronda 2 (v6.2.6 / code 16 / BD v8):
 * 1. Respaldo automático periódico (WorkManager intervalos 1/7/15/30d, cancelación OFF,
 *    formato BackupBundleV3, nombre distinto, retención máx. 5 y notificaciones).
 * 2. Movimientos: preselección desde filtro activo > lastMovementAccountId > primera elegible.
 * 3. Movimientos y Pagos programados: selector DatePicker M3 de solo lectura y formato YYYY-MM-DD.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp-xhdpi")
class PhaseRonda627Ronda2Test {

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
    tempBackupDir = File(context.cacheDir, "ronda2_auto_backups_${System.nanoTime()}").apply {
      mkdirs()
    }
  }

  @After
  fun tearDown() {
    runCatching { WorkManager.getInstance(context).cancelAllWork() }
    tempBackupDir.deleteRecursively()
    db.close()
    FlujoControlDatabase.resetInstanceForTests()
  }

  @Test
  fun r2_01_autoBackupWorkManagerSchedule_intervalsSwitchAndOffCancellation() {
    val vm = MainViewModel(db.dao(), context)
    composeRule.setContent {
      val state by vm.uiState.collectAsState()
      MyApplicationTheme(
        darkTheme = state.isDarkTheme,
        themeColor = state.themeColor,
        themeMode = state.themeMode
      ) {
        SettingsScreen(
          state = state,
          onToggleTheme = {},
          onSaveAiConfig = { _, _, _, _, _, _ -> },
          onTestGeminiConnection = { _, _, _, _ -> },
          onOpenCategoryManager = {},
          onTestImmediateNotification = {},
          onAlertUpcoming7Days = {},
          onScheduleNotification = { _, _, _ -> },
          onToggleAutoBackup = { vm.setAutoBackupEnabled(it) },
          onSelectAutoBackupFrequency = { vm.setAutoBackupFrequency(it) }
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("auto_backup_card"))
    composeRule.onNodeWithTag("auto_backup_switch").performScrollTo().assertIsOff()

    val wm = WorkManager.getInstance(context)

    fun assertActiveIntervalDays(expectedDays: Long, freq: AutoBackupFrequency) {
      val infos = wm.getWorkInfosForUniqueWork(AutoBackupManager.UNIQUE_AUTO_BACKUP_WORK_NAME).get()
      val active = infos.filter { !it.state.isFinished }
      assertEquals("Debe haber exactamente 1 tarea periódica activa para ${freq.key}", 1, active.size)
      val info = active.first()
      assertEquals(
        TimeUnit.DAYS.toMillis(expectedDays),
        info.periodicityInfo?.repeatIntervalMillis
      )
      assertTrue(
        "Debe contener etiqueta de frecuencia ${freq.key}",
        info.tags.contains(AutoBackupManager.tagForFrequency(freq))
      )
    }

    // Activar switch -> programa frecuencia por defecto (Semanal = 7 días)
    composeRule.onNodeWithTag("auto_backup_switch").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("auto_backup_switch").assertIsOn()
    assertActiveIntervalDays(7L, AutoBackupFrequency.WEEKLY)

    // Cambiar a Diaria (1 día), Quincenal (15 días) y Mensual (30 días)
    composeRule.onNodeWithTag("auto_backup_freq_DAILY").performScrollTo().performClick()
    composeRule.waitForIdle()
    assertActiveIntervalDays(1L, AutoBackupFrequency.DAILY)

    composeRule.onNodeWithTag("auto_backup_freq_BIWEEKLY").performScrollTo().performClick()
    composeRule.waitForIdle()
    assertActiveIntervalDays(15L, AutoBackupFrequency.BIWEEKLY)

    composeRule.onNodeWithTag("auto_backup_freq_MONTHLY").performScrollTo().performClick()
    composeRule.waitForIdle()
    assertActiveIntervalDays(30L, AutoBackupFrequency.MONTHLY)

    // Desactivar switch -> cancela el trabajo y no deja tareas activas
    composeRule.onNodeWithTag("auto_backup_switch").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("auto_backup_switch").assertIsOff()
    val infosAfterOff = wm.getWorkInfosForUniqueWork(AutoBackupManager.UNIQUE_AUTO_BACKUP_WORK_NAME).get()
    assertTrue(
      "Al desactivar no debe quedar trabajo periódico activo",
      infosAfterOff.all { it.state == WorkInfo.State.CANCELLED || it.state.isFinished }
    )
  }

  @Test
  fun r2_02_autoBackupExecution_validBackupBundleV3_retention5_andNotifications() = runBlocking {
    val dao = db.dao()
    dao.upsertAccount(
      AccountEntity(
        id = "acc_1",
        name = "BBVA Nómina",
        type = "DEBIT",
        balance = 8500.0
      )
    )
    dao.insertMovement(
      MovementEntity(
        id = "mov_1",
        date = "2026-12-05",
        type = "EXPENSE",
        amount = 240.0,
        accountId = "acc_1",
        title = "Supermercado",
        category = "Comida"
      )
    )
    dao.upsertObligation(
      ObligationEntity(
        id = "ob_1",
        title = "Internet",
        type = "EXPENSE",
        category = "Servicios",
        amount = 599.0,
        frequency = "MONTHLY",
        dayOfMonth = 15,
        done = false
      )
    )

    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val shadowNm = shadowOf(notificationManager)
    notificationManager.cancelAll()

    // Cuando está desactivado NO guarda archivo ni manda notificaciones
    val disabledOutcome = AutoBackupManager.executeAutoBackup(
      context = context,
      daoOverride = dao,
      directoryOverride = tempBackupDir
    )
    assertTrue(disabledOutcome is AutoBackupRunOutcome.SkippedDisabled)
    assertEquals(0, tempBackupDir.listFiles()?.size ?: 0)
    assertEquals(0, shadowNm.allNotifications.size)

    // Activar respaldo diario
    AutoBackupManager.saveSettingsAndSync(
      context = context,
      enabled = true,
      frequency = AutoBackupFrequency.DAILY
    )

    val baseMillis = 1_796_634_000_000L // Base fija determinista
    val createdNames = mutableListOf<String>()
    repeat(7) { idx ->
      val ts = baseMillis + idx * 60_000L
      val outcome = AutoBackupManager.executeAutoBackup(
        context = context,
        daoOverride = dao,
        directoryOverride = tempBackupDir,
        nowMillis = ts,
        postNotification = true
      )
      assertTrue("El respaldo #$idx debe ser exitoso", outcome is AutoBackupRunOutcome.Success)
      val success = outcome as AutoBackupRunOutcome.Success
      assertTrue(
        "El nombre debe cumplir flujocontrol_respaldo_auto_YYYY-MM-DD_HHmm.json: ${success.fileName}",
        Regex("^flujocontrol_respaldo_auto_\\d{4}-\\d{2}-\\d{2}_\\d{4}\\.json$").matches(success.fileName)
      )
      createdNames.add(success.fileName)
    }

    // Retención estricta: solo los últimos 5 archivos
    val keptFiles = tempBackupDir.listFiles()?.sortedBy { it.name }.orEmpty()
    assertEquals("Solo deben conservarse los 5 respaldos más recientes", 5, keptFiles.size)
    assertFalse("El archivo más antiguo debe eliminarse", keptFiles.any { it.name == createdNames[0] })
    assertFalse("El segundo más antiguo debe eliminarse", keptFiles.any { it.name == createdNames[1] })
    assertTrue("El más reciente debe conservarse", keptFiles.any { it.name == createdNames[6] })

    // El archivo usa el mismo generador BackupBundleV3 del respaldo manual
    val latestJson = keptFiles.last().readText(Charsets.UTF_8)
    val parsed = BackupAndAiHelper.parseBackupJson(latestJson, strictValidation = true)
    assertEquals(1, parsed.accounts.size)
    assertEquals("BBVA Nómina", parsed.accounts.first().name)
    assertEquals(1, parsed.movements.size)
    assertEquals(1, parsed.obligations.size)

    // Notificación de éxito contiene nombre de archivo
    val latestNotif = shadowNm.getNotification(AutoBackupManager.AUTO_BACKUP_NOTIFICATION_ID)
    assertNotNull("Debe existir notificación tras respaldo exitoso", latestNotif)
    val latestTitle = latestNotif.extras.getString(android.app.Notification.EXTRA_TITLE).orEmpty()
    val latestText = latestNotif.extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString().orEmpty()
    assertEquals("Respaldo automático completado", latestTitle)
    assertTrue("La notificación debe incluir el nombre del archivo", latestText.contains(createdNames.last()))

    // Simular error de escritura (pasando un archivo normal en lugar de carpeta) -> notifica motivo de error
    val invalidDirAsFile = File(tempBackupDir, "not_a_directory.tmp").apply { writeText("x") }
    val failOutcome = AutoBackupManager.executeAutoBackup(
      context = context,
      daoOverride = dao,
      directoryOverride = invalidDirAsFile,
      nowMillis = baseMillis + 8 * 60_000L,
      postNotification = true
    )
    assertTrue(failOutcome is AutoBackupRunOutcome.Failure)
    val errNotif = shadowNm.getNotification(AutoBackupManager.AUTO_BACKUP_NOTIFICATION_ID)
    val errTitle = errNotif.extras.getString(android.app.Notification.EXTRA_TITLE).orEmpty()
    assertEquals("Error en respaldo automático", errTitle)
  }

  @Test
  fun r2_03_movementAccountPreselection_priorityAndLastUsedPersistence() {
    val dao = db.dao()
    val acc1 = AccountEntity(id = "acc_debit_1", name = "Nómina BBVA", type = "DEBIT", balance = 5000.0)
    val acc2 = AccountEntity(id = "acc_debit_2", name = "Efectivo Cartera", type = "CASH", balance = 1200.0)
    val acc3 = AccountEntity(id = "acc_credit_1", name = "TDC Oro", type = "CREDIT", balance = 800.0, creditLimit = 10000.0)
    runBlocking { dao.upsertAccounts(listOf(acc1, acc2, acc3)) }

    val eligibleExpense = listOf(acc1, acc2, acc3)
    // 1. Filtro activo gana sobre lastUsedAccountId
    assertEquals(
      "acc_debit_2",
      resolvePreselectedMovementAccountId("acc_debit_2", "acc_debit_1", eligibleExpense)
    )
    // 2. Sin filtro activo -> usa lastUsedAccountId si sigue vigente
    assertEquals(
      "acc_debit_2",
      resolvePreselectedMovementAccountId(null, "acc_debit_2", eligibleExpense)
    )
    // 3. Filtro "ALL" y lastUsed inexistente -> primera elegible
    assertEquals(
      "acc_debit_1",
      resolvePreselectedMovementAccountId("ALL", "acc_borrada", eligibleExpense)
    )

    // Verificar persistencia real de lastMovementAccountId en MainViewModel
    val vm1 = MainViewModel(dao, context)
    vm1.addMovement(
      date = "2026-12-06",
      type = "EXPENSE",
      amount = 150.0,
      accountId = "acc_debit_2",
      title = "Café",
      category = "Comida"
    )
    // Drenar Main Looper mientras la corrutina IO -> Main concluye
    val prefs = context.getSharedPreferences(AutoBackupManager.PREFS_NAME, Context.MODE_PRIVATE)
    var savedPref: String? = null
    repeat(60) {
      shadowOf(Looper.getMainLooper()).idle()
      savedPref = prefs.getString(MainViewModel.PREF_LAST_MOVEMENT_ACCOUNT_ID, null)
      if (savedPref == "acc_debit_2") return@repeat
      Thread.sleep(25)
    }
    assertEquals("acc_debit_2", savedPref)
    val vm2 = MainViewModel(dao, context)
    assertEquals("acc_debit_2", vm2.uiState.value.lastMovementAccountId)

    // Verificar UI del formulario MovementFormDialog con filtro activo
    var savedAccountId = ""
    composeRule.setContent {
      MaterialTheme {
        MovementFormDialog(
          accounts = listOf(acc1, acc2, acc3),
          accountCategories = emptyList(),
          activeAccountFilterId = "acc_debit_2",
          lastUsedAccountId = "acc_debit_1",
          onDismiss = {},
          onSaveMovement = { _, _, _, accountId, _, _, _ -> savedAccountId = accountId }
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("movement_amount_input").performScrollTo().performTextInput("95")
    composeRule.onNodeWithTag("save_movement_button").performClick()
    composeRule.waitForIdle()

    assertEquals("acc_debit_2", savedAccountId)
  }

  @Test
  fun r2_04_datePickerSelectors_zeroPaddedIsoFormat_pastAndFutureDates_andReadOnlyInputs() {
    // 1. Formato estricto YYYY-MM-DD para días/meses de un solo dígito (pasado y futuro)
    val pastUtcMillis = LocalDate.of(2024, 3, 5).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val futureUtcMillis = LocalDate.of(2028, 1, 9).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    assertEquals("2024-03-05", FinancialEngine.epochMillisFromDatePickerToIso(pastUtcMillis))
    assertEquals("2028-01-09", FinancialEngine.epochMillisFromDatePickerToIso(futureUtcMillis))

    val acc = AccountEntity(id = "acc_d1", name = "Débito", type = "DEBIT", balance = 4000.0)
    var showObligationDialog by mutableStateOf(false)
    var savedMovementDate = ""

    composeRule.setContent {
      MaterialTheme {
        if (!showObligationDialog) {
          MovementFormDialog(
            accounts = listOf(acc),
            accountCategories = emptyList(),
            onDismiss = {},
            onSaveMovement = { date, _, _, _, _, _, _ -> savedMovementDate = date }
          )
        } else {
          ObligationFormDialog(
            initialObligation = null,
            accounts = listOf(acc),
            accountCategories = emptyList(),
            onDismiss = {},
            onSave = {}
          )
        }
      }
    }

    composeRule.waitForIdle()
    val today = FinancialEngine.todayISO()
    composeRule.onNodeWithTag("movement_date_input").performScrollTo().assertTextContains(today, substring = true)

    // Tocar el campo de fecha abre el DatePickerDialog (sin edición manual)
    composeRule.onNodeWithTag("movement_date_input").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("date_picker_confirm_button").assertIsDisplayed().performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("movement_amount_input").performScrollTo().performTextInput("120")
    composeRule.onNodeWithTag("save_movement_button").performClick()
    composeRule.waitForIdle()
    assertTrue(
      "La fecha guardada debe mantener formato YYYY-MM-DD: $savedMovementDate",
      Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(savedMovementDate)
    )

    // Cambiar a ObligationFormDialog y verificar selector DatePicker en pago programado "Única vez"
    composeRule.runOnUiThread { showObligationDialog = true }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Mensual").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Única vez").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("obligation_once_due_date_input").performScrollTo().assertTextContains(today, substring = true)
    composeRule.onNodeWithTag("obligation_once_due_date_input").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("date_picker_confirm_button").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
  }
}
