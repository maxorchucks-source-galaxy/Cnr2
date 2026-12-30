package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.local.PreMigrationBackupException
import com.example.data.local.PreMigrationBackupManager
import com.example.data.security.DatabaseKeyManager
import com.example.data.security.EncryptedDatabasePortableManager
import com.example.domain.AiContextMode
import com.example.domain.AiTokenMode
import com.example.domain.BackupAndAiHelper
import com.example.domain.FinancialEngine
import com.example.domain.HtmlReportGenerator
import com.example.domain.InteractiveChartModels
import com.example.domain.MovementTimeFormatter
import com.example.viewmodel.MainViewModel
import com.example.widget.QuickMovementWidgetActivity
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.time.LocalTime
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 6.2.32 — Pruebas acotadas para:
 * 1. Migración 11→12 sobre BD v11 cifrada con respaldo pre-migración y aborto si falla el respaldo.
 * 2. Hora desde reloj inyectado, edición preservando hora, orden mismo día, respaldos y exportaciones.
 * 3. Exportación de BD cifrada portable (.flujodb): contraseña correcta/incorrecta y sin texto plano.
 * 4. Importación de BD cifrada: rechazos sin tocar BD actual y promoción válida conservando archivo previo.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PhaseHoraExportDb632Test {

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    MovementTimeFormatter.resetClock()
    PreMigrationBackupManager.testPreMigrationBackupFailureInjector = null
    PreMigrationBackupManager.clearMigrationError()
    FlujoControlDatabase.resetInstanceForTests()
    deleteTestDatabaseFiles(PreMigrationBackupManager.DB_NAME)
    deleteTestDatabaseFiles(FlujoControlDatabase.RECOVERY_DB_NAME)
    PreMigrationBackupManager.listPreMigrationBackups(context).forEach { it.delete() }
  }

  @After
  fun tearDown() {
    MovementTimeFormatter.resetClock()
    PreMigrationBackupManager.testPreMigrationBackupFailureInjector = null
    PreMigrationBackupManager.clearMigrationError()
    FlujoControlDatabase.resetInstanceForTests()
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

  private fun createPlainSchemaDatabase(destFile: File, schemaVersion: Int, schemaJsonName: String, seed: ((SQLiteDatabase) -> Unit)? = null) {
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

  private fun wrapPlainFileAsDebugFlujoDb(plainFile: File, password: CharArray, destContainer: File) {
    val plainBytes = plainFile.readBytes()
    val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
    val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
    val spec = PBEKeySpec(password, salt, 120_000, 256)
    val keyBytes = try {
      SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    } finally {
      spec.clearPassword()
    }
    val key = SecretKeySpec(keyBytes, "AES")
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
    val ct = cipher.doFinal(plainBytes)
    keyBytes.fill(0)
    val magic = "FLUJODB1".toByteArray(Charsets.US_ASCII)
    val out = ByteArray(magic.size + salt.size + iv.size + ct.size)
    var off = 0
    System.arraycopy(magic, 0, out, off, magic.size); off += magic.size
    System.arraycopy(salt, 0, out, off, salt.size); off += salt.size
    System.arraycopy(iv, 0, out, off, iv.size); off += iv.size
    System.arraycopy(ct, 0, out, off, ct.size)
    destContainer.parentFile?.mkdirs()
    destContainer.writeBytes(out)
  }

  @Test
  fun case1_migration11To12_encryptedPreMigrationBackup_andAbortOnBackupFailure(): Unit = runBlocking {
    val dbFile = context.getDatabasePath(PreMigrationBackupManager.DB_NAME)
    val tempV11Plain = File(context.cacheDir, "seed_v11_${System.nanoTime()}.db")
    val devicePassphrase = DatabaseKeyManager.getOrCreatePassphrase(context)

    try {
      createPlainSchemaDatabase(tempV11Plain, schemaVersion = 11, schemaJsonName = "11.json") { sqlDb ->
        sqlDb.execSQL(
          "INSERT INTO accounts (id, name, bankName, type, balance, color, status) " +
            "VALUES ('acc_v11_1', 'Débito BBVA', 'BBVA', 'DEBIT', 1234567, '#10b981', 'ACTIVE')"
        )
        sqlDb.execSQL(
          "INSERT INTO movements (id, date, type, amount, accountId, toAccountId, title, category, obligationId, goalId, receipt) " +
            "VALUES ('mov_v11_1', '2026-12-10', 'EXPENSE', 4599, 'acc_v11_1', NULL, 'Café histórico', 'Alimentación', NULL, NULL, NULL)"
        )
      }
      DatabaseKeyManager.sealPlaintextFileToJvmFormatForDebug(tempV11Plain, devicePassphrase, dbFile)
      assertFalse("BD v11 sembrada debe estar cifrada", DatabaseKeyManager.isPlaintextSqliteFile(dbFile))

      // 1a. Forzar fallo del respaldo previo a migración -> NO debe migrar y conserva v11 intacto
      PreMigrationBackupManager.testPreMigrationBackupFailureInjector = {
        throw IOException("Fallo simulado de disco lleno")
      }
      val failed = try {
        FlujoControlDatabase.getDatabase(context)
        false
      } catch (e: PreMigrationBackupException) {
        assertNotNull(PreMigrationBackupManager.lastMigrationError)
        true
      }
      assertTrue("Debe abortar migración cuando falla respaldo pre-migración", failed)

      val checkUnmigrated = File(context.cacheDir, "verify_unmigrated_${System.nanoTime()}.db")
      try {
        DatabaseKeyManager.decryptJvmSealedFileToTempForDebug(dbFile, devicePassphrase, checkUnmigrated)
        SQLiteDatabase.openDatabase(checkUnmigrated.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { ro ->
          assertEquals("La BD debe seguir en versión 11 tras abortar", 11, ro.version)
        }
      } finally {
        checkUnmigrated.delete()
      }

      // 1b. Quitar fallo -> genera backup-pre-migracion-v11.json desde BD cifrada y migra 11 -> 12
      PreMigrationBackupManager.testPreMigrationBackupFailureInjector = null
      val migratedDb = FlujoControlDatabase.getDatabase(context)
      assertEquals(12, FlujoControlDatabase.CURRENT_VERSION)

      val backups = PreMigrationBackupManager.listPreMigrationBackups(context)
      assertTrue("Debe existir respaldo pre-migración v11 generado desde BD cifrada", backups.any { it.name.contains("v11") })
      val backupJson = JSONObject(backups.first().readText(Charsets.UTF_8))
      assertEquals(1, backupJson.getJSONArray("accounts").length())
      assertEquals(1, backupJson.getJSONArray("movements").length())

      val accounts = migratedDb.dao().getAllAccountsList()
      val movements = migratedDb.dao().getAllMovementsList()
      assertEquals(1, accounts.size)
      assertEquals(1_234_567L, accounts.single().balanceCents)
      assertEquals(1, movements.size)
      assertEquals(4_599L, movements.single().amountCents)
      assertNull("Movimientos previos deben quedar con time = null, nunca 00:00", movements.single().time)
    } finally {
      devicePassphrase.fill(0)
      tempV11Plain.delete()
    }
  }

  @Test
  fun case2_injectedClock_editPreservesTime_sameDayOrdering_andBackupsExports(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    val dao = db.dao()
    val debit = AccountEntity(
      id = "acc_time_1",
      name = "Débito Principal",
      bankName = "BBVA",
      type = "DEBIT",
      balanceCents = 500_000L,
      color = "#10b981",
      status = "ACTIVE"
    )
    val card = AccountEntity(
      id = "acc_card_1",
      name = "TDC Oro",
      bankName = "BBVA",
      type = "CREDIT",
      balanceCents = 100_000L,
      color = "#3b82f6",
      status = "ACTIVE"
    )
    dao.upsertAccounts(listOf(debit, card))

    // Insertar movimiento legado sin hora
    val legacyMov = MovementEntity(
      id = "mov_legacy",
      date = "2026-12-30",
      type = "EXPENSE",
      amountCents = 5_000L,
      accountId = debit.id,
      title = "Compra sin hora",
      category = "Alimentación",
      time = null
    )
    dao.addMovementTransaction(legacyMov, allowOverdraft = true)

    val vm = MainViewModel(dao, context)
    delay(150)

    // Inyectar reloj 14:35
    MovementTimeFormatter.currentTimeProvider = { LocalTime.of(14, 35) }
    vm.addMovement(
      date = "2026-12-30",
      type = "EXPENSE",
      amount = 120.50,
      accountId = debit.id,
      title = "Comida corrida",
      category = "Alimentación"
    )
    delay(250)

    val added = dao.getAllMovementsList().first { it.title == "Comida corrida" }
    assertEquals("14:35", added.time)
    assertEquals("2:35 p. m.", MovementTimeFormatter.formatDisplayTime12h(added.time))

    // Widget rápido y pago de tarjeta también guardan hora del reloj
    MovementTimeFormatter.currentTimeProvider = { LocalTime.of(16, 10) }
    val quickRes = QuickMovementWidgetActivity.saveQuickMovementFromWidget(
      appContext = context,
      dao = dao,
      allowOverdraft = true,
      date = "2026-12-30",
      type = "EXPENSE",
      amount = 45.0,
      accountId = debit.id,
      toAccountId = null,
      title = "Café rápido",
      category = "Alimentación",
      refreshAfterSave = {}
    )
    assertTrue(quickRes is QuickMovementWidgetActivity.QuickSaveResult.Success)
    val quickMov = dao.getAllMovementsList().first { it.title == "Café rápido" }
    assertEquals("16:10", quickMov.time)

    val payRes = dao.payNonCreditDebtTransaction(
      fromAccountId = debit.id,
      toDebtAccountId = card.id,
      amountCents = 20_000L,
      paymentDateIso = "2026-12-30",
      allowOverdraft = true
    )
    assertEquals("16:10", dao.getMovementById(payRes.movementId)?.time)

    // Cambiar reloj a 18:50 y editar SIN cambiar hora -> debe conservar 14:35
    MovementTimeFormatter.currentTimeProvider = { LocalTime.of(18, 50) }
    vm.updateMovement(
      movementId = added.id,
      date = "2026-12-30",
      type = "EXPENSE",
      amount = 135.75,
      accountId = debit.id,
      title = "Comida corrida editada",
      category = "Alimentación"
    )
    delay(250)
    assertEquals("14:35", dao.getMovementById(added.id)?.time)

    // Editar movimiento legado sin hora -> sigue null
    vm.updateMovement(
      movementId = legacyMov.id,
      date = "2026-12-30",
      type = "EXPENSE",
      amount = 50.0,
      accountId = debit.id,
      title = "Compra sin hora editada",
      category = "Alimentación"
    )
    delay(250)
    assertNull(dao.getMovementById(legacyMov.id)?.time)

    // Orden en mismo día (DAO y drilldown): con hora DESC, luego null
    val sameDayAlim = dao.getAllMovementsList().filter { it.category == "Alimentación" }
    assertEquals(listOf("Café rápido", "Comida corrida editada", "Compra sin hora editada"), sameDayAlim.map { it.title })

    val drilldown = InteractiveChartModels.resolveCategoryDrilldownMovements(
      allMovements = dao.getAllMovementsList(),
      accountsById = dao.getAllAccountsList().associateBy { it.id },
      startDate = "2026-12-01",
      endDate = "2026-12-31",
      selectedAccountId = "ALL",
      selectedCategoryFlow = "EXPENSE",
      normalizedCategoryKey = FinancialEngine.normalizeCategoryKey("Alimentación"),
      categoryDisplayName = "Alimentación",
      periodLabel = "Dic 2026",
      dominantFlow = "EXPENSE"
    )
    assertEquals(listOf("Café rápido", "Comida corrida editada", "Compra sin hora editada"), drilldown.movements.map { it.title })

    // Respaldo JSON nuevo conserva hora; respaldo viejo sin campo time restaura null
    val exportedJson = BackupAndAiHelper.exportBackupJson(
      userName = "Prueba",
      accounts = dao.getAllAccountsList(),
      accountCategories = emptyList(),
      movements = dao.getAllMovementsList(),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      wishlist = emptyList()
    )
    val parsedNew = BackupAndAiHelper.parseBackupJson(exportedJson, strictValidation = true)
    assertEquals("14:35", parsedNew.movements.first { it.id == added.id }.time)
    assertNull(parsedNew.movements.first { it.id == legacyMov.id }.time)

    val oldJsonObj = JSONObject(exportedJson)
    val oldMovs = oldJsonObj.getJSONArray("movements")
    for (i in 0 until oldMovs.length()) {
      oldMovs.getJSONObject(i).remove("time")
    }
    val parsedOld = BackupAndAiHelper.parseBackupJson(oldJsonObj.toString(), strictValidation = true)
    assertTrue(parsedOld.movements.all { it.time == null })

    // CSV, HTML y contexto Copiloto incluyen 2:35 p. m. y nunca inventan 00:00
    val csv = vm.buildCsvContent(sameDayAlim)
    assertTrue(csv.contains("Fecha;Hora;Tipo"))
    assertTrue(csv.contains("2:35 p. m."))
    assertFalse(csv.contains("00:00"))

    val html = HtmlReportGenerator.generateExecutiveHtmlReport(
      userName = "Prueba",
      periodLabel = "Dic 2026",
      initialStartDate = "2026-12-01",
      initialEndDate = "2026-12-31",
      selectedAccountName = "Todas",
      accounts = dao.getAllAccountsList(),
      movements = sameDayAlim,
      metrics = vm.uiState.value.metrics,
      advice = emptyList(),
      referenceDateIso = "2026-12-30"
    )
    assertTrue(html.contains("2:35 p. m."))
    assertFalse(html.contains("12:00 a. m."))

    val copilotCtx = BackupAndAiHelper.buildCopilotContext(
      question = "¿En qué gasté?",
      priority = "NEUTRAL",
      metrics = vm.uiState.value.metrics,
      tokenMode = AiTokenMode.NORMAL,
      contextMode = AiContextMode.DETAILED,
      accounts = dao.getAllAccountsList(),
      movements = sameDayAlim,
      ctxIncludeAccountNames = true,
      ctxIncludeBalances = true,
      ctxIncludeMovements = true,
      generatedDateIso = "2026-12-30"
    )
    assertTrue(copilotCtx.contains("2:35 p. m."))
    assertFalse(copilotCtx.contains("00:00"))
  }

  @Test
  fun case3_exportEncryptedDatabase_opensOnlyWithPassword_andNoPlaintextTitles(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    val dao = db.dao()
    dao.upsertAccount(
      AccountEntity(
        id = "acc_exp_1",
        name = "Ahorro Secreto",
        bankName = "Nu",
        type = "DEBIT",
        balanceCents = 875_050L,
        color = "#10b981",
        status = "ACTIVE"
      )
    )
    dao.addMovementTransaction(
      MovementEntity(
        id = "mov_exp_1",
        date = "2026-12-28",
        type = "EXPENSE",
        amountCents = 12_500L,
        accountId = "acc_exp_1",
        title = "Compra secreta Tokio 632",
        category = "Compras",
        time = "11:20"
      ),
      allowOverdraft = false
    )

    val exportResult = EncryptedDatabasePortableManager.exportEncryptedDatabaseToTempFile(
      context = context,
      password = "ClaveSegura2026!".toCharArray()
    )
    try {
      assertTrue(exportResult.tempFile.exists())
      assertTrue(exportResult.suggestedFileName.endsWith(".flujodb"))
      assertEquals(12, exportResult.schemaVersion)
      assertEquals(1, exportResult.accountsCount)
      assertEquals(1, exportResult.movementsCount)

      // Bytes crudos NO contienen texto plano ni cabecera SQLite
      val rawString = String(exportResult.tempFile.readBytes(), Charsets.ISO_8859_1)
      assertFalse("No debe contener título en texto plano", rawString.contains("Compra secreta Tokio 632"))
      assertFalse("No debe contener cabecera SQLite en texto plano", rawString.contains("SQLite format 3"))

      // Abre con contraseña correcta
      val preview = EncryptedDatabasePortableManager.inspectEncryptedDatabaseFile(
        context = context,
        candidateFile = exportResult.tempFile,
        password = "ClaveSegura2026!".toCharArray()
      )
      assertEquals(12, preview.schemaVersion)
      assertEquals(1, preview.accountsCount)
      assertEquals(1, preview.movementsCount)

      // Rechaza contraseña incorrecta
      try {
        EncryptedDatabasePortableManager.inspectEncryptedDatabaseFile(
          context = context,
          candidateFile = exportResult.tempFile,
          password = "OtraClave9999!".toCharArray()
        )
        fail("Debe rechazar contraseña incorrecta")
      } catch (_: IllegalArgumentException) {
        // esperado
      }
    } finally {
      exportResult.tempFile.delete()
    }
  }

  @Test
  fun case4_importEncryptedDatabase_rejectsInvalidWithoutTouchingCurrent_andPromotesValidPreservingPrevious(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    val dao = db.dao()

    // Estado A (exportable)
    dao.upsertAccount(
      AccountEntity(
        id = "acc_a",
        name = "Cuenta A",
        bankName = "BBVA",
        type = "DEBIT",
        balanceCents = 250_025L,
        color = "#10b981",
        status = "ACTIVE"
      )
    )
    dao.addMovementTransaction(
      MovementEntity(
        id = "mov_a",
        date = "2026-12-27",
        type = "INCOME",
        amountCents = 25_000L,
        accountId = "acc_a",
        title = "Ingreso A",
        category = "Sueldo",
        time = "09:15"
      ),
      allowOverdraft = true
    )

    val exported = EncryptedDatabasePortableManager.exportEncryptedDatabaseToTempFile(
      context = context,
      password = "ClaveSegura2026!".toCharArray()
    )
    val corruptFile = File(context.cacheDir, "corrupt_${System.nanoTime()}.flujodb")
    val newerPlainFile = File(context.cacheDir, "newer_v13_${System.nanoTime()}.db")
    val newerEncryptedFile = File(context.cacheDir, "newer_v13_${System.nanoTime()}.flujodb")

    try {
      // Cambiar BD actual a Estado B para comprobar que los rechazos no la tocan
      dao.replaceAllDataTransaction(
        accounts = listOf(
          AccountEntity(
            id = "acc_b",
            name = "Cuenta B Actual",
            bankName = "Banamex",
            type = "DEBIT",
            balanceCents = 999_999L,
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

      // Rechazo 1: contraseña incorrecta
      try {
        EncryptedDatabasePortableManager.inspectEncryptedDatabaseFile(
          context = context,
          candidateFile = exported.tempFile,
          password = "PasswordEquivocado1!".toCharArray()
        )
        fail("Debe rechazar contraseña incorrecta")
      } catch (_: IllegalArgumentException) {
        // esperado
      }

      // Rechazo 2: archivo corrupto
      corruptFile.writeBytes(ByteArray(128) { (it * 7).toByte() })
      try {
        EncryptedDatabasePortableManager.inspectEncryptedDatabaseFile(
          context = context,
          candidateFile = corruptFile,
          password = "ClaveSegura2026!".toCharArray()
        )
        fail("Debe rechazar archivo corrupto")
      } catch (_: IllegalArgumentException) {
        // esperado
      }

      // Rechazo 3: esquema más nuevo (v13 > 12)
      createPlainSchemaDatabase(newerPlainFile, schemaVersion = 13, schemaJsonName = "12.json")
      wrapPlainFileAsDebugFlujoDb(newerPlainFile, "ClaveSegura2026!".toCharArray(), newerEncryptedFile)
      try {
        EncryptedDatabasePortableManager.inspectEncryptedDatabaseFile(
          context = context,
          candidateFile = newerEncryptedFile,
          password = "ClaveSegura2026!".toCharArray()
        )
        fail("Debe rechazar esquema v13 más nuevo")
      } catch (e: IllegalArgumentException) {
        assertTrue(e.message.orEmpty().contains("más nueva") || e.message.orEmpty().contains("v13"))
      }

      // Verificar que Estado B sigue intacto tras los 3 rechazos
      val stillB = dao.getAllAccountsList()
      assertEquals(1, stillB.size)
      assertEquals("acc_b", stillB.single().id)
      assertEquals(999_999L, stillB.single().balanceCents)

      // Importación válida (Estado A) -> promueve conservando primario anterior (_previo_)
      val preview = EncryptedDatabasePortableManager.inspectEncryptedDatabaseFile(
        context = context,
        candidateFile = exported.tempFile,
        password = "ClaveSegura2026!".toCharArray()
      )
      val importRes = EncryptedDatabasePortableManager.importEncryptedDatabaseAndPromote(
        context = context,
        candidateFile = exported.tempFile,
        password = "ClaveSegura2026!".toCharArray(),
        expectedPreview = preview
      )
      assertTrue("Importación válida debe ser Success: $importRes", importRes is EncryptedDatabasePortableManager.EncryptedDbImportResult.Success)
      val success = importRes as EncryptedDatabasePortableManager.EncryptedDbImportResult.Success
      assertEquals(1, success.accountsCount)
      assertEquals(1, success.movementsCount)
      assertNotNull(success.previousPrimaryBackupName)
      assertTrue(success.previousPrimaryBackupName!!.contains("_previo_"))

      val promotedDb = FlujoControlDatabase.getDatabase(context)
      val promotedAccs = promotedDb.dao().getAllAccountsList()
      val promotedMovs = promotedDb.dao().getAllMovementsList()
      assertEquals("acc_a", promotedAccs.single().id)
      assertEquals(250_025L, promotedAccs.single().balanceCents)
      assertEquals("09:15", promotedMovs.single().time)
    } finally {
      exported.tempFile.delete()
      corruptFile.delete()
      newerPlainFile.delete()
      newerEncryptedFile.delete()
    }
  }
}
