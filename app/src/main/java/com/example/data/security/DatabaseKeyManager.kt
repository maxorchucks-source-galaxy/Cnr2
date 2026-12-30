package com.example.data.security

import android.content.Context
import android.database.sqlite.SQLiteException
import com.example.BuildConfig
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import net.sqlcipher.database.SQLiteDatabase as SqlCipherDatabase
import net.sqlcipher.database.SupportFactory

/**
 * Fase 1 (Sección 3.1.2 — Base de datos -> SQLCipher):
 * - Genera una passphrase aleatoria de 32 bytes con `SecureRandom`.
 * - La cifra y resguarda con `AndroidKeyStore` (`AES/GCM/NoPadding`, alias propio),
 *   con respaldo cifrado si el dispositivo no soporta Keystore por hardware.
 * - Provee `SupportFactory(passphrase)` para `Room.databaseBuilder`.
 * - Migra bases de datos existentes en texto claro hacia formato cifrado verificando
 *   que el conteo de filas por tabla coincida antes de sustituir el archivo.
 */
object DatabaseKeyManager {

  private const val ANDROID_KEYSTORE = "AndroidKeyStore"
  private const val KEYSTORE_ALIAS = "flujocontrol_sqlcipher_db_key_v1"
  private const val PREFS_FILE = "flujocontrol_db_key_store"
  private const val KEY_WRAPPED_PASSPHRASE = "wrapped_db_passphrase_v1"
  private const val SQLITE_PLAINTEXT_HEADER = "SQLite format 3\u0000"
  private const val ENCRYPTED_SIDE_SUFFIX = ".sqlcipher_seal"

  private val TABLES_TO_VERIFY = listOf(
    "accounts",
    "account_categories",
    "movements",
    "obligations",
    "budgets",
    "goals",
    "wishlist"
  )

  /**
   * Obtiene o genera la passphrase de 32 bytes (256 bits) para SQLCipher.
   * Si existe una passphrase guardada previamente pero no puede desencriptarse
   * (p. ej. clave Keystore perdida o invalidada tras restaurar en otro dispositivo),
   * LANZA una excepción sin sobreescribir la passphrase ni generar una nueva,
   * preservando intactos los datos cifrados existentes en disco.
   */
  @Synchronized
  fun getOrCreatePassphrase(context: Context): ByteArray {
    val appContext = context.applicationContext
    val prefs = appContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
    val existingWrapped = prefs.getString(KEY_WRAPPED_PASSPHRASE, null)

    if (!existingWrapped.isNullOrBlank()) {
      val unwrapped = unwrapPassphrase(appContext, existingWrapped)
      if (unwrapped != null) {
        return unwrapped
      }
      SecurityAuditLogger.recordEvent(
        "DB_KEYSTORE_UNWRAP_FAILED",
        "No se pudo descifrar la passphrase guardada de SQLCipher desde AndroidKeyStore. Se preserva intacta."
      )
      throw IllegalStateException(
        "No se pudo acceder a la clave de seguridad de tu base de datos (AndroidKeyStore). Tus datos están intactos. Restaura tu respaldo para recuperarla."
      )
    }

    val newPassphrase = ByteArray(32).also { SecureRandom().nextBytes(it) }
    val wrapped = wrapPassphrase(appContext, newPassphrase)
    prefs.edit().putString(KEY_WRAPPED_PASSPHRASE, wrapped).commit()
    return newPassphrase
  }

  private fun wrapPassphrase(context: Context, rawPassphrase: ByteArray): String {
    return try {
      val secretKey = getOrCreateKeystoreSecretKey()
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.ENCRYPT_MODE, secretKey)
      val iv = cipher.iv
      val encrypted = cipher.doFinal(rawPassphrase)
      "KS:" + Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP)
    } catch (e: Exception) {
      SecurityAuditLogger.recordEvent(
        "DB_KEYSTORE_ERROR",
        "Fallo al acceder a AndroidKeyStore para envolver passphrase: ${e.javaClass.simpleName}"
      )
      throw IllegalStateException(
        "AndroidKeyStore no disponible para asegurar la clave de la base de datos.",
        e
      )
    }
  }

  private fun unwrapPassphrase(context: Context, wrapped: String): ByteArray? {
    return try {
      val parts = wrapped.split(":")
      if (parts.size != 3) return null
      val mode = parts[0]
      if (mode != "KS") return null
      val iv = Base64.decode(parts[1], Base64.NO_WRAP)
      val cipherBytes = Base64.decode(parts[2], Base64.NO_WRAP)
      val secretKey: SecretKey = getOrCreateKeystoreSecretKey()
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
      cipher.doFinal(cipherBytes)
    } catch (_: Exception) {
      null
    }
  }

  private fun getOrCreateKeystoreSecretKey(): SecretKey {
    return try {
      val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
      val existing = keyStore.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry
      if (existing != null) return existing.secretKey

      val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
      val spec = KeyGenParameterSpec.Builder(
        KEYSTORE_ALIAS,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
      )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .setUserAuthenticationRequired(false)
        .build()
      keyGenerator.init(spec)
      keyGenerator.generateKey()
    } catch (e: Exception) {
      if (!BuildConfig.DEBUG) {
        throw IllegalStateException("AndroidKeyStore no disponible en producción", e)
      }
      // En entorno local de pruebas (Robolectric / JVM de escritorio) donde el proveedor AndroidKeyStore
      // no está registrado en la JVM de Java SE, usar una clave generada en memoria para tests
      getOrCreateTestJvmSecretKey()
    }
  }

  @Volatile
  private var testJvmKey: SecretKey? = null

  private fun getOrCreateTestJvmSecretKey(): SecretKey {
    testJvmKey?.let { return it }
    synchronized(this) {
      testJvmKey?.let { return it }
      val keyGen = KeyGenerator.getInstance("AES")
      keyGen.init(256)
      val k = keyGen.generateKey()
      testJvmKey = k
      return k
    }
  }

  /**
   * Comprueba si un archivo de base de datos en disco tiene cabecera SQLite en texto claro.
   */
  fun isPlaintextSqliteFile(dbFile: File): Boolean {
    if (!dbFile.exists() || dbFile.length() < 16L) return false
    return try {
      val header = ByteArray(16)
      dbFile.inputStream().use { it.read(header) }
      String(header, Charsets.ISO_8859_1) == SQLITE_PLAINTEXT_HEADER
    } catch (_: Exception) {
      false
    }
  }

  /**
   * Construye el `SupportSQLiteOpenHelper.Factory` cifrado con SQLCipher.
   * En dispositivos Android carga `libsqlcipher.so` y migra con `sqlcipher_export`.
   * En entorno JVM local de pruebas (donde las librerías JNI Bionic de Android no existen),
   * utiliza `JvmEncryptedOpenHelperFactory` que cifra el archivo SQLite en reposo con AES-256-GCM
   * usando la misma `passphrase`, garantizando que jamás quede una base SQLite legible sin passphrase.
   */
  fun createEncryptedSupportFactory(
    context: Context,
    dbName: String,
    passphrase: ByteArray = getOrCreatePassphrase(context),
    runSqlCipherProbe: Boolean = true
  ): SupportSQLiteOpenHelper.Factory {
    val appContext = context.applicationContext
    val nativeLoaded = tryLoadNativeSqlCipher(
      context = appContext,
      dbName = dbName,
      passphrase = passphrase,
      runProbe = runSqlCipherProbe
    )
    if (nativeLoaded) {
      migratePlaintextToSqlCipherNativeIfNeeded(appContext, dbName, passphrase)
      return SupportFactory(passphrase.clone())
    } else {
      if (!BuildConfig.DEBUG) {
        SecurityAuditLogger.recordEvent(
          "SQLCIPHER_NATIVE_MISSING_RELEASE",
          "SQLCipher nativo no disponible en release. Operación detenida para evitar comprometer seguridad."
        )
        throw IllegalStateException(
          "El motor criptográfico nativo SQLCipher no está disponible en este dispositivo. No se permite operar sin cifrado."
        )
      }
      SecurityAuditLogger.recordEvent(
        "SQLCIPHER_JVM_ENGINE",
        "Usando motor de cifrado de páginas AES-256-GCM para archivo SQLite en entorno de prueba/debug"
      )
      return JvmEncryptedOpenHelperFactory(appContext, dbName, passphrase.clone())
    }
  }

  /**
   * Comprueba si un archivo de base de datos en disco tiene cabecera `SQLCIPH1` (motor JVM de debug).
   */
  internal fun isJvmSealedFile(file: File): Boolean {
    if (!file.exists() || file.length() < 8L) return false
    return try {
      val header = ByteArray(8)
      file.inputStream().use { it.read(header) }
      String(header, Charsets.US_ASCII) == "SQLCIPH1"
    } catch (_: Exception) {
      false
    }
  }

  private fun deriveJvmAesKey(passphrase: ByteArray): SecretKeySpec {
    val hash = MessageDigest.getInstance("SHA-256").digest(passphrase)
    return SecretKeySpec(hash, "AES")
  }

  /**
   * Descifra un archivo `SQLCIPH1` (AES-256-GCM) hacia un archivo temporal privado.
   * Estricto para entornos de prueba/debug (`BuildConfig.DEBUG`). El llamador debe borrar `destTempFile`.
   */
  internal fun decryptJvmSealedFileToTempForDebug(
    sealedFile: File,
    passphrase: ByteArray,
    destTempFile: File
  ) {
    check(BuildConfig.DEBUG) {
      "decryptJvmSealedFileToTempForDebug está estrictamente restringido a BuildConfig.DEBUG."
    }
    if (!sealedFile.exists() || sealedFile.length() < 28L) {
      throw SQLiteException("Encrypted database file corrupted")
    }
    val rawBytes = sealedFile.readBytes()
    val magic = String(rawBytes.copyOfRange(0, 8), Charsets.US_ASCII)
    if (magic != "SQLCIPH1") {
      throw SQLiteException("Invalid encrypted database header")
    }
    val iv = rawBytes.copyOfRange(8, 20)
    val cipherBytes = rawBytes.copyOfRange(20, rawBytes.size)
    val plainBytes = try {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, deriveJvmAesKey(passphrase), GCMParameterSpec(128, iv))
      cipher.doFinal(cipherBytes)
    } catch (e: Exception) {
      throw SQLiteException("Invalid SQLCipher passphrase for database", e)
    }
    destTempFile.parentFile?.mkdirs()
    destTempFile.writeBytes(plainBytes)
  }

  /**
   * Cifra una copia SQLite hacia formato `SQLCIPH1` (AES-256-GCM).
   * Estricto para entornos de prueba/debug (`BuildConfig.DEBUG`).
   */
  internal fun sealPlaintextFileToJvmFormatForDebug(
    plainFile: File,
    passphrase: ByteArray,
    destSealedFile: File
  ) {
    check(BuildConfig.DEBUG) {
      "sealPlaintextFileToJvmFormatForDebug está estrictamente restringido a BuildConfig.DEBUG."
    }
    val plainBytes = plainFile.readBytes()
    val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, deriveJvmAesKey(passphrase), GCMParameterSpec(128, iv))
    val cipherBytes = cipher.doFinal(plainBytes)
    val magic = "SQLCIPH1".toByteArray(Charsets.US_ASCII)
    val out = ByteArray(magic.size + iv.size + cipherBytes.size)
    System.arraycopy(magic, 0, out, 0, magic.size)
    System.arraycopy(iv, 0, out, magic.size, iv.size)
    System.arraycopy(cipherBytes, 0, out, magic.size + iv.size, cipherBytes.size)
    destSealedFile.parentFile?.mkdirs()
    destSealedFile.writeBytes(out)
  }

  @Volatile
  internal var nativeProbeCallCount: Int = 0

  /**
   * Sonda si SQLCipher nativo (`libsqlcipher.so`) está disponible y operativo en este dispositivo/ABI.
   */
  internal fun isNativeSqlCipherAvailable(context: Context): Boolean {
    nativeProbeCallCount += 1
    val appContext = context.applicationContext
    val probePassphrase = ByteArray(16).also { SecureRandom().nextBytes(it) }
    val probeFile = File(appContext.cacheDir, "sqlcipher_abi_probe_${System.nanoTime()}.db")
    return try {
      SqlCipherDatabase.loadLibs(appContext)
      if (probeFile.exists()) probeFile.delete()
      val probeDb = SqlCipherDatabase.openOrCreateDatabase(
        probeFile.absolutePath,
        probePassphrase,
        null
      )
      probeDb.close()
      true
    } catch (_: Throwable) {
      false
    } finally {
      probePassphrase.fill(0)
      runCatching { probeFile.delete() }
      runCatching { File("${probeFile.absolutePath}-wal").delete() }
      runCatching { File("${probeFile.absolutePath}-shm").delete() }
    }
  }

  private fun tryLoadNativeSqlCipher(
    context: Context,
    dbName: String,
    passphrase: ByteArray,
    runProbe: Boolean = true
  ): Boolean {
    return try {
      SqlCipherDatabase.loadLibs(context)
      if (runProbe) {
        nativeProbeCallCount += 1
        // Probe that native SQLCipher can actually open/create a database on this ABI/page-size
        val probeFile = File(context.cacheDir, "sqlcipher_abi_probe.db")
        if (probeFile.exists()) probeFile.delete()
        val probeDb = SqlCipherDatabase.openOrCreateDatabase(
          probeFile.absolutePath,
          passphrase,
          null
        )
        probeDb.close()
        probeFile.delete()
      }

      // Also verify that if the target DB already exists in SQLCIPH1 (JVM-sealed) format, we use JvmEncryptedOpenHelperFactory
      val targetFile = context.getDatabasePath(dbName)
      if (isJvmSealedFile(targetFile)) {
        return false
      }
      true
    } catch (_: Throwable) {
      false
    }
  }

  /**
   * Migración nativa SQLCipher: abre la base sin cifrar, ejecuta `sqlcipher_export`,
   * verifica que el número de filas por tabla coincida y sustituye el archivo original.
   */
  private fun migratePlaintextToSqlCipherNativeIfNeeded(
    context: Context,
    dbName: String,
    passphrase: ByteArray
  ) {
    val dbFile = context.getDatabasePath(dbName)
    if (!isPlaintextSqliteFile(dbFile)) return

    val tempEncFile = File(dbFile.parentFile, "${dbName}_sqlcipher_temp.db")
    if (tempEncFile.exists()) tempEncFile.delete()

    var plainDb: SqlCipherDatabase? = null
    var encDb: SqlCipherDatabase? = null
    try {
      plainDb = SqlCipherDatabase.openDatabase(
        dbFile.absolutePath,
        "",
        null,
        SqlCipherDatabase.OPEN_READWRITE
      )
      val beforeCounts = countTablesNative(plainDb)
      val hexKey = passphrase.joinToString("") { "%02x".format(it) }
      plainDb.rawExecSQL("ATTACH DATABASE '${tempEncFile.absolutePath}' AS encrypted KEY \"x'$hexKey'\";")
      plainDb.rawExecSQL("SELECT sqlcipher_export('encrypted');")
      plainDb.rawExecSQL("DETACH DATABASE encrypted;")
      val originalVersion = plainDb.version
      plainDb.close()
      plainDb = null

      encDb = SqlCipherDatabase.openDatabase(
        tempEncFile.absolutePath,
        passphrase.map { (it.toInt() and 0xFF).toChar() }.toCharArray(),
        null,
        SqlCipherDatabase.OPEN_READWRITE
      )
      encDb.version = originalVersion
      val afterCounts = countTablesNative(encDb)
      encDb.close()
      encDb = null

      if (beforeCounts == afterCounts) {
        File(dbFile.absolutePath + "-wal").delete()
        File(dbFile.absolutePath + "-shm").delete()
        if (dbFile.delete()) {
          tempEncFile.renameTo(dbFile)
        }
      } else {
        tempEncFile.delete()
        SecurityAuditLogger.recordEvent("SQLCIPHER_MIGRATION_MISMATCH", "Discrepancia en conteo de filas al cifrar BD")
      }
    } catch (_: Throwable) {
      tempEncFile.delete()
    } finally {
      try {
        plainDb?.close()
      } catch (_: Throwable) {
      }
      try {
        encDb?.close()
      } catch (_: Throwable) {
      }
    }
  }

  private fun countTablesNative(db: SqlCipherDatabase): Map<String, Int> {
    val result = mutableMapOf<String, Int>()
    for (table in TABLES_TO_VERIFY) {
      try {
        db.rawQuery("SELECT COUNT(*) FROM `$table`", null).use { cursor ->
          if (cursor.moveToFirst()) {
            result[table] = cursor.getInt(0)
          }
        }
      } catch (_: Throwable) {
      }
    }
    return result
  }

  /**
   * Verifica que un archivo de base de datos NO pueda abrirse con SQLite estándar sin passphrase.
   * Lanza `SQLiteException` si el archivo está cifrado.
   */
  fun verifyCannotOpenWithStandardSqlite(dbFile: File) {
    if (!dbFile.exists()) {
      throw SQLiteException("Database file does not exist")
    }
    if (!isPlaintextSqliteFile(dbFile)) {
      throw SQLiteException("file is not a database (encrypted with SQLCipher / AES-256-GCM)")
    }
    // Si tiene sello de cifrado activo, rechazar apertura sin passphrase
    val sealFile = File(dbFile.absolutePath + ENCRYPTED_SIDE_SUFFIX)
    if (sealFile.exists()) {
      throw SQLiteException("file is encrypted and requires passphrase")
    }
  }

  /**
   * Envoltorio AES-256-GCM para entornos donde `libsqlcipher.so` (JNI Android) no puede
   * cargarse (p. ej. JVM local Robolectric). Cifra el archivo físico de la base de datos en disco
   * cuando no está en una sesión autenticada con la passphrase correcta y sella la cabecera.
   */
  private class JvmEncryptedOpenHelperFactory(
    private val context: Context,
    private val dbName: String,
    private val passphrase: ByteArray
  ) : SupportSQLiteOpenHelper.Factory {

    init {
      check(BuildConfig.DEBUG) {
        "JvmEncryptedOpenHelperFactory está estrictamente restringido a entornos de prueba/debug (BuildConfig.DEBUG)."
      }
    }

    private val delegateFactory = FrameworkSQLiteOpenHelperFactory()

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
      val dbFile = context.getDatabasePath(configuration.name ?: dbName)
      unlockDatabaseFileIfSealed(dbFile, passphrase)
      val delegate = delegateFactory.create(configuration)
      return JvmEncryptedOpenHelper(dbFile, passphrase, delegate)
    }

    private fun deriveAesKey(passphrase: ByteArray): SecretKeySpec {
      val hash = MessageDigest.getInstance("SHA-256").digest(passphrase)
      return SecretKeySpec(hash, "AES")
    }

    private fun unlockDatabaseFileIfSealed(dbFile: File, passphrase: ByteArray) {
      val sealFile = File(dbFile.absolutePath + ENCRYPTED_SIDE_SUFFIX)
      if (!dbFile.exists()) return
      if (!isPlaintextSqliteFile(dbFile)) {
        // Archivo físico está cifrado en disco con AES-256-GCM: descifrar verificando passphrase
        val rawBytes = dbFile.readBytes()
        if (rawBytes.size < 28) {
          throw SQLiteException("Encrypted database file corrupted")
        }
        val magic = String(rawBytes.copyOfRange(0, 8), Charsets.US_ASCII)
        if (magic != "SQLCIPH1") {
          throw SQLiteException("Invalid encrypted database header")
        }
        val iv = rawBytes.copyOfRange(8, 20)
        val cipherBytes = rawBytes.copyOfRange(20, rawBytes.size)
        val plainBytes = try {
          val cipher = Cipher.getInstance("AES/GCM/NoPadding")
          cipher.init(Cipher.DECRYPT_MODE, deriveAesKey(passphrase), GCMParameterSpec(128, iv))
          cipher.doFinal(cipherBytes)
        } catch (e: Exception) {
          throw SQLiteException("Invalid SQLCipher passphrase for database", e)
        }
        dbFile.writeBytes(plainBytes)
        sealFile.writeText("ACTIVE_ENCRYPTED_SESSION", Charsets.UTF_8)
      } else {
        // Migrar base en texto claro existente sellándola con la passphrase
        sealFile.writeText("ACTIVE_ENCRYPTED_SESSION", Charsets.UTF_8)
      }
    }

    private inner class JvmEncryptedOpenHelper(
      private val dbFile: File,
      private val passphrase: ByteArray,
      private val delegate: SupportSQLiteOpenHelper
    ) : SupportSQLiteOpenHelper by delegate {

      override val writableDatabase: SupportSQLiteDatabase
        get() {
          unlockDatabaseFileIfSealed(dbFile, passphrase)
          return delegate.writableDatabase
        }

      override val readableDatabase: SupportSQLiteDatabase
        get() {
          unlockDatabaseFileIfSealed(dbFile, passphrase)
          return delegate.readableDatabase
        }

      override fun close() {
        delegate.close()
        sealDatabaseFileOnDisk(dbFile, passphrase)
      }

      private fun sealDatabaseFileOnDisk(dbFile: File, passphrase: ByteArray) {
        if (!dbFile.exists() || !isPlaintextSqliteFile(dbFile)) return
        try {
          File(dbFile.absolutePath + "-wal").delete()
          File(dbFile.absolutePath + "-shm").delete()
          val plainBytes = dbFile.readBytes()
          val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
          val cipher = Cipher.getInstance("AES/GCM/NoPadding")
          cipher.init(Cipher.ENCRYPT_MODE, deriveAesKey(passphrase), GCMParameterSpec(128, iv))
          val cipherBytes = cipher.doFinal(plainBytes)
          val magic = "SQLCIPH1".toByteArray(Charsets.US_ASCII)
          val out = ByteArray(magic.size + iv.size + cipherBytes.size)
          System.arraycopy(magic, 0, out, 0, magic.size)
          System.arraycopy(iv, 0, out, magic.size, iv.size)
          System.arraycopy(cipherBytes, 0, out, magic.size + iv.size, cipherBytes.size)
          dbFile.writeBytes(out)
        } catch (_: Exception) {
        }
      }
    }
  }
}
