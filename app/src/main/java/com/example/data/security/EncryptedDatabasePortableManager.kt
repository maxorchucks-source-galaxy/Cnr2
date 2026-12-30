package com.example.data.security

import android.content.Context
import android.database.sqlite.SQLiteDatabase as FrameworkSqliteDatabase
import androidx.room.Room
import com.example.BuildConfig
import com.example.QuickAddNotificationManager
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.PreMigrationBackupManager
import com.example.widget.FlujoQuickWidgetProvider
import java.io.File
import java.security.SecureRandom
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.sqlcipher.database.SQLiteDatabase as SqlCipherDatabase

/**
 * 6.2.32 — Exportación e importación portable de la base de datos cifrada (`.flujodb`).
 *
 * Principios de seguridad:
 * - Producción (Android): usa exclusivamente `sqlcipher_export` hacia un archivo temporal privado,
 *   jamás copia la BD viva + WAL y jamás escribe SQLite en texto plano. Si la librería SQLCipher
 *   no soporta `sqlcipher_export`, la operación se detiene con error explícito.
 * - Entorno JVM/Robolectric debug (`BuildConfig.DEBUG` sin `libsqlcipher.so`): usa un contenedor
 *   cifrado autenticado `FLUJODB1` (PBKDF2-HMAC-SHA256 120k + AES-256-GCM) sobre snapshot
 *   consistente (`VACUUM INTO`) para ejercitar de punta a punta validación, contraseña errónea,
 *   integridad, ausencia de texto plano y promoción en pruebas unitarias.
 * - La contraseña del usuario (mínimo 8 caracteres) viaja como `CharArray`, nunca se guarda ni se
 *   imprime en logs y se sobrescribe con `'\u0000'` en `finally`.
 * - La clave del dispositivo (Android Keystore / passphrase de `DatabaseKeyManager`) jamás se exporta.
 */
object EncryptedDatabasePortableManager {

  const val MIN_PASSWORD_LENGTH = 8
  const val FILE_EXTENSION = ".flujodb"
  const val MIME_TYPE = "application/octet-stream"

  private const val DEBUG_CONTAINER_MAGIC = "FLUJODB1"
  private const val PBKDF2_ITERATIONS = 120_000
  private const val SALT_BYTES = 16
  private const val IV_BYTES = 12
  private const val KEY_BITS = 256
  private const val GCM_TAG_BITS = 128

  val REQUIRED_CORE_TABLES = listOf(
    "accounts",
    "account_categories",
    "movements",
    "obligations",
    "budgets",
    "goals",
    "wishlist"
  )

  private val FILE_TS_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.US)

  data class EncryptedDbExportResult(
    val tempFile: File,
    val suggestedFileName: String,
    val schemaVersion: Int,
    val accountsCount: Int,
    val movementsCount: Int
  )

  data class EncryptedDbImportPreview(
    val tempFilePath: String,
    val schemaVersion: Int,
    val accountsCount: Int,
    val movementsCount: Int,
    val obligationsCount: Int,
    val goalsCount: Int,
    val wishlistCount: Int,
    val minDate: String?,
    val maxDate: String?,
    val liquidBalanceCents: Long,
    val debtBalanceCents: Long,
    val movementsSumCents: Long
  )

  @Volatile
  internal var testPostPromotionVerificationFailureInjector: (() -> Unit)? = null

  sealed class EncryptedDbImportResult {
    data class Success(
      val accountsCount: Int,
      val movementsCount: Int,
      val previousPrimaryBackupName: String?,
      val migratedFromVersion: Int?
    ) : EncryptedDbImportResult()

    data class SuccessWithWarning(
      val accountsCount: Int,
      val movementsCount: Int,
      val previousPrimaryBackupName: String?,
      val migratedFromVersion: Int?,
      val warningMessage: String
    ) : EncryptedDbImportResult()

    data class Failed(
      val reason: String,
      val cause: Throwable? = null
    ) : EncryptedDbImportResult()
  }

  fun suggestedExportFileName(
    nowDateTime: LocalDateTime = LocalDateTime.now(),
    schemaVersion: Int = FlujoControlDatabase.CURRENT_VERSION
  ): String {
    return "FlujoControl-BD-v${schemaVersion}-${nowDateTime.format(FILE_TS_FORMATTER)}${FILE_EXTENSION}"
  }

  fun validatePassword(password: CharArray, confirm: CharArray? = null): String? {
    if (password.size < MIN_PASSWORD_LENGTH) {
      return "La contraseña debe tener al menos $MIN_PASSWORD_LENGTH caracteres."
    }
    if (password.any { it == '\u0000' }) {
      return "La contraseña contiene caracteres no válidos."
    }
    if (confirm != null && !password.contentEquals(confirm)) {
      return "Las contraseñas no coinciden."
    }
    return null
  }

  private fun escapeSqlPath(path: String): String = path.replace("'", "''")

  private fun escapeSqlPassword(chars: CharArray): String {
    val sb = StringBuilder(chars.size + 4)
    for (c in chars) {
      if (c == '\'') sb.append("''") else sb.append(c)
    }
    return sb.toString()
  }

  private fun isDebugContainerFile(file: File): Boolean {
    if (!file.exists() || file.length() < DEBUG_CONTAINER_MAGIC.length.toLong()) return false
    return try {
      val hdr = ByteArray(DEBUG_CONTAINER_MAGIC.length)
      file.inputStream().use { it.read(hdr) }
      String(hdr, Charsets.US_ASCII) == DEBUG_CONTAINER_MAGIC
    } catch (_: Exception) {
      false
    }
  }

  private fun deleteSqliteSidecars(baseFile: File) {
    runCatching { File("${baseFile.absolutePath}-wal").delete() }
    runCatching { File("${baseFile.absolutePath}-shm").delete() }
    runCatching { File("${baseFile.absolutePath}.sqlcipher_seal").delete() }
  }

  private fun derivePortableKey(password: CharArray, salt: ByteArray): SecretKeySpec {
    val spec = PBEKeySpec(password, salt, PBKDF2_ITERATIONS, KEY_BITS)
    return try {
      val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
      val keyBytes = factory.generateSecret(spec).encoded
      try {
        SecretKeySpec(keyBytes, "AES")
      } finally {
        keyBytes.fill(0)
      }
    } finally {
      spec.clearPassword()
    }
  }

  private fun encryptFileToDebugContainer(plainFile: File, password: CharArray, destFile: File) {
    check(BuildConfig.DEBUG) {
      "El contenedor FLUJODB1 está estrictamente restringido a BuildConfig.DEBUG."
    }
    val plainBytes = plainFile.readBytes()
    val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
    val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
    val key = derivePortableKey(password, salt)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    val cipherBytes = cipher.doFinal(plainBytes)
    val magic = DEBUG_CONTAINER_MAGIC.toByteArray(Charsets.US_ASCII)
    val out = ByteArray(magic.size + salt.size + iv.size + cipherBytes.size)
    var offset = 0
    System.arraycopy(magic, 0, out, offset, magic.size); offset += magic.size
    System.arraycopy(salt, 0, out, offset, salt.size); offset += salt.size
    System.arraycopy(iv, 0, out, offset, iv.size); offset += iv.size
    System.arraycopy(cipherBytes, 0, out, offset, cipherBytes.size)
    destFile.parentFile?.mkdirs()
    destFile.writeBytes(out)
  }

  private fun decryptDebugContainerToFile(containerFile: File, password: CharArray, destPlainFile: File) {
    check(BuildConfig.DEBUG) {
      "El contenedor FLUJODB1 está estrictamente restringido a BuildConfig.DEBUG."
    }
    val raw = containerFile.readBytes()
    val headerSize = DEBUG_CONTAINER_MAGIC.length + SALT_BYTES + IV_BYTES
    if (raw.size <= headerSize) {
      throw IllegalArgumentException("El archivo .flujodb está dañado o incompleto.")
    }
    val magic = String(raw.copyOfRange(0, DEBUG_CONTAINER_MAGIC.length), Charsets.US_ASCII)
    if (magic != DEBUG_CONTAINER_MAGIC) {
      throw IllegalArgumentException("Formato de archivo .flujodb inválido.")
    }
    val saltStart = DEBUG_CONTAINER_MAGIC.length
    val ivStart = saltStart + SALT_BYTES
    val ctStart = ivStart + IV_BYTES
    val salt = raw.copyOfRange(saltStart, ivStart)
    val iv = raw.copyOfRange(ivStart, ctStart)
    val ct = raw.copyOfRange(ctStart, raw.size)
    val key = derivePortableKey(password, salt)
    val plainBytes = try {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
      cipher.doFinal(ct)
    } catch (e: Exception) {
      throw IllegalArgumentException(
        "Contraseña incorrecta o archivo .flujodb corrupto. Tu base de datos actual no se modificó.",
        e
      )
    }
    destPlainFile.parentFile?.mkdirs()
    destPlainFile.writeBytes(plainBytes)
  }

  private fun checkpointActiveDatabase(context: Context) {
    val db = FlujoControlDatabase.getDatabase(context)
    db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").use { cursor ->
      if (cursor.moveToFirst()) {
        // Checkpoint completed
      }
    }
  }

  private fun countTables(queryFn: (String) -> android.database.Cursor): Map<String, Int> {
    val result = mutableMapOf<String, Int>()
    for (table in REQUIRED_CORE_TABLES) {
      try {
        queryFn("SELECT COUNT(*) FROM `$table`").use { c ->
          if (c.moveToFirst()) result[table] = c.getInt(0)
        }
      } catch (_: Exception) {
        // Optional missing table handled by caller
      }
    }
    return result
  }

  private fun verifyIntegrity(queryFn: (String) -> android.database.Cursor) {
    val integrity = queryFn("PRAGMA integrity_check").use { c ->
      if (c.moveToFirst()) c.getString(0)?.trim().orEmpty() else ""
    }
    if (!integrity.equals("ok", ignoreCase = true)) {
      throw IllegalStateException("La verificación de integridad (PRAGMA integrity_check) falló: $integrity")
    }
  }

  private fun readPreviewFromQueries(
    tempFilePath: String,
    schemaVersion: Int,
    queryFn: (String) -> android.database.Cursor
  ): EncryptedDbImportPreview {
    if (schemaVersion <= 0) {
      throw IllegalArgumentException("El archivo no tiene una versión de esquema válida de FlujoControl.")
    }
    if (schemaVersion > FlujoControlDatabase.CURRENT_VERSION) {
      throw IllegalArgumentException(
        "Esta base de datos es de una versión más nueva de FlujoControl (esquema v$schemaVersion; " +
          "versión soportada: v${FlujoControlDatabase.CURRENT_VERSION}). Actualiza la app antes de importarla. " +
          "Tu base de datos actual está intacta."
      )
    }

    val presentTables = mutableSetOf<String>()
    queryFn("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
      while (c.moveToNext()) {
        c.getString(0)?.let { presentTables.add(it) }
      }
    }
    val missing = REQUIRED_CORE_TABLES.filterNot { it in presentTables }
    if (missing.isNotEmpty()) {
      throw IllegalArgumentException(
        "El archivo no contiene todas las tablas esperadas de FlujoControl (faltan: ${missing.joinToString(", ")}). " +
          "Tu base de datos actual no se modificó."
      )
    }

    val isCentsSchema = schemaVersion >= 4
    val scalarInt = { sql: String ->
      queryFn(sql).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }
    val scalarMoneyCents = { sql: String ->
      queryFn(sql).use { c ->
        if (c.moveToFirst() && !c.isNull(0)) {
          if (isCentsSchema) c.getLong(0) else kotlin.math.round(c.getDouble(0) * 100.0).toLong()
        } else {
          0L
        }
      }
    }

    val accountsCount = scalarInt("SELECT COUNT(*) FROM `accounts`")
    val movementsCount = scalarInt("SELECT COUNT(*) FROM `movements`")
    val obligationsCount = scalarInt("SELECT COUNT(*) FROM `obligations`")
    val goalsCount = scalarInt("SELECT COUNT(*) FROM `goals`")
    val wishlistCount = scalarInt("SELECT COUNT(*) FROM `wishlist`")

    var minDate: String? = null
    var maxDate: String? = null
    queryFn("SELECT MIN(date), MAX(date) FROM `movements` WHERE date IS NOT NULL AND date != ''").use { c ->
      if (c.moveToFirst()) {
        minDate = c.getString(0)?.takeIf { it.isNotBlank() }
        maxDate = c.getString(1)?.takeIf { it.isNotBlank() }
      }
    }

    val liquidBalanceCents = scalarMoneyCents(
      "SELECT COALESCE(SUM(balance), 0) FROM `accounts` WHERE status = 'ACTIVE' AND type IN ('DEBIT', 'CASH')"
    )
    val debtBalanceCents = scalarMoneyCents(
      "SELECT COALESCE(SUM(CASE WHEN balance > 0 THEN balance ELSE 0 END), 0) FROM `accounts` " +
        "WHERE status = 'ACTIVE' AND type IN ('CREDIT', 'LOAN', 'DEPARTMENTAL_CREDIT')"
    )
    val movementsSumCents = scalarMoneyCents("SELECT COALESCE(SUM(amount), 0) FROM `movements`")

    return EncryptedDbImportPreview(
      tempFilePath = tempFilePath,
      schemaVersion = schemaVersion,
      accountsCount = accountsCount,
      movementsCount = movementsCount,
      obligationsCount = obligationsCount,
      goalsCount = goalsCount,
      wishlistCount = wishlistCount,
      minDate = minDate,
      maxDate = maxDate,
      liquidBalanceCents = liquidBalanceCents,
      debtBalanceCents = debtBalanceCents,
      movementsSumCents = movementsSumCents
    )
  }

  /**
   * Exporta una copia consistente y portable de la base de datos cifrada con la contraseña del usuario.
   * Verifica integridad, versión de esquema y conteos reabriendo la copia en solo lectura antes de devolverla.
   *
   * El llamador debe borrar `result.tempFile` al terminar de copiarlo al destino SAF.
   * `password` se sobrescribe con `'\u0000'` en `finally`.
   */
  suspend fun exportEncryptedDatabaseToTempFile(
    context: Context,
    password: CharArray
  ): EncryptedDbExportResult = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    val pwdCopy = password.clone()
    password.fill('\u0000')
    val tempFile = File(appContext.cacheDir, "export_flujodb_${System.nanoTime()}${FILE_EXTENSION}")
    var devicePassphrase: ByteArray? = null
    try {
      validatePassword(pwdCopy)?.let { throw IllegalArgumentException(it) }
      checkpointActiveDatabase(appContext)
      val primaryFile = appContext.getDatabasePath(PreMigrationBackupManager.DB_NAME)
      if (!primaryFile.exists() || primaryFile.length() == 0L) {
        throw IllegalStateException("No existe una base de datos activa para exportar.")
      }

      val useNativeSqlCipher = DatabaseKeyManager.isNativeSqlCipherAvailable(appContext) &&
        !DatabaseKeyManager.isJvmSealedFile(primaryFile)

      if (useNativeSqlCipher) {
        val devPass = DatabaseKeyManager.getOrCreatePassphrase(appContext)
        devicePassphrase = devPass
        val srcCounts: Map<String, Int>
        val sourceVersion: Int
        var srcDb: SqlCipherDatabase? = null
        try {
          val openKey = devPass.clone()
          val openedSrcDb = try {
            SqlCipherDatabase.openDatabase(
              primaryFile.absolutePath,
              openKey,
              null,
              SqlCipherDatabase.OPEN_READWRITE
            )
          } finally {
            openKey.fill(0)
          }
          srcDb = openedSrcDb
          sourceVersion = openedSrcDb.version
          srcCounts = countTables { sql -> openedSrcDb.rawQuery(sql, null) }

          // Usar sqlcipher_export hacia un archivo temporal cifrado con la contraseña del usuario.
          // Nunca se copia la BD viva + WAL ni se escribe en texto plano.
          val escapedPath = escapeSqlPath(tempFile.absolutePath)
          val escapedPwd = escapeSqlPassword(pwdCopy)
          try {
            if (tempFile.exists()) tempFile.delete()
            deleteSqliteSidecars(tempFile)
            openedSrcDb.rawExecSQL("ATTACH DATABASE '$escapedPath' AS export_db KEY '$escapedPwd';")
            openedSrcDb.rawExecSQL("SELECT sqlcipher_export('export_db');")
            openedSrcDb.rawExecSQL("PRAGMA export_db.user_version = $sourceVersion;")
            openedSrcDb.rawExecSQL("DETACH DATABASE export_db;")
          } catch (e: Throwable) {
            runCatching { openedSrcDb.rawExecSQL("DETACH DATABASE export_db;") }
            runCatching { tempFile.delete() }
            deleteSqliteSidecars(tempFile)
            throw IllegalStateException(
              "Esta versión de SQLCipher no pudo ejecutar sqlcipher_export. Exportación cancelada para proteger tus datos.",
              e
            )
          }
        } finally {
          runCatching { srcDb?.close() }
        }
        deleteSqliteSidecars(tempFile)

        if (!tempFile.exists() || tempFile.length() == 0L || DatabaseKeyManager.isPlaintextSqliteFile(tempFile)) {
          throw IllegalStateException("El archivo exportado no es válido o quedó sin cifrar. Exportación cancelada.")
        }

        // Verificación obligatoria: reabrir copia en solo lectura con la contraseña elegida
        var verifyDb: SqlCipherDatabase? = null
        val verifyPwd = pwdCopy.clone()
        try {
          val openedVerifyDb = SqlCipherDatabase.openDatabase(
            tempFile.absolutePath,
            verifyPwd,
            null,
            SqlCipherDatabase.OPEN_READONLY
          )
          verifyDb = openedVerifyDb
          verifyIntegrity { sql -> openedVerifyDb.rawQuery(sql, null) }
          if (openedVerifyDb.version != sourceVersion) {
            throw IllegalStateException(
              "Versión de esquema distinta en copia exportada (esperado=$sourceVersion, obtenido=${openedVerifyDb.version})."
            )
          }
          val exportedCounts = countTables { sql -> openedVerifyDb.rawQuery(sql, null) }
          if (exportedCounts["accounts"] != srcCounts["accounts"] ||
            exportedCounts["movements"] != srcCounts["movements"]
          ) {
            throw IllegalStateException("Conteo de cuentas o movimientos no coincide en la copia exportada.")
          }
        } finally {
          verifyPwd.fill('\u0000')
          runCatching { verifyDb?.close() }
        }

        SecurityAuditLogger.recordEvent(
          "DB_PORTABLE_EXPORT_OK",
          "Exportación cifrada portátil verificada (esquema v$sourceVersion, cuentas=${srcCounts["accounts"] ?: 0}, movimientos=${srcCounts["movements"] ?: 0})."
        )
        return@withContext EncryptedDbExportResult(
          tempFile = tempFile,
          suggestedFileName = suggestedExportFileName(schemaVersion = sourceVersion),
          schemaVersion = sourceVersion,
          accountsCount = srcCounts["accounts"] ?: 0,
          movementsCount = srcCounts["movements"] ?: 0
        )
      }

      // Producción sin SQLCipher nativo: detenerse siempre (nunca caer a copia cruda ni a texto plano)
      if (!BuildConfig.DEBUG) {
        throw IllegalStateException(
          "SQLCipher nativo no está disponible en este dispositivo para ejecutar sqlcipher_export. " +
            "Exportación cancelada."
        )
      }

      // Entorno de prueba/debug JVM (BuildConfig.DEBUG): snapshot consistente vía VACUUM INTO + FLUJODB1 (AES-256-GCM)
      val snapshotFile = File(appContext.cacheDir, "export_snapshot_${System.nanoTime()}.db")
      val verifyPlainFile = File(appContext.cacheDir, "export_verify_${System.nanoTime()}.db")
      try {
        val roomDb = FlujoControlDatabase.getDatabase(appContext)
        val escapedSnapshot = escapeSqlPath(snapshotFile.absolutePath)
        var vacuumSucceeded = false
        try {
          roomDb.openHelper.writableDatabase.execSQL("VACUUM INTO '$escapedSnapshot'")
          vacuumSucceeded = snapshotFile.exists() && snapshotFile.length() > 0L
        } catch (_: Throwable) {
          vacuumSucceeded = false
        }
        if (!vacuumSucceeded) {
          val busy = roomDb.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { c ->
            if (c.moveToFirst()) c.getInt(0) else 1
          }
          if (busy != 0 || !DatabaseKeyManager.isPlaintextSqliteFile(primaryFile)) {
            throw IllegalStateException("No se pudo generar un snapshot consistente en entorno de prueba JVM.")
          }
          primaryFile.copyTo(snapshotFile, overwrite = true)
        }

        val srcVersion: Int
        val srcCounts: Map<String, Int>
        FrameworkSqliteDatabase.openDatabase(
          snapshotFile.absolutePath,
          null,
          FrameworkSqliteDatabase.OPEN_READONLY
        ).use { snapDb ->
          verifyIntegrity { sql -> snapDb.rawQuery(sql, null) }
          srcVersion = snapDb.version
          srcCounts = countTables { sql -> snapDb.rawQuery(sql, null) }
        }

        encryptFileToDebugContainer(snapshotFile, pwdCopy, tempFile)
        if (DatabaseKeyManager.isPlaintextSqliteFile(tempFile)) {
          throw IllegalStateException("La copia exportada quedó en texto plano.")
        }

        // Re-descifrar y verificar integridad, versión y conteos
        decryptDebugContainerToFile(tempFile, pwdCopy, verifyPlainFile)
        FrameworkSqliteDatabase.openDatabase(
          verifyPlainFile.absolutePath,
          null,
          FrameworkSqliteDatabase.OPEN_READONLY
        ).use { verDb ->
          verifyIntegrity { sql -> verDb.rawQuery(sql, null) }
          if (verDb.version != srcVersion) {
            throw IllegalStateException("Versión de esquema distinta en copia exportada.")
          }
          val afterCounts = countTables { sql -> verDb.rawQuery(sql, null) }
          if (afterCounts["accounts"] != srcCounts["accounts"] ||
            afterCounts["movements"] != srcCounts["movements"]
          ) {
            throw IllegalStateException("Conteo de cuentas o movimientos no coincide en la copia exportada.")
          }
        }

        return@withContext EncryptedDbExportResult(
          tempFile = tempFile,
          suggestedFileName = suggestedExportFileName(schemaVersion = srcVersion),
          schemaVersion = srcVersion,
          accountsCount = srcCounts["accounts"] ?: 0,
          movementsCount = srcCounts["movements"] ?: 0
        )
      } finally {
        runCatching { snapshotFile.delete() }
        deleteSqliteSidecars(snapshotFile)
        runCatching { verifyPlainFile.delete() }
        deleteSqliteSidecars(verifyPlainFile)
      }
    } catch (e: Throwable) {
      runCatching { tempFile.delete() }
      deleteSqliteSidecars(tempFile)
      if (e is IllegalArgumentException || e is IllegalStateException) throw e
      throw IllegalStateException(
        "No se pudo exportar la base de datos cifrada: ${e.message ?: e.javaClass.simpleName}",
        e
      )
    } finally {
      pwdCopy.fill('\u0000')
      devicePassphrase?.fill(0)
    }
  }

  /**
   * Valida un archivo `.flujodb` y genera su vista previa SIN tocar la base de datos primaria.
   */
  suspend fun inspectEncryptedDatabaseFile(
    context: Context,
    candidateFile: File,
    password: CharArray
  ): EncryptedDbImportPreview = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    val pwdCopy = password.clone()
    password.fill('\u0000')
    try {
      if (!candidateFile.exists() || candidateFile.length() == 0L) {
        throw IllegalArgumentException("El archivo seleccionado está vacío o no existe.")
      }
      if (pwdCopy.isEmpty()) {
        throw IllegalArgumentException("Ingresa la contraseña del archivo .flujodb.")
      }
      if (DatabaseKeyManager.isPlaintextSqliteFile(candidateFile)) {
        throw IllegalArgumentException(
          "El archivo seleccionado no está cifrado (SQLite plano). Por seguridad solo se importan archivos .flujodb cifrados."
        )
      }

      if (isDebugContainerFile(candidateFile)) {
        check(BuildConfig.DEBUG) {
          "El formato FLUJODB1 está estrictamente restringido a BuildConfig.DEBUG."
        }
        val tempPlain = File(appContext.cacheDir, "inspect_flujodb_${System.nanoTime()}.db")
        try {
          decryptDebugContainerToFile(candidateFile, pwdCopy, tempPlain)
          FrameworkSqliteDatabase.openDatabase(
            tempPlain.absolutePath,
            null,
            FrameworkSqliteDatabase.OPEN_READONLY
          ).use { db ->
            verifyIntegrity { sql -> db.rawQuery(sql, null) }
            return@withContext readPreviewFromQueries(
              tempFilePath = candidateFile.absolutePath,
              schemaVersion = db.version,
              queryFn = { sql -> db.rawQuery(sql, null) }
            )
          }
        } finally {
          runCatching { tempPlain.delete() }
          deleteSqliteSidecars(tempPlain)
        }
      }

      if (!DatabaseKeyManager.isNativeSqlCipherAvailable(appContext)) {
        throw IllegalStateException(
          "SQLCipher nativo no está disponible para abrir este archivo .flujodb. Tu base de datos actual no se modificó."
        )
      }

      var cipherDb: SqlCipherDatabase? = null
      val inspectPwd = pwdCopy.clone()
      try {
        val openedCipherDb = try {
          SqlCipherDatabase.openDatabase(
            candidateFile.absolutePath,
            inspectPwd,
            null,
            SqlCipherDatabase.OPEN_READONLY
          )
        } catch (e: Throwable) {
          throw IllegalArgumentException(
            "Contraseña incorrecta o archivo .flujodb corrupto. Tu base de datos actual no se modificó.",
            e
          )
        }
        cipherDb = openedCipherDb
        verifyIntegrity { sql -> openedCipherDb.rawQuery(sql, null) }
        return@withContext readPreviewFromQueries(
          tempFilePath = candidateFile.absolutePath,
          schemaVersion = openedCipherDb.version,
          queryFn = { sql -> openedCipherDb.rawQuery(sql, null) }
        )
      } finally {
        inspectPwd.fill('\u0000')
        runCatching { cipherDb?.close() }
      }
    } catch (e: Throwable) {
      if (e is IllegalArgumentException || e is IllegalStateException) throw e
      throw IllegalArgumentException(
        "No se pudo validar el archivo .flujodb (${e.message ?: e.javaClass.simpleName}). Tu base de datos actual no se modificó.",
        e
      )
    } finally {
      pwdCopy.fill('\u0000')
    }
  }

  /**
   * 1. Respalda y verifica automáticamente la BD actual (JSON interno) antes de tocar nada.
   * 2. Re-cifra el archivo `.flujodb` validado hacia `RECOVERY_DB_NAME` usando la clave del dispositivo.
   * 3. Si `schemaVersion < CURRENT_VERSION`, migra la copia de recuperación (NUNCA la primaria).
   * 4. Verifica conteos y sumas en recuperación contra `expectedPreview`.
   * 5. Promueve usando `FlujoControlDatabase.promoteRecoveryDatabaseToPrimary(..., previousFileSuffix = "previo")`.
   * 6. Verifica post-promoción y refresca widgets y notificación permanente.
   */
  suspend fun importEncryptedDatabaseAndPromote(
    context: Context,
    candidateFile: File,
    password: CharArray,
    expectedPreview: EncryptedDbImportPreview
  ): EncryptedDbImportResult = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    val pwdCopy = password.clone()
    password.fill('\u0000')
    var devicePassphrase: ByteArray? = null
    val recoveryFile = appContext.getDatabasePath(FlujoControlDatabase.RECOVERY_DB_NAME)
    val tempPlainForDebug = File(appContext.cacheDir, "import_plain_${System.nanoTime()}.db")

    try {
      // Paso 0: Revalidar contraseña, integridad y esquema antes de respaldar o tocar recuperación
      val revalidated = inspectEncryptedDatabaseFile(appContext, candidateFile, pwdCopy.clone())
      if (revalidated.schemaVersion != expectedPreview.schemaVersion ||
        revalidated.accountsCount != expectedPreview.accountsCount ||
        revalidated.movementsCount != expectedPreview.movementsCount
      ) {
        return@withContext EncryptedDbImportResult.Failed(
          "El archivo cambió desde la vista previa. Vuelve a seleccionarlo."
        )
      }

      // Paso A: Respaldo interno automático verificado de la BD actual (tras checkpoint WAL)
      val primaryFile = appContext.getDatabasePath(PreMigrationBackupManager.DB_NAME)
      val backupJsonForPromotion: String? = if (primaryFile.exists() && primaryFile.length() > 0L) {
        try {
          runCatching { checkpointActiveDatabase(appContext) }
          PreMigrationBackupManager.createVerifiedJsonSnapshotOfCurrentDatabase(appContext).second
        } catch (e: Throwable) {
          return@withContext EncryptedDbImportResult.Failed(
            "No se pudo respaldar tu base de datos actual antes de importar. No se modificó ningún dato. (${e.message ?: e.javaClass.simpleName})",
            e
          )
        }
      } else {
        // Sin BD primaria previa, generar marcador JSON mínimo válido para promoteRecoveryDatabaseToPrimary
        "{\"version\":3,\"app\":\"FlujoControl Pro Native\",\"accounts\":[],\"movements\":[]}"
      }

      // Paso B: Re-cifrar hacia RECOVERY_DB_NAME con la clave del dispositivo
      runCatching { recoveryFile.delete() }
      deleteSqliteSidecars(recoveryFile)
      recoveryFile.parentFile?.mkdirs()

      val devPass = DatabaseKeyManager.getOrCreatePassphrase(appContext)
      devicePassphrase = devPass
      if (isDebugContainerFile(candidateFile)) {
        check(BuildConfig.DEBUG) {
          "El formato FLUJODB1 está estrictamente restringido a BuildConfig.DEBUG."
        }
        decryptDebugContainerToFile(candidateFile, pwdCopy, tempPlainForDebug)
        DatabaseKeyManager.sealPlaintextFileToJvmFormatForDebug(tempPlainForDebug, devPass, recoveryFile)
      } else {
        if (!DatabaseKeyManager.isNativeSqlCipherAvailable(appContext)) {
          return@withContext EncryptedDbImportResult.Failed(
            "SQLCipher nativo no está disponible para importar el archivo .flujodb. Tu base de datos actual está intacta."
          )
        }
        var recoveryCipherDb: SqlCipherDatabase? = null
        try {
          val devKeyCopy = devPass.clone()
          val openedRecoveryDb = try {
            SqlCipherDatabase.openOrCreateDatabase(recoveryFile.absolutePath, devKeyCopy, null)
          } finally {
            devKeyCopy.fill(0)
          }
          recoveryCipherDb = openedRecoveryDb
          val escapedImportPath = escapeSqlPath(candidateFile.absolutePath)
          val escapedUserPwd = escapeSqlPassword(pwdCopy)
          openedRecoveryDb.rawExecSQL("ATTACH DATABASE '$escapedImportPath' AS imported KEY '$escapedUserPwd';")
          openedRecoveryDb.rawExecSQL("SELECT sqlcipher_export('main', 'imported');")
          openedRecoveryDb.rawExecSQL("PRAGMA main.user_version = ${expectedPreview.schemaVersion};")
          openedRecoveryDb.rawExecSQL("DETACH DATABASE imported;")
        } catch (e: Throwable) {
          runCatching { recoveryCipherDb?.rawExecSQL("DETACH DATABASE imported;") }
          runCatching { recoveryCipherDb?.close() }
          runCatching { recoveryFile.delete() }
          deleteSqliteSidecars(recoveryFile)
          return@withContext EncryptedDbImportResult.Failed(
            "No se pudo re-cifrar la base de datos importada hacia recuperación. Tu base de datos actual está intacta.",
            e
          )
        } finally {
          runCatching { recoveryCipherDb?.close() }
        }
      }

      // Paso C: Abrir copia de recuperación con Room (migra automáticamente si esquema < 12) y verificar totales
      val recoveryFactory = DatabaseKeyManager.createEncryptedSupportFactory(
        context = appContext,
        dbName = FlujoControlDatabase.RECOVERY_DB_NAME
      )
      val recoveryRoom = Room.databaseBuilder(
        appContext,
        FlujoControlDatabase::class.java,
        FlujoControlDatabase.RECOVERY_DB_NAME
      )
        .openHelperFactory(recoveryFactory)
        .addMigrations(*FlujoControlDatabase.ALL_MIGRATIONS)
        .build()

      try {
        recoveryRoom.openHelper.writableDatabase
        verifyRoomCountsAndSums(recoveryRoom, expectedPreview)
      } catch (e: Throwable) {
        runCatching { recoveryRoom.close() }
        runCatching { recoveryFile.delete() }
        deleteSqliteSidecars(recoveryFile)
        return@withContext EncryptedDbImportResult.Failed(
          "La copia de recuperación no superó la validación de esquema/totales (${e.message ?: e.javaClass.simpleName}). " +
            "Tu base de datos actual está intacta.",
          e
        )
      } finally {
        runCatching { recoveryRoom.close() }
      }

      // Paso D: Promover BD de recuperación a primaria conservando el archivo previo renombrado (_previo_)
      val promotion = FlujoControlDatabase.promoteRecoveryDatabaseToPrimary(
        context = appContext,
        backupJsonToSave = backupJsonForPromotion,
        previousFileSuffix = "previo"
      )

      when (promotion) {
        is FlujoControlDatabase.PromotionResult.Success -> {
          // Paso E: Re-verificar conteos y sumas contra la vista previa + refrescar widgets y notificación.
          // Como la BD primaria YA fue promovida, un fallo de verificación posterior devuelve
          // SuccessWithWarning (nunca Failed) para que la UI avise y recargue los datos importados.
          var actualAccountsCount = expectedPreview.accountsCount
          var actualMovementsCount = expectedPreview.movementsCount
          var postVerifyError: Throwable? = null
          try {
            testPostPromotionVerificationFailureInjector?.invoke()
            verifyRoomCountsAndSums(promotion.database, expectedPreview)
          } catch (e: Throwable) {
            postVerifyError = e
            runCatching {
              val dao = promotion.database.dao()
              actualAccountsCount = dao.getAllAccountsList().size
              actualMovementsCount = dao.getAllMovementsList().size
            }
          }

          runCatching {
            FlujoQuickWidgetProvider.refreshAllWidgets(appContext, refreshNotification = true)
          }
          runCatching {
            QuickAddNotificationManager.refreshIfEnabled(appContext)
          }
          val migratedFrom = if (expectedPreview.schemaVersion < FlujoControlDatabase.CURRENT_VERSION) {
            expectedPreview.schemaVersion
          } else {
            null
          }
          if (postVerifyError != null) {
            val detail = postVerifyError.message ?: postVerifyError.javaClass.simpleName
            val warningMsg =
              "La base de datos sí se importó, pero la verificación posterior no cuadró ($detail). " +
                "Revisa tus cuentas y saldos."
            runCatching {
              AppLogger.w(
                "EncryptedDbPortable",
                "BD importada y promovida con aviso en verificación posterior: $detail (previo=${promotion.corruptedBackupFileName ?: "ninguno"})"
              )
              SecurityAuditLogger.recordEvent(
                "DB_PORTABLE_IMPORT_WARN",
                "BD cifrada importada con advertencia de verificación posterior (cuentas=$actualAccountsCount, movimientos=$actualMovementsCount, previo=${promotion.corruptedBackupFileName ?: "ninguno"})."
              )
            }
            EncryptedDbImportResult.SuccessWithWarning(
              accountsCount = actualAccountsCount,
              movementsCount = actualMovementsCount,
              previousPrimaryBackupName = promotion.corruptedBackupFileName,
              migratedFromVersion = migratedFrom,
              warningMessage = warningMsg
            )
          } else {
            runCatching {
              SecurityAuditLogger.recordEvent(
                "DB_PORTABLE_IMPORT_OK",
                "BD cifrada importada y promovida (cuentas=${expectedPreview.accountsCount}, movimientos=${expectedPreview.movementsCount}, previo=${promotion.corruptedBackupFileName ?: "ninguno"})."
              )
            }
            EncryptedDbImportResult.Success(
              accountsCount = expectedPreview.accountsCount,
              movementsCount = expectedPreview.movementsCount,
              previousPrimaryBackupName = promotion.corruptedBackupFileName,
              migratedFromVersion = migratedFrom
            )
          }
        }
        is FlujoControlDatabase.PromotionResult.RecoveredOnly -> {
          EncryptedDbImportResult.Failed(promotion.reason)
        }
        is FlujoControlDatabase.PromotionResult.Failed -> {
          EncryptedDbImportResult.Failed(promotion.reason, promotion.cause)
        }
      }
    } catch (e: Throwable) {
      EncryptedDbImportResult.Failed(
        "Error al importar la base de datos cifrada: ${e.message ?: e.javaClass.simpleName}",
        e
      )
    } finally {
      pwdCopy.fill('\u0000')
      devicePassphrase?.fill(0)
      runCatching { tempPlainForDebug.delete() }
      deleteSqliteSidecars(tempPlainForDebug)
    }
  }

  private suspend fun verifyRoomCountsAndSums(
    db: FlujoControlDatabase,
    expected: EncryptedDbImportPreview
  ) {
    val dao = db.dao()
    val accounts = dao.getAllAccountsList()
    val movements = dao.getAllMovementsList()
    if (accounts.size != expected.accountsCount) {
      throw IllegalStateException(
        "Conteo de cuentas distinto tras importar (esperado=${expected.accountsCount}, actual=${accounts.size})."
      )
    }
    if (movements.size != expected.movementsCount) {
      throw IllegalStateException(
        "Conteo de movimientos distinto tras importar (esperado=${expected.movementsCount}, actual=${movements.size})."
      )
    }
    val actualLiquid = accounts
      .filter { it.status == "ACTIVE" && (it.type == "DEBIT" || it.type == "CASH") }
      .sumOf { it.balanceCents }
    val actualDebt = accounts
      .filter { it.status == "ACTIVE" && it.isDebtType && it.balanceCents > 0L }
      .sumOf { it.balanceCents }
    val actualMovSum = movements.sumOf { it.amountCents }
    if (actualLiquid != expected.liquidBalanceCents ||
      actualDebt != expected.debtBalanceCents ||
      actualMovSum != expected.movementsSumCents
    ) {
      throw IllegalStateException(
        "Los totales importados no cuadran al centavo con la vista previa."
      )
    }
  }
}
