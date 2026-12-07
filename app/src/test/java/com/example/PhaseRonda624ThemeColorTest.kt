package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.domain.BackupAndAiHelper
import com.example.domain.FinancialEnums
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.M3ThemePalettes
import com.example.ui.theme.buildFlujoM3ColorScheme
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
 * Ronda 6.2.4 — Unificación de claves de tema + Color personalizado M3 con contraste WCAG AA.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhaseRonda624ThemeColorTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase
  private lateinit var vm: MainViewModel

  private val tenPaletteKeys = listOf(
    "ROYAL_BLUE",
    "EMERALD",
    "INDIGO_VIOLET",
    "RUBY_ROSE",
    "AMBER_GOLD",
    "OCEAN_CYAN",
    "CORAL_ORANGE",
    "FOREST_TEAL",
    "AMETHYST_PURPLE",
    "TITANIUM_SLATE"
  )

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences(ReminderNotificationWorker.PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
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

  private fun awaitCondition(timeoutMs: Long = 4000L, predicate: () -> Boolean): Boolean {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      if (predicate()) return true
      Thread.sleep(20L)
    }
    shadowOf(Looper.getMainLooper()).idle()
    return predicate()
  }

  @Test
  fun test1_sanitizeThemeColor_acceptsAll10PalettesPlusPureWhiteMono_andRejectsInvalidKeys() {
    assertEquals("PURE_WHITE_MONO", FinancialEnums.sanitizeThemeColor("PURE_WHITE_MONO"))
    assertEquals("PURE_WHITE_MONO", FinancialEnums.sanitizeThemeColor(" pure_white_mono "))
    assertEquals("CUSTOM", FinancialEnums.sanitizeThemeColor("CUSTOM"))

    for (key in tenPaletteKeys) {
      assertEquals(
        "Debe aceptar la clave real de paleta $key",
        key,
        FinancialEnums.sanitizeThemeColor(key)
      )
      assertEquals(
        "Debe aceptar minúsculas/espacios para $key",
        key,
        FinancialEnums.sanitizeThemeColor(" ${key.lowercase()} ")
      )
    }

    // Claves obsoletas o inválidas deben regresar al neutro PURE_WHITE_MONO
    val invalidKeys = listOf(
      null,
      "",
      "   ",
      "UNKNOWN_THEME",
      "ROYAL_SAPPHIRE",
      "EMERALD_MINT",
      "CRIMSON_ROSE"
    )
    for (bad in invalidKeys) {
      assertEquals(
        "Clave inválida '$bad' debe caer a PURE_WHITE_MONO",
        "PURE_WHITE_MONO",
        FinancialEnums.sanitizeThemeColor(bad)
      )
    }
  }

  @Test
  fun test2_findByKey_returnsExactPaletteForAll10_andDistinctColorSchemes() {
    val mono = M3ThemePalettes.findByKey("PURE_WHITE_MONO")
    assertEquals("PURE_WHITE_MONO", mono.key)

    val lightPrimaries = mutableSetOf<Color>()
    for (key in tenPaletteKeys) {
      val seed = M3ThemePalettes.findByKey(key)
      assertEquals("findByKey($key) no debe caer al fallback", key, seed.key)
      assertNotEquals("Paleta $key no debe resolver a PURE_WHITE_MONO", mono.hex, seed.hex)

      val lightScheme = buildFlujoM3ColorScheme(themeColorKey = key, themeMode = "light")
      val darkScheme = buildFlujoM3ColorScheme(themeColorKey = key, themeMode = "m3dark")
      assertEquals(seed.primaryLight, lightScheme.primary)
      assertEquals(seed.primaryDark, darkScheme.primary)
      lightPrimaries.add(lightScheme.primary)
    }
    assertEquals("Las 10 paletas deben producir 10 primaries distintos", 10, lightPrimaries.size)
  }

  @Test
  fun test3_customThemeColor_validHexEnforcesWcagContrast_andInvalidHexFallsBackSafely() {
    val testHexes = listOf("#2563EB", "#FFEB3B", "#000000", "#FFFFFF", "#10B981", "#BE123C")
    val modes = listOf("light", "m3dark", "dark")

    for (hex in testHexes) {
      for (mode in modes) {
        val scheme = buildFlujoM3ColorScheme(
          themeColorKey = "CUSTOM",
          themeMode = mode,
          customThemeColorHex = hex
        )
        val primaryRatio = M3ThemePalettes.wcagContrastRatio(scheme.onPrimary, scheme.primary)
        assertTrue(
          "onPrimary contrast failed for hex=$hex, mode=$mode: ratio=$primaryRatio",
          primaryRatio >= 4.5
        )
        assertTrue(
          "onPrimary debe ser blanco o negro para hex=$hex, mode=$mode",
          scheme.onPrimary == Color.White || scheme.onPrimary == Color.Black
        )
        val expectedBest = M3ThemePalettes.pickBestOnColor(scheme.primary, Color.White, Color.Black)
        assertEquals(expectedBest, scheme.onPrimary)

        val containerRatio = M3ThemePalettes.wcagContrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer)
        assertTrue(
          "onPrimaryContainer contrast failed for hex=$hex, mode=$mode: ratio=$containerRatio",
          containerRatio >= 4.5
        )
      }
    }

    // Específicamente para #2563EB en claro: primary=#2563EB, onPrimary=White (ratio ~5.17)
    val blueLight = buildFlujoM3ColorScheme("CUSTOM", "light", customThemeColorHex = "#2563EB")
    assertEquals(Color(0xFF2563EB), blueLight.primary)
    assertEquals(Color.White, blueLight.onPrimary)
    assertTrue(M3ThemePalettes.wcagContrastRatio(blueLight.onPrimary, blueLight.primary) >= 4.5)

    // Hex inválidos deben caer sin excepción a PURE_WHITE_MONO
    val invalidHexes = listOf("zzzz", "#12", "", "   ", null, "#GGGGGG", "2563EB")
    for (badHex in invalidHexes) {
      assertFalse("'$badHex' no debe pasar validación hex", FinancialEnums.isValidCustomThemeHex(badHex))
      for (mode in modes) {
        val fallbackScheme = buildFlujoM3ColorScheme(
          themeColorKey = "CUSTOM",
          themeMode = mode,
          customThemeColorHex = badHex
        )
        val monoScheme = buildFlujoM3ColorScheme("PURE_WHITE_MONO", mode)
        assertEquals("Hex inválido '$badHex' debe caer a PURE_WHITE_MONO ($mode)", monoScheme.primary, fallbackScheme.primary)
        assertEquals(monoScheme.onPrimary, fallbackScheme.onPrimary)
        assertEquals(monoScheme.primaryContainer, fallbackScheme.primaryContainer)
      }
    }
  }

  @Test
  fun test4_backupExportAndRestore_handlesCustomThemeHexAndInvalidCustomHexSafely() {
    val exportedCustomJson = BackupAndAiHelper.exportBackupJson(
      userName = "Usuario",
      accounts = emptyList(),
      accountCategories = emptyList(),
      movements = emptyList(),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      wishlist = emptyList(),
      themeColor = "CUSTOM",
      themeMode = "m3dark",
      customThemeColorHex = "#2563EB"
    )
    val obj = JSONObject(exportedCustomJson)
    assertEquals("CUSTOM", obj.getString("theme_color"))
    assertEquals("#2563EB", obj.getString("theme_color_custom_hex"))

    val parsedValid = BackupAndAiHelper.parseBackupJson(exportedCustomJson, strictValidation = true)
    assertEquals("CUSTOM", parsedValid.themeColor)
    assertEquals("#2563EB", parsedValid.customThemeColorHex)

    // Si el hex personalizado en el respaldo es inválido, se ignora sin lanzar excepción y cae al neutro
    val corruptedCustomJson = JSONObject(exportedCustomJson).apply {
      put("theme_color", "CUSTOM")
      put("theme_color_custom_hex", "zzzz")
    }.toString()
    val parsedInvalidCustom = BackupAndAiHelper.parseBackupJson(corruptedCustomJson, strictValidation = true)
    assertNull(parsedInvalidCustom.customThemeColorHex)
    assertEquals("PURE_WHITE_MONO", parsedInvalidCustom.themeColor)

    // Si tiene paleta válida + hex inválido, ignora hex inválido y respeta el tema guardado
    val royalWithBadCustomJson = JSONObject(exportedCustomJson).apply {
      put("theme_color", "ROYAL_BLUE")
      put("theme_color_custom_hex", "#12")
    }.toString()
    val parsedRoyal = BackupAndAiHelper.parseBackupJson(royalWithBadCustomJson, strictValidation = true)
    assertNull(parsedRoyal.customThemeColorHex)
    assertEquals("ROYAL_BLUE", parsedRoyal.themeColor)
  }

  @Test
  fun test5_viewModelPersistence_andSettingsCustomPickerUi_andVersion624() {
    assertTrue(BuildConfig.VERSION_CODE >= 14)
    assertTrue(BuildConfig.VERSION_NAME >= "6.2.4")

    var appliedHex: String? = null
    composeRule.setContent {
      val uiState by vm.uiState.collectAsState()
      MaterialTheme {
        SettingsScreen(
          state = uiState,
          onToggleTheme = {},
          onSelectThemeColor = { vm.setThemeColor(it) },
          onSelectCustomThemeColor = { hex ->
            appliedHex = hex
            vm.setCustomThemeColor(hex)
          },
          onSelectThemeMode = {},
          onSaveAiConfig = { _, _, _, _, _, _ -> },
          onTestGeminiConnection = { _, _, _, _ -> },
          onOpenCategoryManager = {},
          onTestImmediateNotification = {},
          onAlertUpcoming7Days = {},
          onScheduleNotification = { _, _, _ -> }
        )
      }
    }

    composeRule.waitForIdle()
    // ViewModel + UI: seleccionar cualquier paleta real persiste correctamente (no vuelve a neutro)
    vm.setThemeColor("ROYAL_BLUE")
    val prefs = context.getSharedPreferences(ReminderNotificationWorker.PREFS_NAME, Context.MODE_PRIVATE)
    val repo = AiCredentialsRepository(context)
    assertEquals("ROYAL_BLUE", prefs.getString("theme_color", null))
    assertEquals("ROYAL_BLUE", repo.getThemeColor())
    assertTrue(awaitCondition { vm.uiState.value.themeColor == "ROYAL_BLUE" })

    // UI de Ajustes: botón "Personalizado" abre selector, acepta #2563EB, muestra vista previa y aplica
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("theme_color_CUSTOM")
      .performScrollTo()
      .assertIsDisplayed()
      .performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("custom_theme_hue_slider").assertExists()
    composeRule.onNodeWithTag("custom_theme_preview_button").assertExists()
    composeRule.onNodeWithTag("custom_theme_hex_input").performTextReplacement("#2563EB")
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("custom_theme_apply_button").performClick()
    composeRule.waitForIdle()

    assertEquals("#2563EB", appliedHex)
    assertEquals("CUSTOM", prefs.getString("theme_color", null))
    assertEquals("#2563EB", prefs.getString(MainViewModel.PREF_THEME_COLOR_CUSTOM_HEX, null))
    assertEquals("CUSTOM", repo.getThemeColor())
    assertEquals("#2563EB", repo.getCustomThemeColorHex())
    assertTrue(
      awaitCondition {
        vm.uiState.value.themeColor == "CUSTOM" && vm.uiState.value.customThemeColorHex == "#2563EB"
      }
    )
  }
}
