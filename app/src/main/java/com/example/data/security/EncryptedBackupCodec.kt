package com.example.data.security

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

class BackupSecurityException(message: String) : SecurityException(message)

/**
 * Fase 1 (Sección 3.2.1 — Export cifrado .flujo):
 * Cifra y descifra respaldos JSON completos con:
 * - Contraseña elegida al momento por el usuario (mínimo 8 caracteres, nunca guardada en el dispositivo).
 * - Derivación PBKDF2WithHmacSHA256 (600,000 iteraciones, salt aleatorio de 16 bytes) -> 512 bits
 *   (256 bits para clave AES-256-GCM + 256 bits para clave HMAC-SHA256).
 * - IV aleatorio de 12 bytes para AES-256-GCM (tag de autenticación de 128 bits).
 * - HMAC-SHA256 explícito sobre `version + salt + iv + ciphertext` para detectar cualquier manipulación
 *   antes de intentar descifrar.
 */
object EncryptedBackupCodec {

  const val MIN_PASSWORD_LENGTH = 8
  private const val FORMAT_MAGIC = "FLUJO_ENC_V1"
  const val PBKDF2_ITERATIONS = 600_000
  private const val SALT_BYTES = 16
  private const val IV_BYTES = 12
  private const val GCM_TAG_BITS = 128

  enum class PasswordStrength(val label: String, val score: Int) {
    TOO_SHORT("Demasiado corta (mínimo 8 caracteres)", 0),
    WEAK("Débil (añade mayúsculas, números o símbolos)", 1),
    MEDIUM("Media (aceptable)", 2),
    STRONG("Fuerte (recomendada)", 3),
    VERY_STRONG("Muy fuerte (excelente)", 4)
  }

  fun evaluatePasswordStrength(password: String): PasswordStrength {
    if (password.length < MIN_PASSWORD_LENGTH) return PasswordStrength.TOO_SHORT
    var points = 0
    if (password.length >= 12) points++
    if (password.any { it.isUpperCase() } && password.any { it.isLowerCase() }) points++
    if (password.any { it.isDigit() }) points++
    if (password.any { !it.isLetterOrDigit() }) points++

    return when {
      points <= 1 -> PasswordStrength.WEAK
      points == 2 -> PasswordStrength.MEDIUM
      points == 3 -> PasswordStrength.STRONG
      else -> PasswordStrength.VERY_STRONG
    }
  }

  fun encryptBackupToFlujoFormat(plainJson: String, passwordChars: CharArray): String {
    return try {
      encryptBackupJson(plainJson, passwordChars)
    } finally {
      passwordChars.fill('\u0000')
    }
  }

  fun encryptToFlujoContainer(plainJson: String, passwordChars: CharArray): String {
    return encryptBackupToFlujoFormat(plainJson, passwordChars)
  }

  fun decryptBackupFromFlujoFormat(encryptedPayload: String, passwordChars: CharArray): String {
    return try {
      decryptBackupJson(encryptedPayload, passwordChars)
    } finally {
      passwordChars.fill('\u0000')
    }
  }

  fun decryptFromFlujoContainer(encryptedPayload: String, passwordChars: CharArray): String {
    return decryptBackupFromFlujoFormat(encryptedPayload, passwordChars)
  }

  fun encryptBackupJson(plainJson: String, password: String): String {
    val chars = password.toCharArray()
    return try {
      encryptBackupJson(plainJson, chars)
    } finally {
      chars.fill('\u0000')
    }
  }

  fun encryptBackupJson(plainJson: String, passwordChars: CharArray): String {
    if (passwordChars.size < MIN_PASSWORD_LENGTH) {
      throw BackupSecurityException("La contraseña debe tener al menos $MIN_PASSWORD_LENGTH caracteres.")
    }

    val random = SecureRandom()
    val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
    val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }

    val (aesKeyBytes, hmacKeyBytes) = deriveKeys(passwordChars, salt)
    try {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(
        Cipher.ENCRYPT_MODE,
        SecretKeySpec(aesKeyBytes, "AES"),
        GCMParameterSpec(GCM_TAG_BITS, iv)
      )
      val cipherBytes = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))

      val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
      val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
      val cipherB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)

      val macBytes = computeHmacSha256(
        hmacKey = hmacKeyBytes,
        magic = FORMAT_MAGIC,
        salt = salt,
        iv = iv,
        cipherBytes = cipherBytes
      )
      val hmacB64 = Base64.encodeToString(macBytes, Base64.NO_WRAP)

      return JSONObject().apply {
        put("format", FORMAT_MAGIC)
        put("kdf", "PBKDF2WithHmacSHA256")
        put("iterations", PBKDF2_ITERATIONS)
        put("cipher", "AES-256-GCM")
        put("salt", saltB64)
        put("iv", ivB64)
        put("ciphertext", cipherB64)
        put("hmacSha256", hmacB64)
      }.toString(2)
    } finally {
      aesKeyBytes.fill(0)
      hmacKeyBytes.fill(0)
    }
  }

  fun decryptBackupJson(encryptedPayload: String, password: String): String {
    val chars = password.toCharArray()
    return try {
      decryptBackupJson(encryptedPayload, chars)
    } finally {
      chars.fill('\u0000')
    }
  }

  fun decryptBackupJson(encryptedPayload: String, passwordChars: CharArray): String {
    if (passwordChars.size < MIN_PASSWORD_LENGTH) {
      throw BackupSecurityException("Contraseña inválida: debe tener al menos $MIN_PASSWORD_LENGTH caracteres.")
    }

    val root = try {
      JSONObject(encryptedPayload)
    } catch (_: Exception) {
      throw BackupSecurityException("El archivo .flujo no tiene un formato válido.")
    }

    val format = root.optString("format", "")
    if (format != FORMAT_MAGIC) {
      throw BackupSecurityException("Formato de respaldo cifrado no reconocido.")
    }

    val salt = try {
      Base64.decode(root.getString("salt"), Base64.NO_WRAP)
    } catch (_: Exception) {
      throw BackupSecurityException("Salt inválido en el archivo cifrado.")
    }
    val iv = try {
      Base64.decode(root.getString("iv"), Base64.NO_WRAP)
    } catch (_: Exception) {
      throw BackupSecurityException("Vector de inicialización (IV) inválido.")
    }
    val cipherBytes = try {
      Base64.decode(root.getString("ciphertext"), Base64.NO_WRAP)
    } catch (_: Exception) {
      throw BackupSecurityException("Contenido cifrado corrupto.")
    }
    val expectedHmac = try {
      Base64.decode(root.getString("hmacSha256"), Base64.NO_WRAP)
    } catch (_: Exception) {
      throw BackupSecurityException("Firma de integridad HMAC ausente o inválida.")
    }

    if (salt.size != SALT_BYTES || iv.size != IV_BYTES || cipherBytes.size < 16) {
      throw BackupSecurityException("Parámetros criptográficos inválidos.")
    }

    val (aesKeyBytes, hmacKeyBytes) = deriveKeys(passwordChars, salt)
    try {
      val computedHmac = computeHmacSha256(
        hmacKey = hmacKeyBytes,
        magic = FORMAT_MAGIC,
        salt = salt,
        iv = iv,
        cipherBytes = cipherBytes
      )
      if (!MessageDigest.isEqual(expectedHmac, computedHmac)) {
        throw BackupSecurityException("Contraseña incorrecta o el archivo .flujo fue manipulado (fallo de verificación HMAC-SHA256).")
      }

      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(
        Cipher.DECRYPT_MODE,
        SecretKeySpec(aesKeyBytes, "AES"),
        GCMParameterSpec(GCM_TAG_BITS, iv)
      )
      val plainBytes = cipher.doFinal(cipherBytes)
      return String(plainBytes, Charsets.UTF_8)
    } catch (e: BackupSecurityException) {
      throw e
    } catch (_: Exception) {
      throw BackupSecurityException("Contraseña incorrecta o archivo .flujo dañado.")
    } finally {
      aesKeyBytes.fill(0)
      hmacKeyBytes.fill(0)
    }
  }

  fun isEncryptedFlujoPayload(rawText: String): Boolean {
    return try {
      val obj = JSONObject(rawText)
      obj.optString("format", "") == FORMAT_MAGIC && obj.has("ciphertext") && obj.has("hmacSha256")
    } catch (_: Exception) {
      false
    }
  }

  fun isEncryptedFlujoContent(rawText: String): Boolean = isEncryptedFlujoPayload(rawText)
  fun isEncryptedContainer(rawText: String): Boolean = isEncryptedFlujoPayload(rawText)

  private fun deriveKeys(passwordChars: CharArray, salt: ByteArray): Pair<ByteArray, ByteArray> {
    val spec = PBEKeySpec(passwordChars, salt, PBKDF2_ITERATIONS, 512)
    return try {
      val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
      val derived = factory.generateSecret(spec).encoded
      val aesKey = derived.copyOfRange(0, 32)
      val hmacKey = derived.copyOfRange(32, 64)
      derived.fill(0)
      aesKey to hmacKey
    } finally {
      spec.clearPassword()
    }
  }

  private fun computeHmacSha256(
    hmacKey: ByteArray,
    magic: String,
    salt: ByteArray,
    iv: ByteArray,
    cipherBytes: ByteArray
  ): ByteArray {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(hmacKey, "HmacSHA256"))
    mac.update(magic.toByteArray(Charsets.UTF_8))
    mac.update(salt)
    mac.update(iv)
    mac.update(cipherBytes)
    return mac.doFinal()
  }
}
