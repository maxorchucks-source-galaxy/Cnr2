package com.example.data.security

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.Immutable
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.ReminderNotificationWorker
import com.example.domain.AiProvider
import com.example.domain.FinancialEnums
import com.example.viewmodel.MainViewModel
import java.io.File
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class ProviderKeyStatus(
  val provider: String,
  val hasKey: Boolean = false,
  val last4: String = "",
  val savedAtDate: String = "",
  val savedAtMillis: Long = 0L,
  val isOlderThan180Days: Boolean = false,
  val hasConsent: Boolean = false
)

private interface VaultStorage {
  fun getString(key: String, default: String = ""): String
  fun putString(key: String, value: String)
  fun getLong(key: String, default: Long = 0L): Long
  fun putLong(key: String, value: Long)
  fun getBoolean(key: String, default: Boolean = false): Boolean
  fun putBoolean(key: String, value: Boolean)
  fun remove(key: String)
}

private class SharedPrefsVaultStorage(private val prefs: SharedPreferences) : VaultStorage {
  override fun getString(key: String, default: String): String = prefs.getString(key, default) ?: default
  override fun putString(key: String, value: String) {
    prefs.edit().putString(key, value).commit()
  }
  override fun getLong(key: String, default: Long): Long = prefs.getLong(key, default)
  override fun putLong(key: String, value: Long) {
    prefs.edit().putLong(key, value).commit()
  }
  override fun getBoolean(key: String, default: Boolean): Boolean = prefs.getBoolean(key, default)
  override fun putBoolean(key: String, value: Boolean) {
    prefs.edit().putBoolean(key, value).commit()
  }
  override fun remove(key: String) {
    prefs.edit().remove(key).commit()
  }
}

/**
 * Bóveda AES-256-GCM que cifra cada clave y cada valor antes de guardar en disco,
 * garantizando que jamás exista una API key en texto claro en el directorio shared_prefs.
 */
private class SoftwareAesGcmVaultStorage(
  context: Context,
  prefsFileName: String
) : VaultStorage {
  private val backingPrefs = context.getSharedPreferences(prefsFileName, Context.MODE_PRIVATE)
  init {
    check(com.example.BuildConfig.DEBUG) {
      "SoftwareAesGcmVaultStorage sólo está permitido en entornos de depuración/pruebas (DEBUG)"
    }
  }

  companion object {
    @Volatile
    private var testEphemeralKey: SecretKey? = null

    private fun getOrCreateSoftwareKey(): SecretKey {
      testEphemeralKey?.let { return it }
      synchronized(this) {
        testEphemeralKey?.let { return it }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val key = SecretKeySpec(bytes, "AES")
        testEphemeralKey = key
        return key
      }
    }
  }

  private val secretKey: SecretKey = getOrCreateSoftwareKey()

  private fun obfKey(rawKey: String): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
      .digest(rawKey.toByteArray(Charsets.UTF_8))
    return "k_" + Base64.encodeToString(digest, Base64.NO_WRAP or Base64.URL_SAFE).take(24)
  }

  private fun encrypt(plainText: String): String {
    val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
    val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
    val combined = ByteArray(iv.size + cipherBytes.size)
    System.arraycopy(iv, 0, combined, 0, iv.size)
    System.arraycopy(cipherBytes, 0, combined, iv.size, cipherBytes.size)
    return Base64.encodeToString(combined, Base64.NO_WRAP)
  }

  private fun decrypt(encoded: String): String? {
    return try {
      val combined = Base64.decode(encoded, Base64.NO_WRAP)
      if (combined.size < 13) return null
      val iv = combined.copyOfRange(0, 12)
      val cipherBytes = combined.copyOfRange(12, combined.size)
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
      String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    } catch (_: Exception) {
      null
    }
  }

  override fun getString(key: String, default: String): String {
    val enc = backingPrefs.getString(obfKey(key), null) ?: return default
    return decrypt(enc) ?: default
  }

  override fun putString(key: String, value: String) {
    backingPrefs.edit().putString(obfKey(key), encrypt(value)).commit()
  }

  override fun getLong(key: String, default: Long): Long {
    return getString(key, "").toLongOrNull() ?: default
  }

  override fun putLong(key: String, value: Long) {
    putString(key, value.toString())
  }

  override fun getBoolean(key: String, default: Boolean): Boolean {
    val s = getString(key, "")
    return if (s.isEmpty()) default else s.toBooleanStrictOrNull() ?: default
  }

  override fun putBoolean(key: String, value: Boolean) {
    putString(key, value.toString())
  }

  override fun remove(key: String) {
    backingPrefs.edit().remove(obfKey(key)).commit()
  }
}

/**
 * Fase 1 (Secciones 3.1.1, 3.1.3, 3.1.4 y 3.1.5):
 * Único punto de lectura y escritura de claves de proveedores de IA y preferencias sensibles.
 */
class AiCredentialsRepository(context: Context) {

  private val appContext = context.applicationContext
  private val encryptedVault: VaultStorage = createVaultStorage(appContext)

  init {
    migrateLegacyPlaintextPrefsIfPresent()
  }

  private fun createVaultStorage(context: Context): VaultStorage {
    return try {
      val spec = KeyGenParameterSpec.Builder(
        MasterKey.DEFAULT_MASTER_KEY_ALIAS,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
      )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .setUserAuthenticationRequired(false)
        .build()

      val masterKey = MasterKey.Builder(context)
        .setKeyGenParameterSpec(spec)
        .build()

      val prefs = EncryptedSharedPreferences.create(
        context,
        ENCRYPTED_PREFS_FILE,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
      )
      SharedPrefsVaultStorage(prefs)
    } catch (e: Exception) {
      if (!com.example.BuildConfig.DEBUG) {
        SecurityAuditLogger.recordEvent(
          "VAULT_KEYSTORE_UNAVAILABLE_RELEASE",
          "AndroidKeyStore no disponible para la bóveda de credenciales: ${e.javaClass.simpleName}"
        )
        throw IllegalStateException(
          "AndroidKeyStore no está disponible en este dispositivo para asegurar credenciales de IA.",
          e
        )
      }
      SecurityAuditLogger.recordEvent(
        "KEYSTORE_FALLBACK_TEST",
        "Usando bóveda AES-256-GCM efímera de prueba en entorno DEBUG"
      )
      SoftwareAesGcmVaultStorage(context, ENCRYPTED_PREFS_FILE)
    }
  }

  /**
   * Migra cualquier clave o ajuste del archivo antiguo en texto claro (`flujocontrol_secure_prefs`),
   * limpia su contenido, sobrescribe el XML físico y lo borra definitivamente.
   */
  fun migrateLegacyPlaintextPrefsIfPresent() {
    try {
      val sharedPrefsDir = File(appContext.applicationInfo.dataDir, "shared_prefs")
      val legacyXmlFile = File(sharedPrefsDir, "$LEGACY_PLAIN_PREFS_FILE.xml")
      val legacyPrefs = appContext.getSharedPreferences(LEGACY_PLAIN_PREFS_FILE, Context.MODE_PRIVATE)
      val allEntries = legacyPrefs.all

      if (allEntries.isNotEmpty()) {
        val now = System.currentTimeMillis()
        PROVIDER_KEY_MAP.forEach { (provider, legacyKeyName) ->
          val rawKey = (allEntries[legacyKeyName] as? String)?.trim().orEmpty()
          if (rawKey.isNotEmpty() && readKeyInternal(provider).isEmpty()) {
            writeKeyInternal(provider, rawKey, now)
          }
        }

        (allEntries["user_name"] as? String)?.takeIf { it.isNotBlank() }?.let {
          encryptedVault.putString(KEY_USER_NAME, it)
        }
        (allEntries["ai_provider"] as? String)?.takeIf { it.isNotBlank() }?.let {
          encryptedVault.putString(KEY_PROVIDER, it)
        }
        (allEntries["gemini_model"] as? String)?.takeIf { it.isNotBlank() }?.let {
          encryptedVault.putString(KEY_MODEL, FinancialEnums.sanitizeAiModel(it))
        }
        (allEntries["financial_priority"] as? String)?.takeIf { it.isNotBlank() }?.let {
          encryptedVault.putString(KEY_PRIORITY, it)
        }
        (allEntries["personal_context"] as? String)?.let {
          encryptedVault.putString(KEY_PERSONAL_CONTEXT, it)
        }

        legacyPrefs.edit().clear().commit()
      }

      if (legacyXmlFile.exists()) {
        val length = legacyXmlFile.length().coerceIn(64L, 16_384L).toInt()
        val zeroBytes = ByteArray(length)
        legacyXmlFile.writeBytes(zeroBytes)
        legacyXmlFile.delete()
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        appContext.deleteSharedPreferences(LEGACY_PLAIN_PREFS_FILE)
      }
      if (legacyXmlFile.exists()) {
        legacyXmlFile.delete()
      }
      val backupXml = File(sharedPrefsDir, "$LEGACY_PLAIN_PREFS_FILE.xml.bak")
      if (backupXml.exists()) {
        backupXml.delete()
      }
    } catch (_: Exception) {
      SecurityAuditLogger.recordEvent("MIGRATION_WARN", "Advertencia al limpiar preferencias antiguas")
    }
  }

  private fun readKeyInternal(provider: String): String {
    val norm = normalizeProvider(provider)
    return encryptedVault.getString("vault_key_$norm", "").trim()
  }

  private fun writeKeyInternal(provider: String, rawKey: String, timestampMs: Long = System.currentTimeMillis()) {
    val norm = normalizeProvider(provider)
    val clean = rawKey.trim()
    if (clean.isEmpty()) {
      encryptedVault.remove("vault_key_$norm")
      encryptedVault.remove("vault_key_ts_$norm")
    } else {
      encryptedVault.putString("vault_key_$norm", clean)
      encryptedVault.putLong("vault_key_ts_$norm", timestampMs)
    }
  }

  fun getApiKey(provider: String): String = readKeyInternal(provider)

  fun readProviderApiKeyChars(provider: AiProvider): CharArray? {
    val key = readKeyInternal(provider.name)
    return if (key.isEmpty()) null else key.toCharArray()
  }

  fun getMaskedKeyPreview(provider: AiProvider): String {
    val status = getProviderStatus(provider.name)
    return if (status.hasKey) "••••${status.last4}" else ""
  }

  fun isKeyOlderThan180Days(
    provider: AiProvider,
    nowMillis: Long = System.currentTimeMillis()
  ): Boolean {
    return getProviderStatus(provider.name, nowMillis).isOlderThan180Days
  }

  fun deleteProviderKey(provider: AiProvider) {
    deleteApiKey(provider.name)
  }

  fun saveApiKey(provider: String, rawKey: String, savedAtMillis: Long = System.currentTimeMillis()) {
    val clean = rawKey.trim()
    if (clean.isNotEmpty()) {
      writeKeyInternal(provider, clean, savedAtMillis)
      SecurityAuditLogger.recordEvent("KEY_SAVED", "Clave cifrada actualizada para proveedor ${normalizeProvider(provider)}")
    }
  }

  fun deleteApiKey(provider: String) {
    writeKeyInternal(provider, "", 0L)
    SecurityAuditLogger.recordEvent("KEY_DELETED", "Clave eliminada para ${normalizeProvider(provider)}")
  }

  fun clearAllApiKeys() {
    FinancialEnums.ALLOWED_AI_PROVIDERS.forEach { prov ->
      writeKeyInternal(prov, "", 0L)
    }
    SecurityAuditLogger.recordEvent("ALL_KEYS_CLEARED", "Todas las claves de IA fueron eliminadas de la bóveda cifrada")
  }

  suspend fun getKeyForProvider(provider: String): String = withContext(Dispatchers.IO) {
    readKeyInternal(provider)
  }

  suspend fun saveKeyForProvider(provider: String, rawKey: String) = withContext(Dispatchers.IO) {
    saveApiKey(provider, rawKey)
  }

  suspend fun rotateKeyForProvider(provider: String, newKey: String) = withContext(Dispatchers.IO) {
    val clean = newKey.trim()
    writeKeyInternal(provider, clean, System.currentTimeMillis())
    SecurityAuditLogger.recordEvent("KEY_ROTATED", "Rotación de clave ejecutada para ${normalizeProvider(provider)}")
  }

  suspend fun clearKeyForProvider(provider: String) = withContext(Dispatchers.IO) {
    deleteApiKey(provider)
  }

  suspend fun clearAllKeys() = withContext(Dispatchers.IO) {
    clearAllApiKeys()
  }

  fun getProviderStatus(provider: String, nowMillis: Long = System.currentTimeMillis()): ProviderKeyStatus {
    val norm = normalizeProvider(provider)
    val key = readKeyInternal(norm)
    val hasKey = key.isNotEmpty()
    val last4 = if (key.length >= 4) key.takeLast(4) else if (hasKey) "••••" else ""
    val savedAtMs = encryptedVault.getLong("vault_key_ts_$norm", 0L)
    val savedDateStr = if (hasKey && savedAtMs > 0L) {
      SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(savedAtMs))
    } else {
      ""
    }
    val ageDays = if (hasKey && savedAtMs > 0L) {
      ((nowMillis - savedAtMs) / (1000L * 60L * 60L * 24L)).toInt()
    } else {
      0
    }
    val hasConsent = encryptedVault.getBoolean("consent_$norm", false)
    return ProviderKeyStatus(
      provider = norm,
      hasKey = hasKey,
      last4 = last4,
      savedAtDate = savedDateStr,
      savedAtMillis = savedAtMs,
      isOlderThan180Days = hasKey && ageDays > MAX_KEY_AGE_DAYS,
      hasConsent = hasConsent
    )
  }

  fun getAllProviderStatuses(nowMillis: Long = System.currentTimeMillis()): Map<String, ProviderKeyStatus> {
    return FinancialEnums.ALLOWED_AI_PROVIDERS.associateWith { prov ->
      getProviderStatus(prov, nowMillis)
    }
  }

  fun setProviderConsent(provider: String, granted: Boolean) {
    val norm = normalizeProvider(provider)
    encryptedVault.putBoolean("consent_$norm", granted)
  }

  fun hasProviderConsent(provider: String): Boolean {
    val norm = normalizeProvider(provider)
    return encryptedVault.getBoolean("consent_$norm", false)
  }

  fun saveProfileMetadata(
    userName: String,
    provider: String,
    model: String,
    priority: String,
    personalContext: String,
    contextMode: String = getContextMode(),
    ctxIncludeAccountNames: Boolean = isCtxIncludeAccountNames(),
    ctxIncludeBalances: Boolean = isCtxIncludeBalances(),
    ctxIncludeMovements: Boolean = isCtxIncludeMovements(),
    ctxMovementsLimit: Int = getCtxMovementsLimit(),
    ctxIncludeObligations: Boolean = isCtxIncludeObligations(),
    ctxIncludeGoals: Boolean = isCtxIncludeGoals()
  ) {
    setUserName(userName)
    setSelectedProvider(provider)
    setSelectedModel(model, provider)
    setFinancialPriority(priority)
    setPersonalContext(personalContext)
    setContextMode(contextMode)
    setCtxIncludeAccountNames(ctxIncludeAccountNames)
    setCtxIncludeBalances(ctxIncludeBalances)
    setCtxIncludeMovements(ctxIncludeMovements)
    setCtxMovementsLimit(ctxMovementsLimit)
    setCtxIncludeObligations(ctxIncludeObligations)
    setCtxIncludeGoals(ctxIncludeGoals)
  }

  fun getUserName(): String = encryptedVault.getString(KEY_USER_NAME, "Usuario").ifBlank { "Usuario" }
  fun setUserName(name: String) {
    val safe = name.trim().replace("<", "").replace(">", "").take(FinancialEnums.MAX_USER_NAME_LENGTH)
    encryptedVault.putString(KEY_USER_NAME, safe.ifBlank { "Usuario" })
  }

  fun getProvider(): String = getSelectedProvider()
  fun getSelectedProvider(): String {
    val p = encryptedVault.getString(KEY_PROVIDER, "GEMINI").uppercase(Locale.US)
    return if (p in FinancialEnums.ALLOWED_AI_PROVIDERS) p else "GEMINI"
  }

  fun setSelectedProvider(provider: String) {
    encryptedVault.putString(KEY_PROVIDER, normalizeProvider(provider))
  }

  fun getModel(): String = getSelectedModel()
  fun getSelectedModel(): String {
    val prov = getSelectedProvider()
    val raw = encryptedVault.getString(KEY_MODEL, "gemini-3.8-flash")
    return FinancialEnums.sanitizeAiModel(raw, prov)
  }

  fun setSelectedModel(model: String, provider: String = getSelectedProvider()) {
    encryptedVault.putString(KEY_MODEL, FinancialEnums.sanitizeAiModel(model, provider))
  }

  fun getPriority(): String = getFinancialPriority()
  fun getFinancialPriority(): String {
    return encryptedVault.getString(KEY_PRIORITY, "Equilibrado (Regla 50/30/20)")
      .ifBlank { "Equilibrado (Regla 50/30/20)" }
  }

  fun setFinancialPriority(priority: String) {
    encryptedVault.putString(KEY_PRIORITY, priority.trim().take(120))
  }

  fun getPersonalContext(): String = encryptedVault.getString(KEY_PERSONAL_CONTEXT, "")
  fun setPersonalContext(contextText: String) {
    encryptedVault.putString(KEY_PERSONAL_CONTEXT, contextText.trim().take(2000))
  }

  fun getContextMode(): String {
    val raw = encryptedVault.getString(KEY_CONTEXT_MODE, "ANONYMIZED").trim().uppercase(Locale.US)
    return if (raw in ALLOWED_CONTEXT_MODES) raw else "ANONYMIZED"
  }

  fun setContextMode(mode: String) {
    val clean = mode.trim().uppercase(Locale.US)
    encryptedVault.putString(
      KEY_CONTEXT_MODE,
      if (clean in ALLOWED_CONTEXT_MODES) clean else "ANONYMIZED"
    )
  }

  fun isCtxIncludeAccountNames(): Boolean = encryptedVault.getBoolean(KEY_CTX_INCLUDE_ACCOUNT_NAMES, false)
  fun setCtxIncludeAccountNames(enabled: Boolean) {
    encryptedVault.putBoolean(KEY_CTX_INCLUDE_ACCOUNT_NAMES, enabled)
  }

  fun isCtxIncludeBalances(): Boolean = encryptedVault.getBoolean(KEY_CTX_INCLUDE_BALANCES, false)
  fun setCtxIncludeBalances(enabled: Boolean) {
    encryptedVault.putBoolean(KEY_CTX_INCLUDE_BALANCES, enabled)
  }

  fun isCtxIncludeMovements(): Boolean = encryptedVault.getBoolean(KEY_CTX_INCLUDE_MOVEMENTS, false)
  fun setCtxIncludeMovements(enabled: Boolean) {
    encryptedVault.putBoolean(KEY_CTX_INCLUDE_MOVEMENTS, enabled)
  }

  fun getCtxMovementsLimit(): Int {
    val raw = encryptedVault.getLong(KEY_CTX_MOVEMENTS_LIMIT, 20L).toInt()
    return if (raw in ALLOWED_MOVEMENTS_LIMITS) raw else 20
  }

  fun setCtxMovementsLimit(limit: Int) {
    val safe = if (limit in ALLOWED_MOVEMENTS_LIMITS) limit else 20
    encryptedVault.putLong(KEY_CTX_MOVEMENTS_LIMIT, safe.toLong())
  }

  fun isCtxIncludeObligations(): Boolean = encryptedVault.getBoolean(KEY_CTX_INCLUDE_OBLIGATIONS, false)
  fun setCtxIncludeObligations(enabled: Boolean) {
    encryptedVault.putBoolean(KEY_CTX_INCLUDE_OBLIGATIONS, enabled)
  }

  fun isCtxIncludeGoals(): Boolean = encryptedVault.getBoolean(KEY_CTX_INCLUDE_GOALS, false)
  fun setCtxIncludeGoals(enabled: Boolean) {
    encryptedVault.putBoolean(KEY_CTX_INCLUDE_GOALS, enabled)
  }

  fun isLocalOnlyAiMode(): Boolean = encryptedVault.getBoolean(KEY_LOCAL_ONLY_AI_MODE, false)
  fun setLocalOnlyAiMode(enabled: Boolean) {
    encryptedVault.putBoolean(KEY_LOCAL_ONLY_AI_MODE, enabled)
  }

  fun getTokenSavingMode(): String {
    val raw = encryptedVault.getString(KEY_TOKEN_SAVING_MODE, "ECONOMY").trim().uppercase(Locale.US)
    return if (raw in ALLOWED_TOKEN_MODES) raw else "ECONOMY"
  }

  fun setTokenSavingMode(mode: String) {
    val clean = mode.trim().uppercase(Locale.US)
    encryptedVault.putString(
      KEY_TOKEN_SAVING_MODE,
      if (clean in ALLOWED_TOKEN_MODES) clean else "ECONOMY"
    )
  }

  fun getThemeColor(defaultColor: String = "PURE_WHITE_MONO"): String {
    val stored = encryptedVault.getString(KEY_THEME_COLOR, defaultColor)
    return FinancialEnums.sanitizeThemeColor(stored)
  }

  fun setThemeColor(colorKey: String) {
    encryptedVault.putString(KEY_THEME_COLOR, FinancialEnums.sanitizeThemeColor(colorKey))
  }

  fun getCustomThemeColorHex(defaultHex: String? = null): String? {
    val stored = encryptedVault.getString(KEY_THEME_COLOR_CUSTOM_HEX, "")
    return FinancialEnums.sanitizeCustomThemeHex(stored) ?: FinancialEnums.sanitizeCustomThemeHex(defaultHex)
  }

  fun setCustomThemeColorHex(hex: String?) {
    val clean = FinancialEnums.sanitizeCustomThemeHex(hex)
    if (clean != null) {
      encryptedVault.putString(KEY_THEME_COLOR_CUSTOM_HEX, clean)
    } else {
      encryptedVault.remove(KEY_THEME_COLOR_CUSTOM_HEX)
    }
  }

  fun getThemeMode(defaultMode: String = "m3dark"): String {
    val stored = encryptedVault.getString(KEY_THEME_MODE, defaultMode)
    return FinancialEnums.sanitizeThemeMode(stored)
  }

  fun setThemeMode(modeKey: String) {
    encryptedVault.putString(KEY_THEME_MODE, FinancialEnums.sanitizeThemeMode(modeKey))
  }

  fun isBiometricLockEnabled(): Boolean {
    val prefs = appContext.getSharedPreferences(ReminderNotificationWorker.PREFS_NAME, Context.MODE_PRIVATE)
    return prefs.getBoolean(MainViewModel.PREF_BIOMETRIC_LOCK_ENABLED, false)
  }

  fun isHideInRecentsEnabled(): Boolean {
    val prefs = appContext.getSharedPreferences(ReminderNotificationWorker.PREFS_NAME, Context.MODE_PRIVATE)
    return prefs.getBoolean(MainViewModel.PREF_HIDE_IN_RECENTS, !com.example.BuildConfig.DEBUG) || isBiometricLockEnabled()
  }

  private fun normalizeProvider(provider: String): String {
    val upper = provider.trim().uppercase(Locale.US)
    return if (upper in FinancialEnums.ALLOWED_AI_PROVIDERS) upper else "GEMINI"
  }

  companion object {
    const val LEGACY_PLAIN_PREFS_FILE = "flujocontrol_secure_prefs"
    const val LEGACY_PREFS_NAME = "flujocontrol_secure_prefs"
    const val ENCRYPTED_PREFS_FILE = "flujocontrol_encrypted_ai_vault"
    const val MAX_KEY_AGE_DAYS = 180

    private const val KEY_USER_NAME = "cfg_user_name"
    private const val KEY_PROVIDER = "cfg_ai_provider"
    private const val KEY_MODEL = "cfg_ai_model"
    private const val KEY_PRIORITY = "cfg_financial_priority"
    private const val KEY_PERSONAL_CONTEXT = "cfg_personal_context"
    private const val KEY_CONTEXT_MODE = "cfg_ai_context_mode"
    private const val KEY_CTX_INCLUDE_ACCOUNT_NAMES = "cfg_ai_ctx_account_names"
    private const val KEY_CTX_INCLUDE_BALANCES = "cfg_ai_ctx_balances"
    private const val KEY_CTX_INCLUDE_MOVEMENTS = "cfg_ai_ctx_movements"
    private const val KEY_CTX_MOVEMENTS_LIMIT = "cfg_ai_ctx_movements_limit"
    private const val KEY_CTX_INCLUDE_OBLIGATIONS = "cfg_ai_ctx_obligations"
    private const val KEY_CTX_INCLUDE_GOALS = "cfg_ai_ctx_goals"
    private const val KEY_LOCAL_ONLY_AI_MODE = "cfg_local_only_ai_mode"
    private const val KEY_TOKEN_SAVING_MODE = "cfg_ai_token_saving_mode"
    private const val KEY_THEME_COLOR = "cfg_theme_color"
    private const val KEY_THEME_COLOR_CUSTOM_HEX = "cfg_theme_color_custom_hex"
    private const val KEY_THEME_MODE = "cfg_theme_mode"

    private val ALLOWED_TOKEN_MODES = setOf("ECONOMY", "NORMAL", "DETAILED")
    private val ALLOWED_CONTEXT_MODES = setOf("ANONYMIZED", "FULL", "CUSTOM", "FREE")
    private val ALLOWED_MOVEMENTS_LIMITS = setOf(10, 20, 50)

    private val PROVIDER_KEY_MAP = mapOf(
      "GEMINI" to "gemini_api_key",
      "DEEPSEEK" to "deepseek_api_key",
      "CLAUDE" to "claude_api_key",
      "OPENAI" to "openai_api_key"
    )

    fun isHideNotificationAmountsEnabled(context: Context): Boolean {
      return ReminderNotificationWorker.isHideNotificationAmountsEnabled(context)
    }
  }
}
