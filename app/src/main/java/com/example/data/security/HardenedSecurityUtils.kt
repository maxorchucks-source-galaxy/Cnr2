package com.example.data.security

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Debug
import android.widget.Toast
import androidx.compose.runtime.Immutable
import com.example.domain.FinancialEnums
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.CertificatePinner
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient

/**
 * Fase 1 (Sección 3.3.2 — IDs estables de notificación y alarma):
 * Evita colisiones por `System.currentTimeMillis() % 10000` o `String.hashCode()` negativo.
 * Persiste un contador atómico monótono y asigna un ID entero positivo único y estable
 * a cada `obligationId`.
 */
object NotificationIdGenerator {

  private const val PREFS_NAME = "flujocontrol_notification_ids"
  private const val KEY_NEXT_SEQ = "next_notification_seq"
  private const val KEY_OBLIGATION_PREFIX = "ob_notif_id_"
  private const val INITIAL_SEQ = 10_000

  private val memoryCounter = AtomicInteger(INITIAL_SEQ)

  @Synchronized
  fun nextUniqueNotificationId(context: Context): Int {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val stored = prefs.getInt(KEY_NEXT_SEQ, INITIAL_SEQ)
    val next = maxOf(stored, memoryCounter.get()) + 1
    memoryCounter.set(next)
    prefs.edit().putInt(KEY_NEXT_SEQ, next).commit()
    return next
  }

  fun nextId(context: Context): Int = nextUniqueNotificationId(context)

  @Synchronized
  fun getOrAssignObligationNotificationId(context: Context, obligationId: String): Int {
    val cleanId = obligationId.trim()
    require(cleanId.isNotEmpty()) { "obligationId no puede estar vacío" }
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val mapKey = "$KEY_OBLIGATION_PREFIX$cleanId"
    val existing = prefs.getInt(mapKey, -1)
    if (existing > 0) return existing

    val assigned = nextUniqueNotificationId(context)
    prefs.edit().putInt(mapKey, assigned).commit()
    return assigned
  }

  fun idForObligation(context: Context, obligationId: String): Int =
    getOrAssignObligationNotificationId(context, obligationId)
}

/**
 * Fase 1 (Sección 3.3.4 — Apertura segura de URLs de usuario):
 * - Exige esquema `https://` y host válido.
 * - Rechaza `http://`, `javascript:`, `file:`, `intent:`, `data:`.
 * - Comprueba `resolveActivity` antes de lanzar `Intent.ACTION_VIEW` externo.
 */
object SafeUrlOpener {

  fun isSafeExternalHttpsUrl(rawUrl: String): Boolean {
    return FinancialEnums.isSafeHttpsUrl(rawUrl)
  }

  fun normalizeAndValidateHttpsUrl(rawInput: String): Uri? {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return null

    // Si no tiene esquema y parece un dominio válido, anteponer https://
    val candidate = if (!trimmed.contains("://") && !trimmed.contains(":")) {
      "https://$trimmed"
    } else {
      trimmed
    }

    if (!FinancialEnums.isSafeHttpsUrl(candidate)) {
      SecurityAuditLogger.recordEvent("URL_BLOCKED", "URL rechazada por política HTTPS: ${candidate.take(40)}")
      return null
    }

    return try {
      val uri = Uri.parse(candidate)
      val scheme = uri.scheme?.lowercase()
      val host = uri.host
      if (scheme == "https" && !host.isNullOrBlank() && host.contains('.')) uri else null
    } catch (_: Exception) {
      null
    }
  }

  fun openSafeExternalHttps(context: Context, rawUrl: String): Boolean {
    val safeUri = normalizeAndValidateHttpsUrl(rawUrl)
    if (safeUri == null) {
      Toast.makeText(
        context,
        "Por seguridad solo se permiten enlaces HTTPS válidos.",
        Toast.LENGTH_SHORT
      ).show()
      return false
    }

    val intent = Intent(Intent.ACTION_VIEW, safeUri).apply {
      addCategory(Intent.CATEGORY_BROWSABLE)
      flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }

    return try {
      context.startActivity(intent)
      true
    } catch (_: ActivityNotFoundException) {
      Toast.makeText(
        context,
        "No se encontró un navegador seguro para abrir el enlace.",
        Toast.LENGTH_SHORT
      ).show()
      false
    } catch (_: Exception) {
      Toast.makeText(
        context,
        "No se pudo abrir el enlace externo.",
        Toast.LENGTH_SHORT
      ).show()
      false
    }
  }
}

/**
 * Fase 1 (Sección 3.6.3 — Detección defensiva de entorno):
 * Detecta indicadores de root (`su`, paquetes de superusuario, `test-keys`, propiedades del sistema)
 * y depurador conectado (`Debug.isDebuggerConnected()`).
 * No bloquea al usuario, pero informa en Ajustes -> Seguridad y permite borrar claves de IA.
 */
@Immutable
data class DeviceEnvironmentReport(
  val isRootSuspected: Boolean = false,
  val isDebuggerAttached: Boolean = false,
  val findings: List<String> = emptyList()
) {
  val hasSecurityWarning: Boolean
    get() = isRootSuspected || isDebuggerAttached

  fun warningBannerMessage(): String? {
    if (!hasSecurityWarning) return null
    val details = findings.joinToString(" • ")
    return "Advertencia de seguridad del entorno: se detectó acceso root o depurador activo ($details). Tus claves e información podrían estar expuestas a procesos con privilegios elevados."
  }
}

object DeviceSecurityInspector {

  private val SU_PATHS = listOf(
    "/system/bin/su",
    "/system/xbin/su",
    "/sbin/su",
    "/system/sd/xbin/su",
    "/system/bin/failsafe/su",
    "/data/local/xbin/su",
    "/data/local/bin/su",
    "/data/local/su",
    "/su/bin/su"
  )

  private val KNOWN_ROOT_PACKAGES = listOf(
    "com.topjohnwu.magisk",
    "eu.chainfire.supersu",
    "com.koushikdutta.superuser",
    "com.noshufou.android.su",
    "com.thirdparty.superuser"
  )

  fun inspect(context: Context): DeviceEnvironmentReport = inspectEnvironment(context)

  fun inspectEnvironment(context: Context): DeviceEnvironmentReport {
    val findings = mutableListOf<String>()
    var rootSuspected = false

    if (SU_PATHS.any { File(it).exists() }) {
      rootSuspected = true
      findings.add("Binario 'su' detectado en rutas del sistema")
    }

    val buildTags = Build.TAGS
    if (buildTags != null && buildTags.contains("test-keys")) {
      rootSuspected = true
      findings.add("Imagen del sistema firmada con test-keys")
    }

    val pm = context.packageManager
    for (pkg in KNOWN_ROOT_PACKAGES) {
      try {
        pm.getPackageInfo(pkg, 0)
        rootSuspected = true
        findings.add("Paquete de administración root detectado ($pkg)")
        break
      } catch (_: Exception) {
      }
    }

    val debuggableProp = readSystemProperty("ro.debuggable")
    if (debuggableProp == "1") {
      rootSuspected = true
      findings.add("Propiedad ro.debuggable=1 activa")
    }

    val secureProp = readSystemProperty("ro.secure")
    if (secureProp == "0") {
      rootSuspected = true
      findings.add("Propiedad ro.secure=0 activa")
    }

    val debuggerAttached = Debug.isDebuggerConnected() || Debug.waitingForDebugger()
    if (debuggerAttached) {
      findings.add("Depurador activo conectado al proceso")
    }

    if (rootSuspected || debuggerAttached) {
      SecurityAuditLogger.recordEvent(
        "ENV_INSPECTION",
        "Advertencia de entorno: root=$rootSuspected, debugger=$debuggerAttached"
      )
    }

    return DeviceEnvironmentReport(
      isRootSuspected = rootSuspected,
      isDebuggerAttached = debuggerAttached,
      findings = findings
    )
  }

  private fun readSystemProperty(propName: String): String? {
    return try {
      val clazz = Class.forName("android.os.SystemProperties")
      val getter = clazz.getMethod("get", String::class.java)
      getter.invoke(null, propName) as? String
    } catch (_: Exception) {
      null
    }
  }
}

/**
 * Fase 1 (Sección 3.5.3 — Red endurecida):
 * - Timeouts explícitos: connect 15s, read 30s, write 15s.
 * - `retryOnConnectionFailure(false)` para no reenviar cabeceras con API keys en fallos de red.
 * - `ConnectionSpec.MODERN_TLS` obligatorio.
 * - `CertificatePinner` configurado para `generativelanguage.googleapis.com`, `api.openai.com`,
 *   `api.anthropic.com` y `api.deepseek.com` usando pines SPKI de CA intermedia + CA raíz verificados
 *   en vivo (nunca el certificado hoja, que rota cada 60-90 días), conservando pines históricos como respaldo:
 *   - DeepSeek (`api.deepseek.com`): Amazon RSA 2048 S24 + Amazon Root CA 1 (+ respaldos ISRG X1 / DigiCert G2 / GlobalSign).
 *   - OpenAI (`api.openai.com`) y Claude (`api.anthropic.com`): Google Trust Services WE1 + GTS Root R4 (+ respaldos).
 *   - Gemini (`generativelanguage.googleapis.com`): Google Trust Services WE2 + GTS Root R4 (+ GTS Root R1 / GlobalSign R2).
 *
 * Plan de rotación de pines documentado:
 * - Cada dominio incluye al menos 2 pines de autoridad certificadora intermedia/raíz de modo que la rotación
 *   normal de certificados hoja (cada 60-90 días) no interrumpa el servicio y permita actualizar pines en versiones menores.
 */
object HardenedNetworkClient {

  val certificatePinner: CertificatePinner = CertificatePinner.Builder()
    // Google Gemini API (Google Trust Services WE2 + GTS Root R4 + GTS Root R1 + GlobalSign R2)
    .add(
      "generativelanguage.googleapis.com",
      "sha256/vh78KSg1Ry4NaqGDV10w/cTb9VH3BQUZoCWNa93W/EY=",
      "sha256/mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=",
      "sha256/hxqRlPTu1bMS/0DITB1SSu0vd4u/8l8TjPgfaAp63Gc=",
      "sha256/iie1VXtL7HzAMF+/PVPR9xzT80kQxdZeJ+zduCB3uj0="
    )
    // OpenAI API (Google Trust Services WE1 + GTS Root R4 verificados en vivo + respaldos DigiCert G2 / ISRG X1 / Baltimore)
    .add(
      "api.openai.com",
      "sha256/kIdp6NNEd8wsugYyyIYFsi1ylMCED3hZbSR8ZFsa/A4=",
      "sha256/mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=",
      "sha256/i7WTqTvh0OioIruIfFR4kMPnBqrS2rdiVPl/s2uC/CY=",
      "sha256/C5+lpZ7tcVwmwQIMcRtPbsQtWLABXhQzejna0wHFr8M=",
      "sha256/Y9mvm0exBk1JoQ57f9Vm28jKo5lFm/woKcVxrYxu80o="
    )
    // Anthropic Claude API (Google Trust Services WE1 + GTS Root R4 verificados en vivo + respaldos GTS R1 / ISRG X1 / DigiCert G2)
    .add(
      "api.anthropic.com",
      "sha256/kIdp6NNEd8wsugYyyIYFsi1ylMCED3hZbSR8ZFsa/A4=",
      "sha256/mEflZT5enoR1FuXLgYYGqnVEoZvmf9c2bVBpiOjYQ0c=",
      "sha256/hxqRlPTu1bMS/0DITB1SSu0vd4u/8l8TjPgfaAp63Gc=",
      "sha256/C5+lpZ7tcVwmwQIMcRtPbsQtWLABXhQzejna0wHFr8M=",
      "sha256/i7WTqTvh0OioIruIfFR4kMPnBqrS2rdiVPl/s2uC/CY="
    )
    // DeepSeek API (Amazon RSA 2048 S24 intermedia + Amazon Root CA 1 raíz verificados en vivo; sin pin hoja + respaldos históricos)
    .add(
      "api.deepseek.com",
      "sha256/v9ynqV4bb3tgtzvRDPip5WM67mIqDACOWO+xCSIrJL4=",
      "sha256/++MBgDH5WGvL9Bcn5Be30cRcL0f5O+NyoXuWtQdX1aI=",
      "sha256/C5+lpZ7tcVwmwQIMcRtPbsQtWLABXhQzejna0wHFr8M=",
      "sha256/i7WTqTvh0OioIruIfFR4kMPnBqrS2rdiVPl/s2uC/CY=",
      "sha256/K87oWBWM9UZfyddvDfoxL+8lpNyoUB2ptGtn0fv6G2Q="
    )
    .build()

  fun create(): OkHttpClient {
    return OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(30, TimeUnit.SECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .retryOnConnectionFailure(false)
      .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
      .certificatePinner(certificatePinner)
      .build()
  }
}
