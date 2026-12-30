package com.example.data.local

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.example.BuildConfig
import com.example.data.security.AppLogger
import com.example.data.security.DatabaseKeyManager
import com.example.data.security.SecurityAuditLogger
import com.example.domain.MovementTimeFormatter
import java.io.File
import net.sqlcipher.database.SQLiteDatabase as SqlCipherDatabase
import org.json.JSONArray
import org.json.JSONObject

/**
 * Excepción explícita cuando falla el respaldo previo a una migración o reemplazo.
 * Impide que Room migre o altere la base de datos sin red de seguridad verificada.
 */
class PreMigrationBackupException(
  message: String,
  cause: Throwable? = null
) : IllegalStateException(message, cause)

/**
 * Fase 0 + 6.2.32 — Red de Seguridad:
 * Exporta un respaldo JSON completo y verificado al almacenamiento interno privado (`context.filesDir`)
 * antes de aplicar cualquier migración de Room (tanto en SQLite plano como en BD cifrada con SQLCipher
 * o `SQLCIPH1` en entorno debug/JVM) y conserva los 2 últimos respaldos.
 *
 * Nunca registra ni expone la passphrase de `DatabaseKeyManager`.
 * Si el respaldo previo a una migración pendiente falla, NO se migra y los archivos quedan intactos.
 */
object PreMigrationBackupManager {

  const val DB_NAME = "flujocontrol_pro_db"
  const val BACKUP_PREFIX = "backup-pre-migracion-v"
  private const val MAX_BACKUPS_TO_KEEP = 2

  @Volatile
  var lastMigrationError: String? = null
    private set

  @Volatile
  internal var testPreMigrationBackupFailureInjector: (() -> Unit)? = null

  @Volatile
  internal var preMigrationCheckInvocationCountForTests: Int = 0
    private set

  @Volatile
  internal var testReadOnlyOpenHookForTests: (() -> Unit)? = null

  internal fun resetTestCounters() {
    preMigrationCheckInvocationCountForTests = 0
    testReadOnlyOpenHookForTests = null
  }

  fun recordMigrationError(message: String) {
    lastMigrationError = message
  }

  fun clearMigrationError() {
    lastMigrationError = null
  }

  private interface ReadOnlyDbSession : AutoCloseable {
    val version: Int
    fun rawQuery(sql: String): Cursor
  }

  private fun copyDbWithWalToTemp(dbFile: File, cacheDir: File, prefix: String): File {
    val tempBase = File(cacheDir, "${prefix}_${System.nanoTime()}.db")
    dbFile.copyTo(tempBase, overwrite = true)
    val wal = File("${dbFile.absolutePath}-wal")
    if (wal.exists()) wal.copyTo(File("${tempBase.absolutePath}-wal"), overwrite = true)
    val shm = File("${dbFile.absolutePath}-shm")
    if (shm.exists()) shm.copyTo(File("${tempBase.absolutePath}-shm"), overwrite = true)
    return tempBase
  }

  private fun deleteTempDbAndSidecars(tempFile: File) {
    runCatching { tempFile.delete() }
    runCatching { File("${tempFile.absolutePath}-wal").delete() }
    runCatching { File("${tempFile.absolutePath}-shm").delete() }
  }

  private fun <T> withReadOnlyDatabase(
    context: Context,
    dbName: String,
    block: (ReadOnlyDbSession) -> T
  ): T {
    testReadOnlyOpenHookForTests?.invoke()
    val appContext = context.applicationContext
    val dbFile = appContext.getDatabasePath(dbName)
    if (!dbFile.exists() || dbFile.length() == 0L) {
      throw PreMigrationBackupException("No se encontró el archivo de base de datos ($dbName).")
    }

    // Caso A: SQLite en texto claro (legado previo a SQLCipher)
    if (DatabaseKeyManager.isPlaintextSqliteFile(dbFile)) {
      var plainDb: SQLiteDatabase? = null
      var walTempCopy: File? = null
      return try {
        val openedDb = try {
          SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        } catch (roError: Exception) {
          val walExists = File("${dbFile.absolutePath}-wal").exists()
          if (!walExists) throw roError
          val tempCopy = copyDbWithWalToTemp(dbFile, appContext.cacheDir, "premig_plain_wal")
          walTempCopy = tempCopy
          SQLiteDatabase.openDatabase(tempCopy.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        }
        plainDb = openedDb
        val session = object : ReadOnlyDbSession {
          override val version: Int get() = openedDb.version
          override fun rawQuery(sql: String): Cursor = openedDb.rawQuery(sql, null)
          override fun close() {
            openedDb.close()
          }
        }
        session.use(block)
      } finally {
        runCatching { plainDb?.close() }
        walTempCopy?.let { deleteTempDbAndSidecars(it) }
      }
    }

    // Caso B: SQLCIPH1 (solo entornos de prueba/debug JVM donde no hay JNI libsqlcipher.so)
    if (DatabaseKeyManager.isJvmSealedFile(dbFile)) {
      check(BuildConfig.DEBUG) {
        "El formato SQLCIPH1 está restringido estrictamente a BuildConfig.DEBUG."
      }
      val passphrase = DatabaseKeyManager.getOrCreatePassphrase(appContext)
      val tempPlain = File(appContext.cacheDir, "premig_ro_${System.nanoTime()}.db")
      var tempDb: SQLiteDatabase? = null
      return try {
        DatabaseKeyManager.decryptJvmSealedFileToTempForDebug(dbFile, passphrase, tempPlain)
        val openedTempDb = SQLiteDatabase.openDatabase(tempPlain.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        tempDb = openedTempDb
        val session = object : ReadOnlyDbSession {
          override val version: Int get() = openedTempDb.version
          override fun rawQuery(sql: String): Cursor = openedTempDb.rawQuery(sql, null)
          override fun close() {
            openedTempDb.close()
          }
        }
        session.use(block)
      } finally {
        passphrase.fill(0)
        runCatching { tempDb?.close() }
        deleteTempDbAndSidecars(tempPlain)
      }
    }

    // Caso C: Base de datos cifrada nativa con SQLCipher (producción Android)
    if (!DatabaseKeyManager.isNativeSqlCipherAvailable(appContext)) {
      throw PreMigrationBackupException(
        "SQLCipher nativo no está disponible para leer la base de datos cifrada antes de migrar. Archivos conservados intactos."
      )
    }

    val passphrase = DatabaseKeyManager.getOrCreatePassphrase(appContext)
    var cipherDb: SqlCipherDatabase? = null
    var walTempCopy: File? = null
    return try {
      val openedCipherDb = try {
        val keyCopy = passphrase.clone()
        try {
          SqlCipherDatabase.openDatabase(
            dbFile.absolutePath,
            keyCopy,
            null,
            SqlCipherDatabase.OPEN_READONLY
          )
        } finally {
          keyCopy.fill(0)
        }
      } catch (roError: Exception) {
        val walExists = File("${dbFile.absolutePath}-wal").exists()
        if (!walExists) throw roError
        val tempCopy = copyDbWithWalToTemp(dbFile, appContext.cacheDir, "premig_cipher_wal")
        walTempCopy = tempCopy
        val keyCopy = passphrase.clone()
        try {
          SqlCipherDatabase.openDatabase(
            tempCopy.absolutePath,
            keyCopy,
            null,
            SqlCipherDatabase.OPEN_READWRITE
          )
        } finally {
          keyCopy.fill(0)
        }
      }
      cipherDb = openedCipherDb
      val session = object : ReadOnlyDbSession {
        override val version: Int get() = openedCipherDb.version
        override fun rawQuery(sql: String): Cursor = openedCipherDb.rawQuery(sql, null)
        override fun close() {
          openedCipherDb.close()
        }
      }
      session.use(block)
    } finally {
      passphrase.fill(0)
      runCatching { cipherDb?.close() }
      walTempCopy?.let { deleteTempDbAndSidecars(it) }
    }
  }

  /**
   * 6.2.32 — Verifica si la base de datos (cifrada o plana) requiere migración hacia [targetVersion].
   * Si requiere migración (`1 until targetVersion`), genera y verifica un respaldo JSON completo
   * en `context.filesDir` antes de permitir que Room abra/migre.
   *
   * Si el respaldo falla por cualquier causa, registra `lastMigrationError` y LANZA
   * [PreMigrationBackupException] para abortar la migración conservando los archivos intactos.
   */
  fun ensurePreMigrationBackupBeforeMigration(
    context: Context,
    targetVersion: Int = FlujoControlDatabase.CURRENT_VERSION,
    dbName: String = DB_NAME,
    forceBackup: Boolean = false
  ): File? {
    preMigrationCheckInvocationCountForTests += 1
    val appContext = context.applicationContext
    val dbFile = appContext.getDatabasePath(dbName)
    if (!dbFile.exists() || dbFile.length() == 0L) return null

    var attemptedFromVersion: Int? = null
    return try {
      withReadOnlyDatabase(appContext, dbName) { session ->
        val currentVersion = session.version
        attemptedFromVersion = currentVersion
        if (!forceBackup && (currentVersion <= 0 || currentVersion >= targetVersion)) {
          return@withReadOnlyDatabase null
        }

        testPreMigrationBackupFailureInjector?.invoke()

        val expectedCounts = readCoreCounts(session)
        val jsonContent = exportRawDatabaseToJson(
          queryFn = { sql -> session.rawQuery(sql) },
          fromVersion = currentVersion,
          targetVersion = targetVersion
        )
        verifyExportedJsonSnapshot(jsonContent, expectedCounts)

        val backupFile = writeAndRotateBackupFiles(
          filesDir = appContext.filesDir,
          fromVersion = currentVersion,
          jsonContent = jsonContent
        )
        if (!backupFile.exists() || backupFile.length() <= 0L) {
          throw PreMigrationBackupException("El archivo de respaldo pre-migración resultó vacío.")
        }
        AppLogger.i(
          "PreMigrationBackup",
          "Respaldo pre-migración verificado (v$currentVersion -> v$targetVersion): ${backupFile.name} (${backupFile.length()} bytes)"
        )
        clearMigrationError()
        backupFile
      }
    } catch (e: Throwable) {
      val versionLabel = attemptedFromVersion?.takeIf { it > 0 }?.let { "v$it → v$targetVersion" } ?: "→ v$targetVersion"
      val msg = "No se pudo generar ni verificar el respaldo previo a la migración ($versionLabel). " +
        "La migración se canceló y tu base de datos permanece intacta. (${e.message ?: e.javaClass.simpleName})"
      recordMigrationError(msg)
      AppLogger.e("PreMigrationBackup", msg, e)
      SecurityAuditLogger.recordEvent(
        "PRE_MIGRATION_BACKUP_FAILED",
        "Migración abortada ($versionLabel) por fallo de respaldo previo: ${e.javaClass.simpleName}. Archivos intactos."
      )
      if (e is PreMigrationBackupException) throw e
      throw PreMigrationBackupException(msg, e)
    }
  }

  /**
   * 6.2.32 — Genera y verifica un respaldo JSON interno completo de la BD actual
   * (cifrada o plana) antes de reemplazarla por una base de datos importada (`.flujodb`).
   */
  fun createVerifiedJsonSnapshotOfCurrentDatabase(
    context: Context,
    dbName: String = DB_NAME
  ): Pair<File, String> {
    val appContext = context.applicationContext
    val dbFile = appContext.getDatabasePath(dbName)
    if (!dbFile.exists() || dbFile.length() == 0L) {
      throw PreMigrationBackupException("No existe base de datos actual para respaldar.")
    }
    return try {
      withReadOnlyDatabase(appContext, dbName) { session ->
        val currentVersion = session.version.coerceAtLeast(1)
        val expectedCounts = readCoreCounts(session)
        val jsonContent = exportRawDatabaseToJson(
          queryFn = { sql -> session.rawQuery(sql) },
          fromVersion = currentVersion,
          targetVersion = FlujoControlDatabase.CURRENT_VERSION
        )
        verifyExportedJsonSnapshot(jsonContent, expectedCounts)
        val file = writeAndRotateBackupFiles(
          filesDir = appContext.filesDir,
          fromVersion = currentVersion,
          jsonContent = jsonContent,
          nowMillis = System.currentTimeMillis()
        )
        if (!file.exists() || file.length() <= 0L) {
          throw PreMigrationBackupException("El respaldo previo al reemplazo resultó vacío.")
        }
        file to jsonContent
      }
    } catch (e: Throwable) {
      if (e is PreMigrationBackupException) throw e
      throw PreMigrationBackupException(
        "No se pudo respaldar la base de datos actual antes de reemplazarla: ${e.message ?: e.javaClass.simpleName}",
        e
      )
    }
  }

  private fun readCoreCounts(session: ReadOnlyDbSession): Map<String, Int> {
    val counts = mutableMapOf<String, Int>()
    for (table in listOf("accounts", "movements")) {
      try {
        session.rawQuery("SELECT COUNT(*) FROM `$table`").use { cursor ->
          if (cursor.moveToFirst()) {
            counts[table] = cursor.getInt(0)
          }
        }
      } catch (_: Exception) {
        // Older schema may not contain a table
      }
    }
    return counts
  }

  private fun verifyExportedJsonSnapshot(jsonContent: String, expectedCounts: Map<String, Int>) {
    if (jsonContent.isBlank()) {
      throw PreMigrationBackupException("El contenido del respaldo JSON está vacío.")
    }
    val parsed = try {
      JSONObject(jsonContent)
    } catch (e: Exception) {
      throw PreMigrationBackupException("El respaldo JSON generado no es válido.", e)
    }
    if (!parsed.has("version")) {
      throw PreMigrationBackupException("El respaldo JSON generado carece de campo version.")
    }
    val accountsLen = parsed.optJSONArray("accounts")?.length() ?: 0
    val movementsLen = parsed.optJSONArray("movements")?.length() ?: 0
    expectedCounts["accounts"]?.let { expectedAcc ->
      if (accountsLen != expectedAcc) {
        throw PreMigrationBackupException(
          "Conteo de cuentas inconsistente en respaldo previo (esperado=$expectedAcc, exportado=$accountsLen)."
        )
      }
    }
    expectedCounts["movements"]?.let { expectedMov ->
      if (movementsLen != expectedMov) {
        throw PreMigrationBackupException(
          "Conteo de movimientos inconsistente en respaldo previo (esperado=$expectedMov, exportado=$movementsLen)."
        )
      }
    }
  }

  /**
   * Mantenido por retrocompatibilidad con `Phase0MigrationAndBackupTest`.
   * Verifica la versión en disco antes de que Room abra/migre y exporta respaldo JSON rotado.
   * Devuelve `null` si no aplica migración o si falla en modo no-estricto.
   */
  fun backupBeforeMigrationIfNeeded(
    context: Context,
    targetVersion: Int = FlujoControlDatabase.CURRENT_VERSION,
    dbName: String = DB_NAME,
    forceBackup: Boolean = false
  ): File? {
    return try {
      ensurePreMigrationBackupBeforeMigration(
        context = context,
        targetVersion = targetVersion,
        dbName = dbName,
        forceBackup = forceBackup
      )
    } catch (e: Exception) {
      AppLogger.w("PreMigrationBackup", "No se pudo exportar respaldo pre-migración", e)
      null
    }
  }

  /**
   * Writes the pre-migration backup into internal private storage (`context.filesDir/backup-pre-migracion-vX.json`)
   * and prunes older pre-migration backups so only the last 2 are kept.
   */
  fun writeAndRotateBackupFiles(
    filesDir: File,
    fromVersion: Int,
    jsonContent: String,
    nowMillis: Long = System.currentTimeMillis()
  ): File {
    if (!filesDir.exists()) {
      filesDir.mkdirs()
    }
    val backupFile = File(filesDir, "${BACKUP_PREFIX}${fromVersion}.json")
    backupFile.writeText(jsonContent, Charsets.UTF_8)
    backupFile.setLastModified(nowMillis)

    pruneOldBackups(filesDir)
    return backupFile
  }

  private fun extractVersionNumber(file: File): Int {
    val versionStr = file.name
      .removePrefix(BACKUP_PREFIX)
      .removeSuffix(".json")
      .substringBefore("-")
    return versionStr.toIntOrNull() ?: 0
  }

  fun pruneOldBackups(filesDir: File, maxToKeep: Int = MAX_BACKUPS_TO_KEEP) {
    val backups = filesDir.listFiles { file ->
      file.isFile &&
        file.name.startsWith(BACKUP_PREFIX) &&
        file.name.endsWith(".json")
    }?.sortedWith(
      compareByDescending<File> { it.lastModified() }
        .thenByDescending { extractVersionNumber(it) }
    ) ?: return

    if (backups.size > maxToKeep) {
      backups.drop(maxToKeep).forEach { oldFile ->
        oldFile.delete()
      }
    }
  }

  fun listPreMigrationBackups(context: Context): List<File> {
    val filesDir = context.filesDir
    return filesDir.listFiles { file ->
      file.isFile &&
        file.name.startsWith(BACKUP_PREFIX) &&
        file.name.endsWith(".json")
    }?.sortedWith(
      compareByDescending<File> { it.lastModified() }
        .thenByDescending { extractVersionNumber(it) }
    ) ?: emptyList()
  }

  fun getLatestPreMigrationBackup(context: Context): File? {
    return listPreMigrationBackups(context).firstOrNull()
  }

  fun readLatestPreMigrationBackupJson(context: Context): String? {
    val latest = getLatestPreMigrationBackup(context) ?: return null
    return try {
      latest.readText(Charsets.UTF_8)
    } catch (_: Exception) {
      null
    }
  }

  private fun exportRawDatabaseToJson(
    queryFn: (String) -> Cursor,
    fromVersion: Int,
    targetVersion: Int
  ): String {
    val root = JSONObject()
    root.put("version", 3)
    root.put("schemaFromVersion", fromVersion)
    root.put("schemaTargetVersion", targetVersion)
    root.put("app", "FlujoControl Pro Native")
    root.put("exportedAt", java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()))
    root.put("userName", "Respaldo Pre-Migración v$fromVersion")

    val isCentsSchema = fromVersion >= 4

    root.put("accounts", exportTableSafely(queryFn, "accounts") { c ->
      JSONObject().apply {
        put("id", c.str("id"))
        put("name", c.str("name", "Cuenta"))
        put("bankName", c.str("bankName", ""))
        put("type", c.str("type", "DEBIT"))
        put("balance", c.moneyVal("balance", isCentsSchema, 0.0))
        c.nullableMoneyVal("totalOriginal", isCentsSchema)?.let { put("totalOriginal", it) }
        c.nullableMoneyVal("monthlyPayment", isCentsSchema)?.let { put("monthlyPayment", it) }
        c.nullableMoneyVal("creditLimit", isCentsSchema)?.let { put("creditLimit", it) }
        c.nullableInt("cutoffDay")?.let { put("cutoffDay", it) }
        c.nullableInt("paymentDueDay")?.let { put("paymentDueDay", it) }
        c.nullableInt("paymentDueDaysAfterCutoff")?.let { put("paymentDueDaysAfterCutoff", it) }
        c.nullableMoneyVal("minimumPaymentFixedCents", isCentsSchema)?.let { put("minimumPaymentFixed", it) }
        c.nullableStr("endDate")?.let { put("endDate", it) }
        c.nullableMoneyVal("apr", isCentsSchema)?.let { put("apr", it) }
        put("color", c.str("color", "#3b82f6"))
        c.nullableStr("imageUrl")?.let { put("imageUrl", it) }
        put("status", c.str("status", "ACTIVE"))
      }
    })

    root.put("accountCategories", exportTableSafely(queryFn, "account_categories") { c ->
      JSONObject().apply {
        put("id", c.str("id"))
        put("accountId", c.str("accountId"))
        put("name", c.str("name", "General"))
        put("type", c.str("type", "EXPENSE"))
        put("icon", c.str("icon", "Tag"))
      }
    })

    root.put("movements", exportTableSafely(queryFn, "movements") { c ->
      JSONObject().apply {
        put("id", c.str("id"))
        put("date", c.str("date"))
        MovementTimeFormatter.sanitizeTimeOrNull(c.nullableStr("time"))?.let { put("time", it) }
        put("type", c.str("type", "EXPENSE"))
        put("amount", c.moneyVal("amount", isCentsSchema, 0.0))
        put("accountId", c.str("accountId"))
        c.nullableStr("toAccountId")?.let { put("toAccountId", it) }
        put("title", c.str("title", "Movimiento"))
        put("category", c.str("category", "Otros gastos"))
        c.nullableStr("obligationId")?.let { put("obligationId", it) }
        c.nullableStr("goalId")?.let { put("goalId", it) }
        c.nullableStr("receipt")?.let { put("receipt", it) }
      }
    })

    root.put("obligations", exportTableSafely(queryFn, "obligations") { c ->
      JSONObject().apply {
        put("id", c.str("id"))
        put("title", c.str("title", "Pago programado"))
        put("type", c.str("type", "EXPENSE"))
        put("category", c.str("category", "Servicios"))
        put("amount", c.moneyVal("amount", isCentsSchema, 0.0))
        put("frequency", c.str("frequency", "MONTHLY"))
        c.nullableInt("dayOfMonth")?.let { put("dayOfMonth", it) }
        c.nullableInt("dayOfWeek")?.let { put("dayOfWeek", it) }
        c.nullableStr("dueDate")?.let { put("dueDate", it) }
        c.nullableInt("totalInstallments")?.let { put("totalInstallments", it) }
        c.nullableInt("paidInstallments")?.let { put("paidInstallments", it) }
        put("paymentRestriction", c.str("paymentRestriction", "ANY"))
        c.nullableStr("linkedAccountId")?.let { put("linkedAccountId", it) }
        c.nullableStr("lastPaidKey")?.let { put("lastPaidKey", it) }
        put("done", c.int("done", 0) != 0)
        put("reminderEnabled", c.int("reminderEnabled", 1) != 0)
        put("reminderDaysBefore", c.int("reminderDaysBefore", 1))
        put("reminderHour", c.int("reminderHour", 9))
        c.nullableInt("anchorMonth")?.let { put("anchorMonth", it) }
        val obTitle = c.str("title", "Pago programado")
        val hasCutoffCol = c.getColumnIndex("isCutoffNotice") >= 0
        val cutoffVal = if (hasCutoffCol) {
          c.int("isCutoffNotice", 0) != 0
        } else {
          obTitle.startsWith("Corte de tarjeta", ignoreCase = true)
        }
        put("isCutoffNotice", cutoffVal)
      }
    })

    root.put("budgets", exportTableSafely(queryFn, "budgets") { c ->
      JSONObject().apply {
        put("category", c.str("category"))
        put("monthlyLimit", c.moneyVal("monthlyLimit", isCentsSchema, 0.0))
      }
    })

    root.put("goals", exportTableSafely(queryFn, "goals") { c ->
      JSONObject().apply {
        put("id", c.str("id"))
        put("name", c.str("name", "Meta"))
        put("target", c.moneyVal("target", isCentsSchema, 0.0))
        put("saved", c.moneyVal("saved", isCentsSchema, 0.0))
        put("deadline", c.str("deadline", "2026-12-31"))
      }
    })

    root.put("wishlist", exportTableSafely(queryFn, "wishlist") { c ->
      JSONObject().apply {
        put("id", c.str("id"))
        put("type", c.str("type", "WISHLIST"))
        put("title", c.str("title", "Deseo"))
        put("store", c.str("store", ""))
        put("preorderDate", c.str("preorderDate", ""))
        put("releaseDate", c.str("releaseDate", ""))
        put("currency", c.str("currency", "MXN"))
        put("price", c.moneyVal("price", isCentsSchema, 0.0))
        put("url", c.str("url", ""))
        put("notes", c.str("notes", ""))
        put("status", c.str("status", "PENDING"))
        c.nullableStr("imageUrl")?.let { put("imageUrl", it) }
        if (c.int("releaseDateEstimated", 0) != 0) put("releaseDateEstimated", true)
        c.nullableStr("releaseOriginalLabel")?.let { put("releaseOriginalLabel", it) }
        c.nullableStr("storeStatus")?.let { put("storeStatus", it) }
      }
    })

    return root.toString(2)
  }

  private fun exportTableSafely(
    queryFn: (String) -> Cursor,
    tableName: String,
    rowMapper: (Cursor) -> JSONObject
  ): JSONArray {
    val array = JSONArray()
    var cursor: Cursor? = null
    try {
      cursor = queryFn("SELECT * FROM `$tableName`")
      while (cursor.moveToNext()) {
        array.put(rowMapper(cursor))
      }
    } catch (_: Exception) {
      // Table might not exist in an older version
    } finally {
      cursor?.close()
    }
    return array
  }

  private fun Cursor.str(col: String, default: String = ""): String {
    val idx = getColumnIndex(col)
    if (idx < 0 || isNull(idx)) return default
    return getString(idx) ?: default
  }

  private fun Cursor.nullableStr(col: String): String? {
    val idx = getColumnIndex(col)
    if (idx < 0 || isNull(idx)) return null
    return getString(idx)?.takeIf { it.isNotBlank() }
  }

  private fun Cursor.moneyVal(col: String, isCentsSchema: Boolean, default: Double = 0.0): Double {
    val idx = getColumnIndex(col)
    if (idx < 0 || isNull(idx)) return default
    return if (isCentsSchema) getLong(idx) / 100.0 else getDouble(idx)
  }

  private fun Cursor.nullableMoneyVal(col: String, isCentsSchema: Boolean): Double? {
    val idx = getColumnIndex(col)
    if (idx < 0 || isNull(idx)) return null
    return if (isCentsSchema) getLong(idx) / 100.0 else getDouble(idx)
  }

  private fun Cursor.int(col: String, default: Int = 0): Int {
    val idx = getColumnIndex(col)
    if (idx < 0 || isNull(idx)) return default
    return getInt(idx)
  }

  private fun Cursor.nullableInt(col: String): Int? {
    val idx = getColumnIndex(col)
    if (idx < 0 || isNull(idx)) return null
    return getInt(idx)
  }
}
