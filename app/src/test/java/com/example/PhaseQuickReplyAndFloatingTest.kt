package com.example

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Looper
import android.util.TypedValue
import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.core.app.RemoteInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.MainViewModel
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseQuickReplyAndFloatingTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  private lateinit var context: Context

  private fun setBiometricLockPref(enabled: Boolean) {
    context.getSharedPreferences(ReminderNotificationWorker.PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean(MainViewModel.PREF_BIOMETRIC_LOCK_ENABLED, enabled)
      .commit()
  }

  private fun clearStartedActivities() {
    val appShadow = shadowOf(context as Application)
    while (appShadow.nextStartedActivity != null) {
      // drain queue
    }
  }

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    FlujoControlDatabase.resetInstanceForTests()
    context.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    setBiometricLockPref(false)
    ReminderNotificationWorker.setHideNotificationAmountsEnabled(context, false)
    AppLogger.initialize(context)
    AppLogger.clearLogs(context)
    AppLogger.flushForTests()
    shadowOf(context as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    QuickAddNotificationManager.cancelNotification(context)
  }

  @After
  fun tearDown() {
    QuickAddNotificationManager.cancelNotification(context)
    setBiometricLockPref(false)
    FlujoControlDatabase.resetInstanceForTests()
  }

  private fun buildRemoteInputReplyIntent(movementType: String, inputText: String): Intent {
    val intent = Intent(context, NotificationActionReceiver::class.java).apply {
      action = NotificationActionReceiver.ACTION_QUICK_ADD_REPLY
      putExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE, movementType)
    }
    val bundle = Bundle().apply {
      putCharSequence(QuickAddNotificationManager.KEY_AMOUNT, inputText)
    }
    RemoteInput.addResultsToIntent(
      arrayOf(RemoteInput.Builder(QuickAddNotificationManager.KEY_AMOUNT).setLabel("Monto").build()),
      intent,
      bundle
    )
    return intent
  }

  @Test
  fun qrf1_expenseRemoteInput_1500_createsSingleExpenseOf150000CentsWithoutLaunchingActivity(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    val dao = db.dao()
    dao.upsertAccount(
      AccountEntity(id = "acc_exp", name = "Débito Principal", type = "DEBIT", balanceCents = 5000_00L)
    )
    QuickAddNotificationManager.setDefaultExpenseAccount(context, "acc_exp")
    assertTrue(QuickAddNotificationManager.setEnabled(context, true))

    val initialNotif = QuickAddNotificationManager.buildAndPublish(context)
    assertNotNull(initialNotif)
    val expenseAction = initialNotif!!.actions[1]
    assertEquals("＋ Gasto", expenseAction.title.toString())
    val ri = expenseAction.remoteInputs?.firstOrNull()
    assertNotNull("La acción de gasto debe incluir RemoteInput", ri)
    assertEquals(QuickAddNotificationManager.KEY_AMOUNT, ri!!.resultKey)
    assertEquals("Monto", ri.label.toString())
    assertTrue(ri.choices.isNullOrEmpty())

    clearStartedActivities()
    val replyIntent = buildRemoteInputReplyIntent("EXPENSE", "1,500")
    NotificationActionReceiver.handleQuickAddReply(context, replyIntent)

    assertNull(
      "No debe abrir ninguna Activity cuando la respuesta en línea tiene éxito",
      shadowOf(context as Application).nextStartedActivity
    )

    val movements = dao.getAllMovementsList()
    assertEquals(1, movements.size)
    assertEquals("EXPENSE", movements.first().type)
    assertEquals(1500_00L, movements.first().amountCents)
    assertEquals("acc_exp", movements.first().accountId)

    val updatedAccount = dao.getAllAccountsList().first { it.id == "acc_exp" }
    assertEquals(3500_00L, updatedAccount.balanceCents)

    val nm = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
    val updatedNotif = nm.getNotification(QuickAddNotificationManager.QUICK_ADD_NOTIFICATION_ID)
    assertNotNull(updatedNotif)
    val notifText = updatedNotif!!.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    assertTrue("Debe confirmar gasto en cuenta: $notifText", notifText.contains("Gasto de $1,500 guardado en Débito Principal"))

    AppLogger.flushForTests(3000)
    val logText = AppLogger.readRecentLines(context, 30).joinToString("\n")
    assertTrue("AppLogger debe registrar confirmación: $logText", logText.contains("Gasto de $1,500 guardado en Débito Principal"))
  }

  @Test
  fun qrf2_invalidAmounts_abc_zero_empty_doNotCreateMovement_andShowError(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    val dao = db.dao()
    dao.upsertAccount(
      AccountEntity(id = "acc_inv", name = "Efectivo", type = "CASH", balanceCents = 2000_00L)
    )
    QuickAddNotificationManager.setDefaultExpenseAccount(context, "acc_inv")
    QuickAddNotificationManager.setEnabled(context, true)

    val nm = shadowOf(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
    for (badInput in listOf("abc", "0", "   ", "")) {
      val intent = buildRemoteInputReplyIntent("EXPENSE", badInput)
      NotificationActionReceiver.handleQuickAddReply(context, intent)

      assertEquals("Entrada '$badInput' no debe crear movimientos", 0, dao.getAllMovementsList().size)
      val notif = nm.getNotification(QuickAddNotificationManager.QUICK_ADD_NOTIFICATION_ID)
      assertNotNull(notif)
      val notifText = notif!!.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
      assertTrue(
        "Debe actualizar notificación con error para '$badInput': $notifText",
        notifText.contains("Monto no válido, inténtalo de nuevo")
      )
      assertEquals("Debe conservar las 3 acciones para reintentar", 3, notif.actions?.size ?: 0)
    }
    assertEquals(2000_00L, dao.getAllAccountsList().first().balanceCents)
  }

  @Test
  fun qrf3_transferWithoutDefaultPair_orSameAccount_opensFloatingFormWithoutInventingAccounts(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    val dao = db.dao()
    dao.upsertAccount(AccountEntity(id = "acc_1", name = "BBVA", type = "DEBIT", balanceCents = 4000_00L))
    dao.upsertAccount(AccountEntity(id = "acc_2", name = "Nu", type = "DEBIT", balanceCents = 1000_00L))
    QuickAddNotificationManager.setDefaultTransferPair(context, "", "")
    QuickAddNotificationManager.setEnabled(context, true)

    val notif = QuickAddNotificationManager.buildAndPublish(context)
    assertNotNull(notif)
    val transferAction = notif!!.actions[2]
    assertTrue(
      "Transferir sin par configurado NO debe llevar RemoteInput",
      transferAction.remoteInputs.isNullOrEmpty()
    )
    val transferPiIntent = shadowOf(transferAction.actionIntent).savedIntent
    assertEquals(QuickMovementWidgetActivity::class.java.name, transferPiIntent.component?.className)
    assertEquals("TRANSFER", transferPiIntent.getStringExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE))

    // Además, si llegara una respuesta directa sin par o con origen == destino, debe abrir el formulario sin inventar cuentas
    QuickAddNotificationManager.setDefaultTransferPair(context, "acc_1", "acc_1")
    clearStartedActivities()
    NotificationActionReceiver.handleQuickAddReply(context, buildRemoteInputReplyIntent("TRANSFER", "500"))

    val started = shadowOf(context as Application).nextStartedActivity
    assertNotNull("Debe abrir QuickMovementWidgetActivity si falta par válido", started)
    assertEquals(QuickMovementWidgetActivity::class.java.name, started.component?.className)
    assertEquals("TRANSFER", started.getStringExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE))
    assertEquals(0, dao.getAllMovementsList().size)
  }

  @Test
  fun qrf4_biometricLockEnabled_disablesDirectRemoteInput_andOpensProtectedForm(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    val dao = db.dao()
    dao.upsertAccount(AccountEntity(id = "acc_bio", name = "Débito Seguro", type = "DEBIT", balanceCents = 6000_00L))
    QuickAddNotificationManager.setDefaultExpenseAccount(context, "acc_bio")
    setBiometricLockPref(true)
    QuickAddNotificationManager.setEnabled(context, true)

    val notif = QuickAddNotificationManager.buildAndPublish(context)
    assertNotNull(notif)
    val notifText = notif!!.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    assertTrue("La notificación debe indicar el bloqueo biométrico: $notifText", notifText.contains("biométrico", ignoreCase = true))

    notif.actions.forEachIndexed { idx, action ->
      assertTrue("Con biometría activa la acción $idx NO debe tener RemoteInput", action.remoteInputs.isNullOrEmpty())
      assertEquals(
        QuickMovementWidgetActivity::class.java.name,
        shadowOf(action.actionIntent).savedIntent.component?.className
      )
    }

    // Incluso si se invocara NotificationActionReceiver manualmente, no debe saltarse biometría ni insertar movimiento
    clearStartedActivities()
    NotificationActionReceiver.handleQuickAddReply(context, buildRemoteInputReplyIntent("EXPENSE", "1500"))
    val started = shadowOf(context as Application).nextStartedActivity
    assertNotNull("Debe abrir el formulario protegido por biometría", started)
    assertEquals(QuickMovementWidgetActivity::class.java.name, started.component?.className)
    assertEquals(0, dao.getAllMovementsList().size)
    assertEquals(6000_00L, dao.getAllAccountsList().first().balanceCents)
  }

  @Test
  fun qrf5_floatingWidgetActivityDeclaresTranslucentFloatingThemeInManifestAndZeroDim() {
    val pm = context.packageManager
    val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_ACTIVITIES)
    val activityInfo = pkgInfo.activities?.firstOrNull {
      it.name == QuickMovementWidgetActivity::class.java.name
    }
    assertNotNull("QuickMovementWidgetActivity debe estar declarada en AndroidManifest.xml", activityInfo)
    assertEquals(
      "QuickMovementWidgetActivity debe usar Theme.MyApplication.FloatingDialog",
      R.style.Theme_MyApplication_FloatingDialog,
      activityInfo!!.theme
    )
    @Suppress("DEPRECATION")
    val expectedSoftInputAdjust = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
    assertEquals(
      "Debe conservar adjustResize en softInputMode",
      expectedSoftInputAdjust,
      activityInfo.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
    )

    // Verificar atributos del tema FloatingDialog
    val themedCtx = android.view.ContextThemeWrapper(context, R.style.Theme_MyApplication_FloatingDialog)
    val tv = TypedValue()
    assertTrue(themedCtx.theme.resolveAttribute(android.R.attr.windowIsTranslucent, tv, true))
    assertTrue("windowIsTranslucent debe ser true", tv.data != 0)
    assertTrue(themedCtx.theme.resolveAttribute(android.R.attr.windowIsFloating, tv, true))
    assertTrue("windowIsFloating debe ser true", tv.data != 0)
    assertTrue(themedCtx.theme.resolveAttribute(android.R.attr.windowNoTitle, tv, true))
    assertTrue("windowNoTitle debe ser true", tv.data != 0)
    assertTrue(themedCtx.theme.resolveAttribute(android.R.attr.backgroundDimAmount, tv, true))
    assertEquals(0.0f, tv.float, 0.01f)

    // Verificar en tiempo de ejecución que QuickMovementWidgetActivity quita FLAG_DIM_BEHIND y dimAmount = 0f
    ActivityScenario.launch<QuickMovementWidgetActivity>(
      Intent(context, QuickMovementWidgetActivity::class.java).apply {
        putExtra(FlujoQuickWidgetProvider.EXTRA_MOVEMENT_TYPE, "EXPENSE")
      }
    ).use { scenario ->
      scenario.onActivity { activity ->
        assertEquals(0f, activity.window.attributes.dimAmount, 0.001f)
        assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND)
      }
    }
  }

  @Test
  fun qrf6_settingsFirstEnableAutoAssignsDefaults_andRendersSelectorsAndHelpText(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    val dao = db.dao()
    dao.upsertAccount(AccountEntity(id = "liq_1", name = "Nómina BBVA", type = "DEBIT", balanceCents = 3000_00L))
    dao.upsertAccount(AccountEntity(id = "liq_2", name = "Efectivo Cartera", type = "CASH", balanceCents = 800_00L))

    val vm = MainViewModel(dao, context)
    vm.setQuickAddNotificationEnabled(true)

    val deadline = System.currentTimeMillis() + 3000L
    while (QuickAddNotificationManager.getDefaults(context).expenseAccountId.isBlank() && System.currentTimeMillis() < deadline) {
      Thread.sleep(25L)
      shadowOf(Looper.getMainLooper()).idle()
    }
    val defaults = QuickAddNotificationManager.getDefaults(context)
    assertEquals("liq_1", defaults.expenseAccountId)
    assertEquals("liq_1", defaults.incomeAccountId)
    assertEquals("liq_1", defaults.transferFromAccountId)
    assertEquals("liq_2", defaults.transferToAccountId)

    val toast = ShadowToast.getTextOfLatestToast().orEmpty()
    assertFalse("No debe reportar permiso bloqueado cuando POST_NOTIFICATIONS está concedido: $toast", toast.contains("permiso", ignoreCase = true))

    val state = com.example.viewmodel.FlujoUiState(
      accounts = dao.getAllAccountsList(),
      quickAddNotificationEnabled = true,
      quickAddDefaults = defaults
    )
    composeTestRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        SettingsScreen(
          state = state,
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
    composeTestRule.waitForIdle()
    composeTestRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("quick_add_defaults_section"))
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("quick_add_defaults_section").assertIsDisplayed()
    composeTestRule.onNodeWithText("Cuenta predeterminada para gastos").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithText("Cuenta predeterminada para ingresos").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithText("Desde la notificación puedes escribir el monto", substring = true).performScrollTo().assertIsDisplayed()
  }

  @Test
  fun qrf7_versionCode7_andVersionName613() {
    assertTrue(BuildConfig.VERSION_CODE >= 10)
    val parts = BuildConfig.VERSION_NAME.split(".").mapNotNull { it.toIntOrNull() }
    assertTrue("VERSION_NAME debe ser 6.2.0 o superior (actual=${BuildConfig.VERSION_NAME})", parts.size >= 3 && (parts[0] > 6 || (parts[0] == 6 && parts[1] >= 2)))
  }
}
