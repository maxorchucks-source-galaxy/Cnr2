package com.example

import android.content.ClipboardManager
import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.domain.AppScreen
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.local.WishlistEntity
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.data.security.SecurityAuditLogger
import com.example.domain.BackupAndAiHelper
import com.example.domain.FinancialEngine
import com.example.domain.FinancialMetrics
import com.example.domain.ObligationWithDue
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SettingsSection
import com.example.viewmodel.AiConfigState
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import com.example.viewmodel.SecuritySettingsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
import org.robolectric.shadows.ShadowToast

/**
 * Ronda 6.2.29 (code 39):
 * - Parte A: Contexto del Copiloto IA siempre fresco (incluye preventas), con encabezado de
 *   metadatos, sin exponer API keys, y botones Copiar contexto / Exportar contexto (.txt) idénticos
 *   a la vista previa.
 * - Parte B: Ajustes reorganizados en 8 apartados de pantalla completa, aviso de cambios sin
 *   guardar, conservación de valores previos y versión 6.2.29 / código 39.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseAjustesContexto641Test {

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

  private fun readNodeText(testTag: String): String {
    val node = composeRule.onNodeWithTag(testTag, useUnmergedTree = true).fetchSemanticsNode()
    val texts = node.config.getOrElseNullable(SemanticsProperties.Text) { null }
    return texts?.joinToString("") { it.text }.orEmpty()
  }

  @Test
  fun t01_contextUpdatesImmediatelyAfterNewMovementAndIncludesWishlist() {
    val today = FinancialEngine.todayISO()
    val secretKey = "AIzaSyREALTESTSECRETKEY999888777666555"

    runBlocking {
      db.dao().upsertAccount(
        AccountEntity(
          id = "acc_bbva",
          name = "BBVA Nómina",
          type = "DEBIT",
          balanceCents = 2_000_000L
        )
      )
      db.dao().upsertWishlistItem(
        WishlistEntity(
          id = "wish_miku",
          type = "PREORDER",
          title = "Nendoroid Miku 2027",
          store = "Nin-Nin Game",
          preorderDate = today,
          releaseDate = "2027-08-31",
          currency = "JPY",
          priceCents = 669_900L,
          status = "PENDING"
        )
      )
    }

    val creds = AiCredentialsRepository(context)
    creds.saveApiKey("GEMINI", secretKey)
    creds.saveProfileMetadata(
      userName = "Alex",
      model = "gemini-3.8-flash",
      priority = BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
      personalContext = "Priorizar ahorro",
      provider = "GEMINI",
      contextMode = BackupAndAiHelper.AiContextMode.FULL.key,
      ctxIncludeAccountNames = true,
      ctxIncludeBalances = true,
      ctxIncludeMovements = true,
      ctxMovementsLimit = 20,
      ctxIncludeObligations = true,
      ctxIncludeGoals = true
    )

    val vm = MainViewModel(db.dao(), context)
    activateUiState(vm)

    assertTrue(
      "Debe cargar cuenta y preventa iniciales",
      awaitCondition {
        vm.uiState.value.accounts.any { it.id == "acc_bbva" } &&
          vm.uiState.value.wishlist.any { it.id == "wish_miku" }
      }
    )

    val contextBefore = vm.buildCurrentAiContext("Resumen antes")
    assertTrue("Debe incluir encabezado Fecha de generación", contextBefore.contains("Fecha de generación: $today"))
    assertTrue("Debe incluir encabezado Modo de contexto", contextBefore.contains("Modo de contexto: Completo"))
    assertTrue("Debe incluir encabezado Tokens estimados", contextBefore.contains("Tokens estimados: ~"))
    assertTrue("Debe incluir la cuenta en modo Completo", contextBefore.contains("BBVA Nómina"))
    assertTrue("Debe incluir la preventa pendiente en modo Completo", contextBefore.contains("Nendoroid Miku 2027"))
    assertFalse("No debe incluir la nueva compra antes de registrarla", contextBefore.contains("Café Especial Oaxaca"))
    assertFalse("Nunca debe filtrar la API key al contexto", contextBefore.contains(secretKey))

    // Registrar un nuevo gasto en caliente sin reiniciar ViewModel
    vm.addMovement(
      date = today,
      type = "EXPENSE",
      amount = 185.0,
      accountId = "acc_bbva",
      title = "Café Especial Oaxaca",
      category = "Comida"
    )

    assertTrue(
      "El estado debe reflejar el movimiento recién creado",
      awaitCondition {
        vm.uiState.value.movements.any { it.title == "Café Especial Oaxaca" }
      }
    )

    val contextAfter = vm.buildCurrentAiContext("Resumen después")
    assertTrue("buildCurrentAiContext debe reflejar el nuevo movimiento al instante", contextAfter.contains("Café Especial Oaxaca"))
    assertTrue("buildCurrentAiContext debe seguir incluyendo la preventa", contextAfter.contains("Nendoroid Miku 2027"))
    assertFalse("Nunca debe exponer la API key tras actualizar", contextAfter.contains(secretKey))

    // Al volver a Ajustes -> Copiloto IA, la vista previa debe refrescarse sin reiniciar la app
    vm.navigateTo(AppScreen.SETTINGS)
    assertTrue(
      "La vista previa en Ajustes debe reflejar el movimiento y preventa sin reiniciar",
      awaitCondition {
        vm.uiState.value.aiContextPreview.contains("Café Especial Oaxaca") &&
          vm.uiState.value.aiContextPreview.contains("Nendoroid Miku 2027")
      }
    )
    assertFalse("La vista previa nunca debe exponer la API key", vm.uiState.value.aiContextPreview.contains(secretKey))
  }

  @Test
  fun t02_copyAndExportMatchPreviewExactly_anonymizedHidesNames_andNeverExposesApiKey() {
    val today = FinancialEngine.todayISO()
    val leakedKeyInFreeText = "AIzaSyFAKEKEY1234567890ABCDEFGHIJ"
    val storedKey = "AIzaSySTOREDSECRETKEY000111222333"
    AiCredentialsRepository(context).saveApiKey("GEMINI", storedKey)

    val accounts = listOf(
      AccountEntity(id = "acc_bbva", name = "BBVA Nómina", type = "DEBIT", balanceCents = 1_500_000L)
    )
    val movements = listOf(
      MovementEntity(
        id = "mov_1",
        date = today,
        type = "EXPENSE",
        amountCents = 25_000L,
        accountId = "acc_bbva",
        title = "Café Especial",
        category = "Comida"
      )
    )
    val obligations = listOf(
      ObligationEntity(
        id = "ob_1",
        title = "Internet Fibra",
        type = "EXPENSE",
        category = "Servicios",
        amountCents = 65_000L,
        frequency = "MONTHLY",
        dayOfMonth = 15
      )
    )
    val goals = listOf(
      GoalEntity(
        id = "goal_1",
        name = "Fondo Emergencia",
        targetCents = 5_000_000L,
        savedCents = 1_000_000L,
        deadline = "2027-06-01"
      )
    )
    val wishlist = listOf(
      WishlistEntity(
        id = "wish_1",
        type = "PREORDER",
        title = "Nendoroid Miku",
        store = "Nin-Nin Game",
        preorderDate = today,
        releaseDate = "2027-08-31",
        currency = "JPY",
        priceCents = 669_900L,
        status = "PENDING"
      )
    )
    val metrics = FinancialMetrics(
      liquid = 15_000.0,
      debt = 0.0,
      debtCards = 0.0,
      incM = 20_000.0,
      expM = 5_000.0,
      score = 90,
      next14 = listOf(ObligationWithDue(obligation = obligations.first(), due = today, days = 2, paid = false))
    )

    var exportedFileName: String? = null
    var exportedContent: String? = null
    var composeClipboard: ClipboardManager? = null

    val uiState = FlujoUiState(
      accounts = accounts,
      movements = movements,
      obligations = obligations,
      goals = goals,
      wishlist = wishlist,
      metrics = metrics,
      aiConfig = AiConfigState(
        userName = "Alex",
        provider = "GEMINI",
        model = "gemini-3.8-flash",
        priority = BackupAndAiHelper.AI_PRIORITY_FREE_NEUTRAL,
        freeContextText = "Nota privada con clave accidental $leakedKeyInFreeText",
        hasActiveProviderKey = false, // probar también cuando falta la API key
        contextMode = BackupAndAiHelper.AiContextMode.ANONYMIZED.key
      )
    )

    composeRule.setContent {
      composeClipboard = LocalContext.current.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
          SettingsScreen(
            state = uiState,
            initialSection = SettingsSection.AI_COPILOT,
            onToggleTheme = {},
            onSelectThemeColor = {},
            onSaveAiConfig = { _, _, _, _, _, _ -> },
            onTestGeminiConnection = { _, _, _, cb -> cb(false, "API key inválida") },
            onOpenCategoryManager = {},
            onTestImmediateNotification = {},
            onAlertUpcoming7Days = {},
            onScheduleNotification = { _, _, _ -> },
            onExportAiContext = { fileName, content ->
              exportedFileName = fileName
              exportedContent = content
            }
          )
        }
      }
    }

    composeRule.waitForIdle()
    val listTag = "settings_section_list_${SettingsSection.AI_COPILOT.key}"

    // Modo Anonimizado: ocultar nombres personales y redactar cualquier posible API key
    composeRule.onNodeWithTag(listTag).performScrollToNode(hasTestTag("settings_ai_context_preview_text"))
    val anonPreview = readNodeText("settings_ai_context_preview_text")
    assertTrue("Anonimizado debe incluir encabezado Fecha", anonPreview.contains("Fecha de generación: $today"))
    assertTrue("Anonimizado debe incluir encabezado Modo", anonPreview.contains("Modo de contexto: Anonimizado"))
    assertTrue("Anonimizado debe incluir encabezado Tokens", anonPreview.contains("Tokens estimados: ~"))
    assertFalse("Anonimizado no debe mostrar BBVA Nómina", anonPreview.contains("BBVA Nómina"))
    assertFalse("Anonimizado no debe mostrar Café Especial", anonPreview.contains("Café Especial"))
    assertFalse("Anonimizado no debe mostrar Nendoroid Miku", anonPreview.contains("Nendoroid Miku"))
    assertFalse("Nunca debe mostrar clave almacenada", anonPreview.contains(storedKey))
    assertFalse("Debe redactar claves accidentales en contexto libre", anonPreview.contains(leakedKeyInFreeText))

    // Copiar y Exportar deben funcionar incluso sin API key y coincidir exactamente con la vista previa
    ShadowToast.reset()
    composeRule.onNodeWithTag("copy_ai_context_button").performScrollTo().assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    shadowOf(Looper.getMainLooper()).idle()
    val clipboard = requireNotNull(composeClipboard)
    val copiedAnon = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
    val toastAnon = ShadowToast.getTextOfLatestToast()
    assertEquals("El texto copiado debe coincidir exactamente con la vista previa", anonPreview, copiedAnon)
    assertEquals("Debe mostrar aviso Contexto copiado", "Contexto copiado", toastAnon)

    composeRule.onNodeWithTag("export_ai_context_button").performScrollTo().assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    assertEquals("contexto-copiloto-$today.txt", exportedFileName)
    assertEquals("El texto exportado debe coincidir exactamente con la vista previa", anonPreview, exportedContent)

    // Cambiar a modo Completo: deben aparecer nombres reales y preventa, nunca API key
    composeRule.onNodeWithTag("settings_ctx_mode_full").performScrollTo().performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("settings_ai_context_preview_text").performScrollTo()
    val fullPreview = readNodeText("settings_ai_context_preview_text")
    assertTrue("Completo debe incluir Modo de contexto: Completo", fullPreview.contains("Modo de contexto: Completo"))
    assertTrue("Completo debe incluir BBVA Nómina", fullPreview.contains("BBVA Nómina"))
    assertTrue("Completo debe incluir Café Especial", fullPreview.contains("Café Especial"))
    assertTrue("Completo debe incluir Nendoroid Miku", fullPreview.contains("Nendoroid Miku"))
    assertFalse("Completo nunca debe incluir clave almacenada", fullPreview.contains(storedKey))
    assertFalse("Completo debe redactar claves accidentales", fullPreview.contains(leakedKeyInFreeText))

    ShadowToast.reset()
    composeRule.onNodeWithTag("copy_ai_context_button").performScrollTo().assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals(fullPreview, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    assertEquals("Contexto copiado", ShadowToast.getTextOfLatestToast())

    composeRule.onNodeWithTag("export_ai_context_button").performScrollTo().assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    assertEquals("contexto-copiloto-$today.txt", exportedFileName)
    assertEquals(fullPreview, exportedContent)
  }

  @Test
  fun t03_allEightSettingsSectionsOpenAndReturn_unsavedChangesWarn_savedValuesPreservedAndVersion629() {
    assertEquals("6.2.29", BuildConfig.VERSION_NAME)
    assertEquals(39, BuildConfig.VERSION_CODE)
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)

    val savedState = FlujoUiState(
      themeMode = "dark",
      showTelemetryBar = true,
      showCurrencyBar = true,
      hideAmountsOnHome = true,
      autoBackupEnabled = true,
      appLogDebugEnabled = true,
      defaultReminderDaysBefore = 3,
      defaultReminderHour = 9,
      securitySettings = SecuritySettingsState(
        biometricLockEnabled = true,
        biometricTimeoutMinutes = 5,
        hideInRecentsEnabled = true
      ),
      aiConfig = AiConfigState(
        userName = "Alex",
        provider = "GEMINI",
        model = "gemini-3.8-flash",
        freeContextText = "Contexto inicial"
      )
    )

    var latestState by mutableStateOf(savedState)

    composeRule.setContent {
      MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
          SettingsScreen(
            state = latestState,
            onToggleTheme = {},
            onSelectThemeColor = {},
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

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("settings_hub_list").assertIsDisplayed()

    // Recorrer los 8 apartados y comprobar que cada uno abre en pantalla completa y regresa al hub
    SettingsSection.entries.forEach { section ->
      composeRule.onNodeWithTag("settings_hub_list")
        .performScrollToNode(hasTestTag("settings_section_${section.key}"))
      composeRule.onNodeWithTag("settings_section_${section.key}").performClick()
      composeRule.waitForIdle()

      composeRule.onNodeWithTag("settings_section_header_${section.key}").assertIsDisplayed()

      when (section) {
        SettingsSection.TOP_BAR -> {
          composeRule.onNodeWithTag("toggle_telemetry_switch").assertIsOn()
        }
        SettingsSection.SECURITY -> {
          composeRule.onNodeWithTag("settings_section_list_${section.key}")
            .performScrollToNode(hasTestTag("hide_amounts_on_home_switch"))
          composeRule.onNodeWithTag("hide_amounts_on_home_switch").assertIsOn()
        }
        SettingsSection.BACKUP_DATA -> {
          composeRule.onNodeWithTag("auto_backup_switch").assertIsOn()
        }
        SettingsSection.LOGS -> {
          composeRule.onNodeWithTag("log_debug_switch").assertIsOn()
        }
        SettingsSection.ABOUT -> {
          val versionText = readNodeText("settings_about_version_text")
          assertTrue("Acerca de debe mostrar 6.2.29", versionText.contains("6.2.29"))
          assertTrue("Acerca de debe mostrar código 39", versionText.contains("39"))
        }
        else -> Unit
      }

      composeRule.onNodeWithTag("settings_section_back_button").performClick()
      composeRule.waitForIdle()
      composeRule.onNodeWithTag("settings_hub_list").assertIsDisplayed()
    }

    // Probar aviso de cambios sin guardar al editar Copiloto IA y presionar Volver
    composeRule.onNodeWithTag("settings_hub_list")
      .performScrollToNode(hasTestTag("settings_section_${SettingsSection.AI_COPILOT.key}"))
    composeRule.onNodeWithTag("settings_section_${SettingsSection.AI_COPILOT.key}").performClick()
    composeRule.waitForIdle()

    val aiListTag = "settings_section_list_${SettingsSection.AI_COPILOT.key}"
    composeRule.onNodeWithTag(aiListTag).performScrollToNode(hasTestTag("settings_free_context_input"))
    composeRule.onNodeWithTag("settings_free_context_input").performTextReplacement("Cambio sin guardar")
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("settings_section_back_button").performClick()
    composeRule.waitForIdle()

    // Debe mostrarse el diálogo de cambios sin guardar
    composeRule.onNodeWithTag("settings_unsaved_keep_editing_btn").assertIsDisplayed()
    composeRule.onNodeWithTag("settings_unsaved_keep_editing_btn").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("settings_section_header_${SettingsSection.AI_COPILOT.key}").assertIsDisplayed()

    // Ahora descartar y regresar al hub
    composeRule.onNodeWithTag("settings_section_back_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("settings_unsaved_discard_btn").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("settings_hub_list").assertIsDisplayed()
  }
}
