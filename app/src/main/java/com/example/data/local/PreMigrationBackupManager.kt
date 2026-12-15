package com.example.data.local

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Fase 0 — Red de Seguridad:
 * Exporta un respaldo JSON completo al almacenamiento interno privado (context.filesDir)
 * antes de aplicar cualquier migración de Room y conserva los 2 últimos respaldos.
 * Si una migración falla, la base de datos original NO se borra y puede restaurarse
 * desde el respaldo pre-migración.
 */
object PreMigrationBackupManager {

  const val DB_NAME = "flujocontrol_pro_db"
  const val BACKUP_PREFIX = "backup-pre-migracion-v"
  private const val MAX_BACKUPS_TO_KEEP = 2

  @Volatile
  var lastMigrationError: String? = null
    private set

  fun recordMigrationError(message: String) {
    lastMigrationError = message
  }

  fun clearMigrationError() {
    lastMigrationError = null
  }

  /**
   * Checks the on-disk SQLite version before Room opens/migrates the database.
   * If the database exists and its version (1 until targetVersion) is older than [targetVersion],
   * or if [forceBackup] is true, exports a full JSON snapshot to context.filesDir and retains
   * the 2 most recent pre-migration backups.
   */
  fun backupBeforeMigrationIfNeeded(
    context: Context,
    targetVersion: Int = FlujoControlDatabase.CURRENT_VERSION,
    dbName: String = DB_NAME,
    forceBackup: Boolean = false
  ): File? {
    val dbFile = context.getDatabasePath(dbName)
    if (!dbFile.exists() || dbFile.length() == 0L) return null

    var rawDb: SQLiteDatabase? = null
    return try {
      rawDb = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
      val currentVersion = rawDb.version
      if (!forceBackup && (currentVersion <= 0 || currentVersion >= targetVersion)) {
        return null
      }
      val jsonContent = exportRawDatabaseToJson(rawDb, currentVersion, targetVersion)
      writeAndRotateBackupFiles(context.filesDir, currentVersion, jsonContent)
    } catch (e: Exception) {
      com.example.data.security.AppLogger.w("PreMigrationBackup", "No se pudo exportar respaldo pre-migración de SQLite plano", e)
      null
    } finally {
      try {
        rawDb?.close()
      } catch (_: Exception) {
      }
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
    db: SQLiteDatabase,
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

    root.put("accounts", exportTableSafely(db, "accounts") { c ->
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

    root.put("accountCategories", exportTableSafely(db, "account_categories") { c ->
      JSONObject().apply {
        put("id", c.str("id"))
        put("accountId", c.str("accountId"))
        put("name", c.str("name", "General"))
        put("type", c.str("type", "EXPENSE"))
        put("icon", c.str("icon", "Tag"))
      }
    })

    root.put("movements", exportTableSafely(db, "movements") { c ->
      JSONObject().apply {
        put("id", c.str("id"))
        put("date", c.str("date"))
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

    root.put("obligations", exportTableSafely(db, "obligations") { c ->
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

    root.put("budgets", exportTableSafely(db, "budgets") { c ->
      JSONObject().apply {
        put("category", c.str("category"))
        put("monthlyLimit", c.moneyVal("monthlyLimit", isCentsSchema, 0.0))
      }
    })

    root.put("goals", exportTableSafely(db, "goals") { c ->
      JSONObject().apply {
        put("id", c.str("id"))
        put("name", c.str("name", "Meta"))
        put("target", c.moneyVal("target", isCentsSchema, 0.0))
        put("saved", c.moneyVal("saved", isCentsSchema, 0.0))
        put("deadline", c.str("deadline", "2026-12-31"))
      }
    })

    root.put("wishlist", exportTableSafely(db, "wishlist") { c ->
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
    db: SQLiteDatabase,
    tableName: String,
    rowMapper: (Cursor) -> JSONObject
  ): JSONArray {
    val array = JSONArray()
    var cursor: Cursor? = null
    try {
      cursor = db.rawQuery("SELECT * FROM `$tableName`", null)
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
