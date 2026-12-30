package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.local.PreMigrationBackupException
import com.example.data.local.PreMigrationBackupManager
import com.example.data.security.DatabaseKeyManager
import com.example.data.security.EncryptedDatabasePortableManager
import com.example.domain.ChartScaleFormatter
import com.example.domain.HomePrivacyAndSummaryFormatter
import com.example.ui.components.ConfirmDbChangeDialog
import com.example.ui.components.DbChangeConfirmFactory
import com.example.ui.components.DbChangeConfirmSpec
import com.example.ui.theme.MyApplicationTheme
import com.example.widget.WidgetCustomThemeColors
import com.example.widget.WidgetPreferences
import com.example.widget.WidgetSkin
import com.example.widget.WidgetThemePart
import java.io.File
import java.io.IOException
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
 * 6.2.33 — Pruebas acotadas:
 * 1. Vía rápida en frío con BD v12 y lastOpenedDbSchemaVersion=12 sin respaldo ni sonda SQLCipher.
 * 2. BD v11 sin valor guardado genera respaldo previo, migra a v12 y guarda 12; fallo aborta dejando v11 intacto.
 * 3. Importación válida con fallo forzado en verificación post-promoción -> SuccessWithWarning, datos presentes y _previo_ conservado.
 * 4. Editar parte del tema de widgets desde preset Claro sin personalizado previo siembra desde Claro; con personalizado previo lo conserva.
 * 5. Con saldos ocultos, las etiquetas del eje Y no contienen montos.
 * 6. ConfirmDbChangeDialog: eliminar movimiento (resumen, cancelar intacto, confirmar una sola vez) y editar movimiento/tarjeta (antes -> después, cancelar sin escribir).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PhaseCorreccion633Test {

  @get:Rule
  val composeTestRule = createComposeRule()

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    PreMigrationBackupManager.testPreMigrationBackupFailureInjector = null
    PreMigrationBackupManager.clearMigrationError()
    EncryptedDatabasePortableManager.testPostPromotionVerifyFailureInjector = null
    DatabaseKeyManager.nativeProbeCallCount = 0
    FlujoControlDatabase.resetInstanceForTests()
    FlujoControlDatabase.clearLastOpenedSchemaVersion(context)
    context.getSharedPreferences(FlujoControlDatabase.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    deleteTestDatabaseFiles(PreMigrationBackupManager.DB_NAME)
    deleteTestDatabaseFiles(FlujoControlDatabase.RECOVERY_DB_NAME)
    PreMigrationBackupManager.listPreMigrationBackups(context).forEach { it.delete() }
  }

  @After
  fun tearDown() {
    PreMigrationBackupManager.testPreMigrationBackupFailureInjector = null
    PreMigrationBackupManager.clearMigrationError()
    EncryptedDatabasePortableManager.testPostPromotionVerifyFailureInjector = null
    FlujoControlDatabase.resetInstanceForTests()
    FlujoControlDatabase.clearLastOpenedSchemaVersion(context)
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
  fun t01_coldStartV12WithSavedSchemaVersion_skipsPreMigrationBackupAndProbe(): Unit = runBlocking {
    // 1. Crear BD v12 real cifrada y guardar lastOpenedDbSchemaVersion = 12
    val initialDb = FlujoControlDatabase.getDatabase(context)
    initialDb.dao().upsertAccounts(
      listOf(
        AccountEntity(
          id = "acc_fast",
          name = "Cuenta Rápida",
          bankName = "BBVA",
          type = "DEBIT",
          balanceCents = 250_000L,
          color = "#10b981",
          status = "ACTIVE"
        )
      )
    )
    assertEquals(12, FlujoControlDatabase.getLastOpenedSchemaVersion(context))
    FlujoControlDatabase.resetInstanceForTests()
    PreMigrationBackupManager.listPreMigrationBackups(context).forEach { it.delete() }

    // 2. Inyectar fallo en el respaldo pre-migración y reiniciar contador de sondas
    DatabaseKeyManager.nativeProbeCallCount = 0
    PreMigrationBackupManager.testPreMigrationBackupFailureInjector = {
      throw IOException("No debe ejecutarse respaldo pre-migración en vía rápida")
    }

    // 3. Arrancar en frío -> debe abrir directo sin respaldo y sin sonda SQLCipher
    val reopenedDb = FlujoControlDatabase.getDatabase(context)
    assertEquals(0, DatabaseKeyManager.nativeProbeCallCount)
    assertTrue(PreMigrationBackupManager.listPreMigrationBackups(context).isEmpty())
    assertEquals(1, reopenedDb.dao().getAllAccountsList().size)
    assertEquals(250_000L, reopenedDb.dao().getAllAccountsList().single().balanceCents)
    Unit
  }

  @Test
  fun t02_v11WithoutSavedVersion_createsBackup_migratesAndSaves12_andAbortOnFailure(): Unit = runBlocking {
    val dbFile = context.getDatabasePath(PreMigrationBackupManager.DB_NAME)
    val tempV11Plain = File(context.cacheDir, "seed_v11_633_${System.nanoTime()}.db")
    val devicePassphrase = DatabaseKeyManager.getOrCreatePassphrase(context)

    try {
      createPlainSchemaDatabase(tempV11Plain, schemaVersion = 11, schemaJsonName = "11.json") { sqlDb ->
        sqlDb.execSQL(
          "INSERT INTO accounts (id, name, bankName, type, balance, color, status) " +
            "VALUES ('acc_v11_633', 'Débito V11', 'BBVA', 'DEBIT', 876543, '#10b981', 'ACTIVE')"
        )
        sqlDb.execSQL(
          "INSERT INTO movements (id, date, type, amount, accountId, toAccountId, title, category, obligationId, goalId, receipt) " +
            "VALUES ('mov_v11_633', '2026-12-15', 'EXPENSE', 1234, 'acc_v11_633', NULL, 'Compra V11', 'Varios', NULL, NULL, NULL)"
        )
      }
      DatabaseKeyManager.sealPlaintextFileToJvmFormatForDebug(tempV11Plain, devicePassphrase, dbFile)
      assertEquals(0, FlujoControlDatabase.getLastOpenedSchemaVersion(context))

      // 2a. Con fallo inyectado -> aborta y BD sigue intacta en v11 y sin guardar 12
      PreMigrationBackupManager.testPreMigrationBackupFailureInjector = {
        throw IOException("Disco lleno simulado")
      }
      val aborted = try {
        FlujoControlDatabase.getDatabase(context)
        false
      } catch (_: PreMigrationBackupException) {
        true
      }
      assertTrue("Debe abortar migración si falla respaldo previo", aborted)
      assertEquals(0, FlujoControlDatabase.getLastOpenedSchemaVersion(context))

      val checkFile = File(context.cacheDir, "check_v11_633_${System.nanoTime()}.db")
      try {
        DatabaseKeyManager.decryptJvmSealedFileToTempForDebug(dbFile, devicePassphrase, checkFile)
        SQLiteDatabase.openDatabase(checkFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { ro ->
          assertEquals(11, ro.version)
        }
      } finally {
        checkFile.delete()
      }

      // 2b. Sin fallo -> genera respaldo previo, migra a v12 y guarda 12
      PreMigrationBackupManager.testPreMigrationBackupFailureInjector = null
      val migratedDb = FlujoControlDatabase.getDatabase(context)
      assertEquals(12, FlujoControlDatabase.getLastOpenedSchemaVersion(context))
      assertTrue(PreMigrationBackupManager.listPreMigrationBackups(context).any { it.name.contains("v11") })
      assertEquals(876543L, migratedDb.dao().getAllAccountsList().single().balanceCents)
      assertNull(migratedDb.dao().getAllMovementsList().single().time)
    } finally {
      devicePassphrase.fill(0)
      tempV11Plain.delete()
    }
    Unit
  }

  @Test
  fun t03_importWithPostPromotionVerifyFailure_returnsSuccessWithWarning_keepsDataAndPrevioBackup(): Unit = runBlocking {
    val dbA = FlujoControlDatabase.getDatabase(context)
    dbA.dao().upsertAccounts(
      listOf(
        AccountEntity(
          id = "acc_a",
          name = "Cuenta A Importada",
          bankName = "Nu",
          type = "DEBIT",
          balanceCents = 420_050L,
          color = "#8b5cf6",
          status = "ACTIVE"
        )
      )
    )
    val pwd = "ClaveSegura2026!".toCharArray()
    val exported = EncryptedDatabasePortableManager.exportEncryptedDatabaseToTempFile(context, pwd.clone())
    val preview = EncryptedDatabasePortableManager.inspectEncryptedDatabaseFile(context, exported.tempFile, pwd.clone())

    // Reemplazar estado actual con Cuenta B
    dbA.dao().replaceAllDataTransaction(
      accounts = listOf(
        AccountEntity(
          id = "acc_b",
          name = "Cuenta B Previa",
          bankName = "BBVA",
          type = "DEBIT",
          balanceCents = 100_000L,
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

    EncryptedDatabasePortableManager.testPostPromotionVerifyFailureInjector = {
      throw IllegalStateException("Discrepancia simulada post-promoción")
    }

    val result = EncryptedDatabasePortableManager.importEncryptedDatabaseAndPromote(
      context = context,
      candidateFile = exported.tempFile,
      password = pwd,
      expectedPreview = preview
    )

    assertTrue(
      "Debe devolver SuccessWithWarning y nunca Failed cuando ya se promovió (fue $result)",
      result is EncryptedDatabasePortableManager.EncryptedDbImportResult.SuccessWithWarning
    )
    val warnRes = result as EncryptedDatabasePortableManager.EncryptedDbImportResult.SuccessWithWarning
    assertEquals(1, warnRes.accountsCount)
    assertNotNull("Debe conservar nombre de archivo _previo_", warnRes.previousPrimaryBackupName)
    assertTrue(warnRes.previousPrimaryBackupName!!.contains("_previo_"))

    // Verificar que los datos importados SÍ están presentes en la BD primaria
    val activeDb = FlujoControlDatabase.getDatabase(context)
    val accounts = activeDb.dao().getAllAccountsList()
    assertEquals(1, accounts.size)
    assertEquals("acc_a", accounts.single().id)
    assertEquals(420_050L, accounts.single().balanceCents)
    assertEquals(12, FlujoControlDatabase.getLastOpenedSchemaVersion(context))

    // Verificar que el archivo _previo_ existe en disco
    val dbDir = context.getDatabasePath(PreMigrationBackupManager.DB_NAME).parentFile!!
    assertTrue(
      "El archivo _previo_ debe existir en disco",
      dbDir.listFiles { f -> f.name == warnRes.previousPrimaryBackupName }?.isNotEmpty() == true
    )
    exported.tempFile.delete()
    Unit
  }

  @Test
  fun t04_widgetThemeSeedFromLightPresetWhenNeverCustomized_andPreservesExistingCustom() {
    // 4a. Sin personalizado previo, estando en preset LIGHT -> editar una parte siembra las otras 10 desde LIGHT
    WidgetPreferences.setSkin(context, WidgetSkin.LIGHT)
    assertFalse(WidgetPreferences.hasCustomThemeSaved(context))

    val lightPreset = WidgetPreferences.presetToCustomColors(WidgetSkin.LIGHT)
    assertTrue(WidgetPreferences.setCustomPartColor(context, WidgetThemePart.CHART_BAR, "#FF5500"))
    assertEquals(WidgetSkin.CUSTOM, WidgetPreferences.getSkin(context))
    assertTrue(WidgetPreferences.hasCustomThemeSaved(context))

    val afterSeed = WidgetPreferences.getCustomThemeColors(context)
    assertEquals("#FF5500", afterSeed.chartBarHex)
    assertEquals(lightPreset.backgroundHex, afterSeed.backgroundHex)
    assertEquals(lightPreset.cardSurfaceHex, afterSeed.cardSurfaceHex)
    assertEquals(lightPreset.primaryTextHex, afterSeed.primaryTextHex)
    assertEquals(lightPreset.borderHex, afterSeed.borderHex)

    // 4b. Con personalizado previo guardado -> volver a LIGHT y editar una parte NO resiembra desde LIGHT
    val customPalette = WidgetCustomThemeColors(
      backgroundHex = "#101010",
      cardSurfaceHex = "#202020",
      primaryTextHex = "#EEEEEE",
      secondaryTextHex = "#BBBBBB",
      positiveTextHex = "#00CC88",
      negativeTextHex = "#FF4466",
      accentTextHex = "#44AAFF",
      buttonBackgroundHex = "#5533CC",
      buttonContentHex = "#FFFFEE",
      borderHex = "#444444",
      chartBarHex = "#22DDDD"
    )
    assertTrue(WidgetPreferences.saveCustomThemeColors(context, customPalette, activateCustom = true))
    WidgetPreferences.setSkin(context, WidgetSkin.LIGHT)
    assertTrue(WidgetPreferences.setCustomPartColor(context, WidgetThemePart.BORDER, "#9900FF"))

    val afterPreserve = WidgetPreferences.getCustomThemeColors(context)
    assertEquals("#9900FF", afterPreserve.borderHex)
    assertEquals("#101010", afterPreserve.backgroundHex)
    assertEquals("#202020", afterPreserve.cardSurfaceHex)
    assertEquals("#EEEEEE", afterPreserve.primaryTextHex)
  }

  @Test
  fun t05_yAxisLabelsMaskAmountsWhenHideAmountsEnabled() {
    val scale = ChartScaleFormatter.computeNiceYAxisScale(15_000.0)
    val visibleLabels = scale.formattedLabelsDescending(hideAmounts = false)
    val hiddenLabels = scale.formattedLabelsDescending(hideAmounts = true)

    assertTrue(visibleLabels.any { it.contains("15") || it.contains("$") })
    assertEquals(visibleLabels.size, hiddenLabels.size)
    hiddenLabels.forEach { label ->
      assertEquals("••••••", label)
      assertFalse("No debe contener dígitos con saldos ocultos: $label", label.any { it.isDigit() })
      assertFalse("No debe contener símbolo $ con saldos ocultos: $label", label.contains("$"))
    }
  }

  @Test
  fun t06_confirmDbChangeDialog_deleteCancelAndConfirmOnce_andEditDiffs() {
    val debit = AccountEntity(
      id = "acc_1",
      name = "Débito Principal",
      bankName = "BBVA",
      type = "DEBIT",
      balanceCents = 100_000L,
      color = "#10b981",
      status = "ACTIVE"
    )
    val card = AccountEntity(
      id = "acc_tdc",
      name = "TDC Oro",
      bankName = "Nu",
      type = "CREDIT",
      balanceCents = 250_000L,
      creditLimitCents = 1_500_000L,
      cutoffDay = 12,
      paymentDueDay = 28,
      color = "#8b5cf6",
      status = "ACTIVE"
    )
    val mov = MovementEntity(
      id = "mov_1",
      date = "2026-12-20",
      time = "14:25",
      type = "EXPENSE",
      amountCents = 345_67L,
      accountId = debit.id,
      title = "Despensa semanal",
      category = "Supermercado"
    )

    // 6a. Verificar resumen de borrado, cancelación sin efectos y confirmación una sola vez
    var deleteCalls = 0
    var activeSpec by mutableStateOf<DbChangeConfirmSpec?>(null)
    composeTestRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        activeSpec?.let { spec ->
          ConfirmDbChangeDialog(spec = spec, onDismiss = { activeSpec = null })
        }
      }
    }

    composeTestRule.runOnIdle {
      activeSpec = DbChangeConfirmFactory.deleteMovement(
        movement = mov,
        accounts = listOf(debit, card),
        hideAmounts = false,
        onConfirm = { deleteCalls += 1 }
      )
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("confirm_db_change_title").assertIsDisplayed()
    composeTestRule.onNodeWithText("Despensa semanal", substring = true).assertIsDisplayed()
    composeTestRule.onNodeWithText("$345.67", substring = true).assertIsDisplayed()
    composeTestRule.onNodeWithText("14:25", substring = true).assertIsDisplayed()
    composeTestRule.onNodeWithText("Débito Principal", substring = true).assertIsDisplayed()

    // Cancelar -> no elimina
    composeTestRule.onNodeWithTag("confirm_db_change_cancel_btn").performClick()
    composeTestRule.waitForIdle()
    assertEquals(0, deleteCalls)
    assertTrue(composeTestRule.onAllNodesWithTag("confirm_db_change_title").fetchSemanticsNodes().isEmpty())

    // Confirmar -> ejecuta exactamente una vez
    composeTestRule.runOnIdle {
      activeSpec = DbChangeConfirmFactory.deleteMovement(
        movement = mov,
        accounts = listOf(debit, card),
        hideAmounts = false,
        onConfirm = { deleteCalls += 1 }
      )
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("confirm_db_change_confirm_btn").performClick()
    composeTestRule.waitForIdle()
    assertEquals(1, deleteCalls)

    // 6b. Editar movimiento sin cambios -> null (sin diálogo ni escritura)
    val noChangeSpec = DbChangeConfirmFactory.editMovement(
      before = mov,
      newDate = mov.date,
      newTime = mov.time,
      newType = mov.type,
      newAmountMxn = mov.amountCents / 100.0,
      newAccountId = mov.accountId,
      newToAccountId = mov.toAccountId,
      newTitle = mov.title,
      newCategory = mov.category,
      accounts = listOf(debit, card),
      hideAmounts = false,
      onConfirm = {}
    )
    assertNull("Sin cambios no debe mostrar diálogo", noChangeSpec)

    // 6c. Editar movimiento con cambios -> muestra solo campos cambiados antes -> después
    var movEditSaved = 0
    val editMovSpec = DbChangeConfirmFactory.editMovement(
      before = mov,
      newDate = mov.date,
      newTime = "16:10",
      newType = mov.type,
      newAmountMxn = 400.00,
      newAccountId = mov.accountId,
      newToAccountId = mov.toAccountId,
      newTitle = mov.title,
      newCategory = mov.category,
      accounts = listOf(debit, card),
      hideAmounts = false,
      onConfirm = { movEditSaved += 1 }
    )!!
    assertEquals(2, editMovSpec.diffLines.size)
    assertTrue(editMovSpec.diffLines.any { it.label == "Monto" && it.before.contains("345.67") && it.after.contains("400.00") })
    assertTrue(editMovSpec.diffLines.any { it.label == "Hora" && it.before == "14:25" && it.after == "16:10" })

    composeTestRule.runOnIdle { activeSpec = editMovSpec }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("confirm_db_change_cancel_btn").performClick()
    composeTestRule.waitForIdle()
    assertEquals(0, movEditSaved)

    // 6d. Editar tarjeta -> diff antes -> después + respeto a hideAmounts
    val editCardSpec = DbChangeConfirmFactory.editAccount(
      before = card,
      after = card.copy(creditLimitCents = 2_000_000L, cutoffDay = 15),
      hideAmounts = true,
      onConfirm = {}
    )!!
    assertEquals(2, editCardSpec.diffLines.size)
    val limitDiff = editCardSpec.diffLines.first { it.label == "Límite de crédito" }
    assertEquals(HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT, limitDiff.before)
    assertEquals(HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT, limitDiff.after)
    val cutoffDiff = editCardSpec.diffLines.first { it.label == "Día de corte" }
    assertEquals("12", cutoffDiff.before)
    assertEquals("15", cutoffDiff.after)
  }
}
