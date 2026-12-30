package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.local.PreMigrationBackupException
import com.example.data.local.PreMigrationBackupManager
import com.example.data.security.DatabaseKeyManager
import com.example.data.security.EncryptedDatabasePortableManager
import com.example.domain.ChartScaleFormatter
import com.example.domain.FinancialMetrics
import com.example.domain.MonthBarData
import com.example.ui.screens.ChartsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.FlujoUiState
import com.example.widget.WidgetPreferences
import com.example.widget.WidgetSkin
import com.example.widget.WidgetThemePart
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
 * Corrección 6.2.33 (versionCode 43, BD v12 sin migración):
 * 1. BD v12 con lastOpenedDbSchemaVersion = 12: getDatabase() salta comprobación pre-migración y sonda SQLCipher.
 * 2. BD v11 sin valor guardado: respalda cifrada, migra a v12 y guarda 12; si falla el respaldo aborta intacta.
 * 3. Importación .flujodb válida cuya verificación posterior falla -> SuccessWithWarning, datos y _previo_ conservados.
 * 4. Tema de widgets desde preset Claro sin personalizado previo siembra las 11 partes; con personalizado previo lo conserva.
 * 5. Con hideAmountsOnHome = true, las etiquetas del eje Y no contienen montos en formateador ni gráficas.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseCorreccion633Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    resetAllState()
  }

  @After
  fun tearDown() {
    resetAllState()
  }

  private fun resetAllState() {
    PreMigrationBackupManager.testPreMigrationBackupFailureInjector = null
    PreMigrationBackupManager.resetTestCounters()
    PreMigrationBackupManager.clearMigrationError()
    DatabaseKeyManager.resetNativeSqlCipherProbeCountForTests()
    EncryptedDatabasePortableManager.testPostPromotionVerificationFailureInjector = null
    FlujoControlDatabase.testPromotionFailureInjector = null
    FlujoControlDatabase.testPostMoveFailureInjector = null
    FlujoControlDatabase.testBackupWriteFailureInjector = null
    FlujoControlDatabase.resetInstanceForTests()
    FlujoControlDatabase.clearLastOpenedDbSchemaVersion(context)
    context.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
    deleteTestDatabaseFiles(PreMigrationBackupManager.DB_NAME)
    deleteTestDatabaseFiles(FlujoControlDatabase.RECOVERY_DB_NAME)
    PreMigrationBackupManager.listPreMigrationBackups(context).forEach { it.delete() }
  }

  private fun deleteTestDatabaseFiles(dbName: String) {
    val dbFile = context.getDatabasePath(dbName)
    val parent = dbFile.parentFile ?: return
    parent.listFiles { f -> f.name.startsWith(dbName) }?.forEach { it.delete() }
  }

  private fun locateSchemaJson(fileName: String): File {
    val candidates = listOf(
      File("schemas/com.example.data.local.FlujoControlDatabase/$fileName"),
      File("app/schemas/com.example.data.local.FlujoControlDatabase/$fileName")
    )
    return candidates.firstOrNull { it.exists() }
      ?: throw AssertionError("No se encontró esquema $fileName en ${candidates.map { it.path }}")
  }

  private fun createPlainSchemaDatabase(
    destFile: File,
    schemaVersion: Int,
    schemaJsonName: String,
    seed: ((SQLiteDatabase) -> Unit)? = null
  ) {
    destFile.parentFile?.mkdirs()
    if (destFile.exists()) destFile.delete()
    val dbJson = JSONObject(locateSchemaJson(schemaJsonName).readText(Charsets.UTF_8)).getJSONObject("database")
    val entities = dbJson.getJSONArray("entities")
    SQLiteDatabase.openOrCreateDatabase(destFile, null).use { db ->
      for (i in 0 until entities.length()) {
        val ent = entities.getJSONObject(i)
        val tableName = ent.getString("tableName")
        db.execSQL(ent.getString("createSql").replace("\${TABLE_NAME}", tableName))
        val indices = ent.optJSONArray("indices")
        if (indices != null) {
          for (j in 0 until indices.length()) {
            val idx = indices.getJSONObject(j)
            db.execSQL(idx.getString("createSql").replace("\${TABLE_NAME}", tableName))
          }
        }
      }
      seed?.invoke(db)
      db.version = schemaVersion
    }
  }

  @Test
  fun case1_v12WithSavedSchemaVersion_skipsPreMigrationCheckAndSqlCipherProbe_evenWithInjectedFailure(): Unit = runBlocking {
    // Crear BD v12 real con Room (identityHash real) y sembrar datos
    val seedDb = FlujoControlDatabase.getDatabase(context)
    seedDb.dao().upsertAccount(
      AccountEntity(
        id = "acc_v12_1",
        name = "Nómina BBVA",
        bankName = "BBVA",
        type = "DEBIT",
        balanceCents = 500_025L,
        color = "#10b981",
        status = "ACTIVE"
      )
    )
    seedDb.dao().upsertMovement(
      MovementEntity(
        id = "mov_v12_1",
        date = "2026-12-28",
        type = "INCOME",
        amountCents = 500_025L,
        accountId = "acc_v12_1",
        title = "Quincena",
        category = "Sueldo",
        time = "10:30"
      )
    )

    // Primer arranque sobre BD v12 SIN valor guardado: lee versión, no genera respaldo y guarda lastOpenedDbSchemaVersion = 12
    FlujoControlDatabase.resetInstanceForTests()
    FlujoControlDatabase.clearLastOpenedDbSchemaVersion(context)
    PreMigrationBackupManager.resetTestCounters()
    DatabaseKeyManager.resetNativeSqlCipherProbeCountForTests()
    assertEquals(-1, FlujoControlDatabase.getLastOpenedDbSchemaVersion(context))

    val firstOpen = FlujoControlDatabase.getDatabase(context)
    assertEquals(12, FlujoControlDatabase.getLastOpenedDbSchemaVersion(context))
    assertTrue(PreMigrationBackupManager.preMigrationCheckInvocationCountForTests >= 1)
    assertTrue(PreMigrationBackupManager.listPreMigrationBackups(context).isEmpty())
    assertEquals(1, firstOpen.dao().getAllAccountsList().size)

    // Segundo arranque en frío CON lastOpenedDbSchemaVersion = 12 y fallos inyectados en respaldo y apertura solo lectura
    FlujoControlDatabase.resetInstanceForTests()
    PreMigrationBackupManager.resetTestCounters()
    DatabaseKeyManager.resetNativeSqlCipherProbeCountForTests()
    PreMigrationBackupManager.testPreMigrationBackupFailureInjector = {
      throw IOException("Fallo inyectado: no debe ejecutarse en arranque ya migrado")
    }
    PreMigrationBackupManager.testReadOnlyOpenHookForTests = {
      throw AssertionError("No debe abrir BD en solo lectura cuando lastOpenedDbSchemaVersion >= CURRENT_VERSION")
    }

    val fastOpen = FlujoControlDatabase.getDatabase(context)
    assertEquals(0, PreMigrationBackupManager.preMigrationCheckInvocationCountForTests)
    assertEquals(0, DatabaseKeyManager.nativeSqlCipherProbeCountForTests)
    assertTrue(PreMigrationBackupManager.listPreMigrationBackups(context).isEmpty())
    assertEquals(500_025L, fastOpen.dao().getAllAccountsList().single().balanceCents)
    assertEquals("10:30", fastOpen.dao().getAllMovementsList().single().time)
  }

  @Test
  fun case2_v11WithoutSavedVersion_backsUpMigratesAndSaves12_andAbortsIntactOnBackupFailure(): Unit = runBlocking {
    val dbFile = context.getDatabasePath(PreMigrationBackupManager.DB_NAME)
    val tempV11Plain = File(context.cacheDir, "seed_v11_633_${System.nanoTime()}.db")
    val devicePassphrase = DatabaseKeyManager.getOrCreatePassphrase(context)

    try {
      createPlainSchemaDatabase(tempV11Plain, schemaVersion = 11, schemaJsonName = "11.json") { sqlDb ->
        sqlDb.execSQL(
          "INSERT INTO accounts (id, name, bankName, type, balance, color, status) " +
            "VALUES ('acc_v11_633', 'Débito BBVA', 'BBVA', 'DEBIT', 1234567, '#10b981', 'ACTIVE')"
        )
        sqlDb.execSQL(
          "INSERT INTO movements (id, date, type, amount, accountId, toAccountId, title, category, obligationId, goalId, receipt) " +
            "VALUES ('mov_v11_633', '2026-12-10', 'EXPENSE', 4599, 'acc_v11_633', NULL, 'Café', 'Alimentación', NULL, NULL, NULL)"
        )
      }
      DatabaseKeyManager.sealPlaintextFileToJvmFormatForDebug(tempV11Plain, devicePassphrase, dbFile)
      assertEquals(-1, FlujoControlDatabase.getLastOpenedDbSchemaVersion(context))

      // 2a. Con fallo inyectado en respaldo pre-migración -> aborta y mantiene v11 intacto y sin guardar 12
      PreMigrationBackupManager.testPreMigrationBackupFailureInjector = {
        throw IOException("Fallo simulado de respaldo previo")
      }
      val aborted = try {
        FlujoControlDatabase.getDatabase(context)
        false
      } catch (_: PreMigrationBackupException) {
        true
      }
      assertTrue("Debe abortar migración 11->12 cuando falla el respaldo previo", aborted)
      assertEquals(-1, FlujoControlDatabase.getLastOpenedDbSchemaVersion(context))

      val checkUnmigrated = File(context.cacheDir, "verify_v11_633_${System.nanoTime()}.db")
      try {
        DatabaseKeyManager.decryptJvmSealedFileToTempForDebug(dbFile, devicePassphrase, checkUnmigrated)
        SQLiteDatabase.openDatabase(checkUnmigrated.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { ro ->
          assertEquals("BD debe seguir en v11 tras fallo de respaldo", 11, ro.version)
        }
      } finally {
        checkUnmigrated.delete()
      }

      // 2b. Sin fallo -> genera respaldo cifrado v11, migra a v12 y guarda lastOpenedDbSchemaVersion = 12
      PreMigrationBackupManager.testPreMigrationBackupFailureInjector = null
      val migratedDb = FlujoControlDatabase.getDatabase(context)
      assertEquals(12, FlujoControlDatabase.getLastOpenedDbSchemaVersion(context))
      assertTrue(PreMigrationBackupManager.listPreMigrationBackups(context).any { it.name.contains("v11") })
      assertEquals(1_234_567L, migratedDb.dao().getAllAccountsList().single().balanceCents)
      val mov = migratedDb.dao().getAllMovementsList().single()
      assertEquals(4_599L, mov.amountCents)
      assertNull("Movimientos previos deben conservar time = null", mov.time)

      // 2c. Fallo de promoción limpia lastOpenedDbSchemaVersion para nunca saltar migraciones futuras
      val promoFail = FlujoControlDatabase.promoteRecoveryDatabaseToPrimary(
        context = context,
        backupJsonToSave = "{\"accounts\":[],\"movements\":[]}"
      )
      assertTrue(promoFail is FlujoControlDatabase.PromotionResult.Failed)
      assertEquals(-1, FlujoControlDatabase.getLastOpenedDbSchemaVersion(context))
    } finally {
      devicePassphrase.fill(0)
      tempV11Plain.delete()
    }
  }

  @Test
  fun case3_validFlujoDbImport_whenPostPromotionVerificationFails_returnsSuccessWithWarningAndKeepsDataAndPrevFile(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    val dao = db.dao()

    // Estado A exportado
    dao.upsertAccount(
      AccountEntity(
        id = "acc_warn_a",
        name = "Cuenta A Importada",
        bankName = "BBVA",
        type = "DEBIT",
        balanceCents = 345_678L,
        color = "#10b981",
        status = "ACTIVE"
      )
    )
    dao.addMovementTransaction(
      MovementEntity(
        id = "mov_warn_a",
        date = "2026-12-27",
        type = "INCOME",
        amountCents = 45_678L,
        accountId = "acc_warn_a",
        title = "Ingreso A",
        category = "Sueldo",
        time = "11:20"
      ),
      allowOverdraft = true
    )

    val exported = EncryptedDatabasePortableManager.exportEncryptedDatabaseToTempFile(
      context = context,
      password = "ClaveSegura2026!".toCharArray()
    )

    try {
      // Estado B actual antes de importar
      dao.replaceAllDataTransaction(
        accounts = listOf(
          AccountEntity(
            id = "acc_warn_b",
            name = "Cuenta B Previa",
            bankName = "Banamex",
            type = "DEBIT",
            balanceCents = 111_111L,
            color = "#3b82f6",
            status = "ACTIVE"
          )
        ),
        categories = emptyList(),
        movements = emptyList(),
        obligations = emptyList(),
        budgets = emptyList(),
        goals = emptyList(),
        wishlist = emptyList()
      )

      val preview = EncryptedDatabasePortableManager.inspectEncryptedDatabaseFile(
        context = context,
        candidateFile = exported.tempFile,
        password = "ClaveSegura2026!".toCharArray()
      )

      // Forzar fallo únicamente en la verificación posterior a la promoción
      EncryptedDatabasePortableManager.testPostPromotionVerificationFailureInjector = {
        throw IllegalStateException("Conteo divergente simulado")
      }

      val importRes = EncryptedDatabasePortableManager.importEncryptedDatabaseAndPromote(
        context = context,
        candidateFile = exported.tempFile,
        password = "ClaveSegura2026!".toCharArray(),
        expectedPreview = preview
      )

      assertTrue("Debe devolver SuccessWithWarning, no Failed: $importRes", importRes is EncryptedDatabasePortableManager.EncryptedDbImportResult.SuccessWithWarning)
      val warning = importRes as EncryptedDatabasePortableManager.EncryptedDbImportResult.SuccessWithWarning
      assertTrue(warning.warningMessage.contains("sí se importó", ignoreCase = true))
      assertFalse(warning.warningMessage.contains("no se modificó ningún dato", ignoreCase = true))
      assertEquals(1, warning.accountsCount)
      assertEquals(1, warning.movementsCount)
      assertNotNull(warning.previousPrimaryBackupName)
      assertTrue(warning.previousPrimaryBackupName!!.contains("_previo_"))

      val dbParent = context.getDatabasePath(PreMigrationBackupManager.DB_NAME).parentFile!!
      val prevFile = File(dbParent, warning.previousPrimaryBackupName!!)
      assertTrue("Debe conservarse el archivo _previo_ en disco", prevFile.exists())

      val liveDb = FlujoControlDatabase.getDatabase(context)
      assertEquals(12, FlujoControlDatabase.getLastOpenedDbSchemaVersion(context))
      assertEquals("acc_warn_a", liveDb.dao().getAllAccountsList().single().id)
      assertEquals(345_678L, liveDb.dao().getAllAccountsList().single().balanceCents)
      assertEquals("11:20", liveDb.dao().getAllMovementsList().single().time)
    } finally {
      exported.tempFile.delete()
    }
  }

  @Test
  fun case4_widgetThemeFromPreset_seedsAll11PartsFromLightWhenNoPriorCustom_andPreservesExistingCustom() {
    assertFalse(WidgetPreferences.hasSavedCustomTheme(context))

    // Editar una sola parte desde preset Claro sin personalizado previo -> siembra las demás 10 desde Claro
    WidgetPreferences.setSkin(context, WidgetSkin.LIGHT)
    assertTrue(WidgetPreferences.setCustomPartColor(context, WidgetThemePart.ACCENT_TEXT, "#E11D48"))

    assertEquals(WidgetSkin.CUSTOM, WidgetPreferences.getSkin(context))
    assertTrue(WidgetPreferences.hasSavedCustomTheme(context))
    val seededFromLight = WidgetPreferences.getCustomThemeColors(context)
    val expectedLight = WidgetPreferences.presetToCustomColors(WidgetSkin.LIGHT).withPart(WidgetThemePart.ACCENT_TEXT, "#E11D48")
    assertEquals(expectedLight, seededFromLight)
    assertEquals("#FFFFFF", seededFromLight.backgroundHex)
    assertEquals("#F1F5F9", seededFromLight.cardSurfaceHex)
    assertEquals("#0F172A", seededFromLight.primaryTextHex)
    assertEquals("#0284C7", seededFromLight.chartBarHex)

    // Volver a preset DARK y editar otra parte -> conserva personalizado previo, NO resiembra desde DARK
    WidgetPreferences.setSkin(context, WidgetSkin.DARK)
    assertTrue(WidgetPreferences.setCustomPartColor(context, WidgetThemePart.BUTTON_BACKGROUND, "#7C3AED"))
    val preserved = WidgetPreferences.getCustomThemeColors(context)
    assertEquals("#FFFFFF", preserved.backgroundHex)
    assertEquals("#E11D48", preserved.accentTextHex)
    assertEquals("#7C3AED", preserved.buttonBackgroundHex)
    assertEquals("#0F172A", preserved.primaryTextHex)

    // Restablecer borra marca y claves -> nueva edición desde ACCENT vuelve a sembrar desde ACCENT
    WidgetPreferences.resetCustomThemeColors(context)
    assertFalse(WidgetPreferences.hasSavedCustomTheme(context))
    WidgetPreferences.setSkin(context, WidgetSkin.ACCENT)
    assertTrue(WidgetPreferences.setCustomPartColor(context, WidgetThemePart.BORDER, "#F97316"))
    val seededFromAccent = WidgetPreferences.getCustomThemeColors(context)
    val expectedAccent = WidgetPreferences.presetToCustomColors(WidgetSkin.ACCENT).withPart(WidgetThemePart.BORDER, "#F97316")
    assertEquals(expectedAccent, seededFromAccent)
  }

  @Test
  fun case5a_hiddenAmounts_masksYAxisLabelsInFormatterAndDashboardScreen() {
    val scale = ChartScaleFormatter.computeNiceYAxisScale(18_500.0)
    val visibleLabels = scale.formattedLabelsDescending(hideAmounts = false)
    val hiddenLabels = scale.formattedLabelsDescending(hideAmounts = true)
    assertTrue(visibleLabels.any { it.contains("$") && it.contains(Regex("\\d")) })
    assertEquals(scale.ticksDescending.size, hiddenLabels.size)
    hiddenLabels.forEach { label ->
      assertEquals(ChartScaleFormatter.MASKED_Y_AXIS_LABEL, label)
      assertFalse("No debe contener dígitos: $label", label.contains(Regex("\\d")))
      assertFalse("No debe contener $: $label", label.contains("$"))
    }

    val months = listOf(
      MonthBarData("2026-07", "Jul", 12_500.0, 4_300.0, incCents = 1_250_000L, expCents = 430_000L, movementCount = 2),
      MonthBarData("2026-08", "Ago", 9_000.0, 6_100.0, incCents = 900_000L, expCents = 610_000L, movementCount = 3)
    )
    val state = FlujoUiState(
      isDbLoading = false,
      hideAmountsOnHome = true,
      metrics = FinancialMetrics(months6 = months)
    )
    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        DashboardScreen(
          state = state,
          onNavigate = {},
          onOpenNewAccount = {},
          onOpenNewMovement = {},
          onLoadDemo = {},
          onConfirmObligation = {},
          onPayDebtAccount = {}
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("dashboard_bar_y_axis"))
    composeRule.onNodeWithTag("dashboard_bar_y_axis").assertIsDisplayed()

    var idx = 0
    while (composeRule.onAllNodes(hasTestTag("dashboard_bar_y_label_$idx")).fetchSemanticsNodes().isNotEmpty()) {
      val node = composeRule.onNodeWithTag("dashboard_bar_y_label_$idx")
      node.assertTextEquals(ChartScaleFormatter.MASKED_Y_AXIS_LABEL)
      val texts = node.fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }
      assertFalse("Etiqueta visible filtró dígito: $texts", texts.contains(Regex("\\d")))
      assertFalse("Etiqueta visible filtró $: $texts", texts.contains("$"))
      idx++
    }
    assertTrue("Deben renderizarse etiquetas del eje Y en DashboardScreen", idx >= 3)
  }

  @Test
  fun case5b_hiddenAmounts_masksYAxisLabelsInChartsScreen() {
    val today = LocalDate.now()
    val d1 = today.format(DateTimeFormatter.ISO_LOCAL_DATE)
    val acc = AccountEntity(id = "acc_y_mask", name = "BBVA Débito", type = "DEBIT", balanceCents = 2_000_000L)
    val movs = listOf(
      MovementEntity(
        id = "m_y_1",
        date = d1,
        type = "INCOME",
        amountCents = 1_500_000L,
        accountId = acc.id,
        title = "Sueldo",
        category = "Sueldo"
      ),
      MovementEntity(
        id = "m_y_2",
        date = d1,
        type = "EXPENSE",
        amountCents = 420_000L,
        accountId = acc.id,
        title = "Renta",
        category = "Vivienda"
      )
    )
    val state = FlujoUiState(
      isDbLoading = false,
      accounts = listOf(acc),
      movements = movs,
      hideAmountsOnHome = true
    )
    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        ChartsScreen(
          state = state,
          onExportHtmlReport = { _, _, _, _ -> },
          onExportCsvReport = {},
          onEditMovement = {}
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("charts_bar_y_axis"))
    composeRule.onNodeWithTag("charts_bar_y_axis").assertIsDisplayed()

    var idx = 0
    while (composeRule.onAllNodes(hasTestTag("charts_bar_y_label_$idx")).fetchSemanticsNodes().isNotEmpty()) {
      val node = composeRule.onNodeWithTag("charts_bar_y_label_$idx")
      node.assertTextEquals(ChartScaleFormatter.MASKED_Y_AXIS_LABEL)
      val texts = node.fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }
      assertFalse("Etiqueta visible filtró dígito: $texts", texts.contains(Regex("\\d")))
      assertFalse("Etiqueta visible filtró $: $texts", texts.contains("$"))
      idx++
    }
    assertTrue("Deben renderizarse etiquetas del eje Y en ChartsScreen", idx >= 3)
  }
}
