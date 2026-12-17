package com.example.data.security

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Looper
import androidx.core.content.FileProvider
import java.io.File
import java.net.URI
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class AppLogLevel(val label: String) {
  DEBUG("DEBUG"),
  INFO("INFO"),
  WARN("WARN"),
  ERROR("ERROR")
}

/**
 * Logger persistente, asíncrono y privado de FlujoControl Pro (Logdebug).
 * - Escribe en segundo plano en un único hilo dedicado (nunca bloquea el hilo principal).
 * - Persiste en `context.filesDir/logs/app_log.txt` con rotación al superar 2 MB (máximo 2 archivos).
 * - Incluye ID corto de sesión (`sid=...`) y marca de tiempo ISO en cada línea.
 * - Sanitiza claves API, tokens, contraseñas, cookies, parámetros de consulta y montos antes de guardar.
 * - Registra inicio de dispositivo/app, cambios de red (transporte/VPN/DNS privado sin IP ni ubicación),
 *   fases del importador/WebView, navegación y cierres inesperados de la sesión anterior.
 * - Si falla la escritura a disco, conserva un ring-buffer en memoria sin lanzar excepciones.
 */
object AppLogger {

  private const val PREFS_NAME = "flujocontrol_native_prefs"
  private const val PREF_DEBUG_ENABLED = "pref_app_log_debug_enabled"
  private const val PREF_LAST_SESSION_CLEAN_EXIT = "pref_app_log_last_session_clean_exit"
  private const val PREF_LAST_SESSION_ID = "pref_app_log_last_session_id"
  private const val PREF_LAST_CRASH_AT_MS = "pref_app_log_last_crash_at_ms"
  private const val PREF_LAST_CRASH_SUMMARY = "pref_app_log_last_crash_summary"

  private const val LOGS_DIR_NAME = "logs"
  const val CURRENT_LOG_FILE_NAME = "app_log.txt"
  const val ROTATED_LOG_FILE_NAME = "app_log.1.txt"
  const val DEFAULT_MAX_FILE_BYTES = 2L * 1024L * 1024L // 2 MB
  private const val MEMORY_RING_CAPACITY = 400

  val sessionId: String = UUID.randomUUID().toString().replace("-", "").take(6)

  private val writerExecutor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "FlujoAppLoggerWriter").apply { isDaemon = true }
  }

  private val memoryRing = ConcurrentLinkedDeque<String>()
  private val initialized = AtomicBoolean(false)
  private val uncaughtHandlerInstalled = AtomicBoolean(false)
  private val startupLogged = AtomicBoolean(false)
  private val networkCallbackRegistered = AtomicBoolean(false)

  @Volatile
  private var logsDir: File? = null

  @Volatile
  var detailedDebugEnabled: Boolean = false
    private set

  @Volatile
  internal var maxFileBytesForTests: Long = DEFAULT_MAX_FILE_BYTES

  @Volatile
  internal var simulateDiskFailureForTests: Boolean = false

  @Volatile
  private var previousUncaughtHandler: Thread.UncaughtExceptionHandler? = null

  @Volatile
  private var activeConnectivityManager: ConnectivityManager? = null

  @Volatile
  private var activeNetworkCallback: ConnectivityManager.NetworkCallback? = null

  @Volatile
  private var lastNetworkSignature: String? = null

  fun initialize(context: Context) {
    val appContext = context.applicationContext
    val dir = File(appContext.filesDir, LOGS_DIR_NAME)
    logsDir = dir
    val prefs = try {
      appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    } catch (_: Throwable) {
      null
    }
    detailedDebugEnabled = prefs?.getBoolean(PREF_DEBUG_ENABLED, false) ?: false
    if (initialized.compareAndSet(false, true)) {
      val snapshot = memoryRing.toList().asReversed()
      if (snapshot.isNotEmpty()) {
        writerExecutor.execute {
          snapshot.forEach { appendLineToDiskSafely(it) }
        }
      }
    }
  }

  fun setDetailedDebugEnabled(context: Context, enabled: Boolean) {
    detailedDebugEnabled = enabled
    try {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(PREF_DEBUG_ENABLED, enabled)
        .apply()
    } catch (_: Throwable) {
    }
    i("AppLogger", "Registro detallado (DEBUG) ${if (enabled) "activado" else "desactivado"}")
  }

  fun isDetailedDebugEnabled(context: Context): Boolean {
    return try {
      val enabled = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(PREF_DEBUG_ENABLED, detailedDebugEnabled)
      detailedDebugEnabled = enabled
      enabled
    } catch (_: Throwable) {
      detailedDebugEnabled
    }
  }

  fun d(tag: String, message: String) {
    if (!detailedDebugEnabled) return
    log(AppLogLevel.DEBUG, tag, message, null)
  }

  fun i(tag: String, message: String) {
    log(AppLogLevel.INFO, tag, message, null)
  }

  fun w(tag: String, message: String, throwable: Throwable? = null) {
    log(AppLogLevel.WARN, tag, message, throwable)
  }

  fun e(tag: String, message: String, throwable: Throwable? = null) {
    log(AppLogLevel.ERROR, tag, message, throwable)
  }

  fun logExceptionSummary(
    tag: String,
    message: String,
    throwable: Throwable,
    level: AppLogLevel = AppLogLevel.ERROR
  ) {
    val stackSummary = throwable.stackTrace.take(4).joinToString(" <- ") {
      "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}"
    }
    val enriched = if (stackSummary.isNotBlank()) {
      "$message | stack=[$stackSummary]"
    } else {
      message
    }
    log(level, tag, enriched, throwable)
  }

  fun log(level: AppLogLevel, tag: String, message: String, throwable: Throwable? = null) {
    if (level == AppLogLevel.DEBUG && !detailedDebugEnabled) return
    val line = formatLogLine(level, tag, message, throwable)
    pushToMemoryRing(line)
    writerExecutor.execute {
      appendLineToDiskSafely(line)
    }
  }

  /**
   * Registra datos técnicos de inicio de la app y del dispositivo (sin PII, sin IP ni ubicación)
   * y comprueba si la sesión anterior terminó de forma inesperada.
   */
  fun logAppAndDeviceStartup(
    context: Context,
    versionName: String,
    versionCode: Int,
    forceForTests: Boolean = false
  ) {
    initialize(context)
    if (!forceForTests && !startupLogged.compareAndSet(false, true)) return

    val appContext = context.applicationContext
    val prefs = runCatching {
      appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }.getOrNull()

    if (prefs != null) {
      val hadPreviousSession = prefs.contains(PREF_LAST_SESSION_ID)
      val previousSid = prefs.getString(PREF_LAST_SESSION_ID, "").orEmpty()
      val wasCleanExit = prefs.getBoolean(PREF_LAST_SESSION_CLEAN_EXIT, true)
      val lastCrashAtMs = prefs.getLong(PREF_LAST_CRASH_AT_MS, 0L)
      val lastCrashSummary = prefs.getString(PREF_LAST_CRASH_SUMMARY, null)

      if (lastCrashAtMs > 0L || !lastCrashSummary.isNullOrBlank()) {
        e(
          "CrashRecovery",
          "Sesión anterior (sid=${previousSid.ifBlank { "?" }}) terminó por fallo no capturado: ${lastCrashSummary ?: "sin resumen"}"
        )
      } else if (hadPreviousSession && !wasCleanExit && previousSid != sessionId) {
        w(
          "CrashRecovery",
          "Sesión anterior (sid=$previousSid) no registró cierre limpio (posible cierre inesperado o kill del sistema)"
        )
      }

      prefs.edit()
        .putBoolean(PREF_LAST_SESSION_CLEAN_EXIT, false)
        .putString(PREF_LAST_SESSION_ID, sessionId)
        .remove(PREF_LAST_CRASH_AT_MS)
        .remove(PREF_LAST_CRASH_SUMMARY)
        .apply()
    }

    val summary = runCatching {
      val res = appContext.resources
      val dm = res.displayMetrics
      val cfg = res.configuration
      val widthPx = dm.widthPixels
      val heightPx = dm.heightPixels
      val density = dm.density.takeIf { it > 0f } ?: 1f
      val widthDp = (widthPx / density).toInt()
      val heightDp = (heightPx / density).toInt()
      val fontScale = cfg.fontScale
      val navMode = detectNavigationMode(appContext)
      val locale = Locale.getDefault().toLanguageTag()
      val tz = TimeZone.getDefault().id
      val manufacturer = (Build.MANUFACTURER ?: "unknown").trim()
      val model = (Build.MODEL ?: "unknown").trim()
      "app=$versionName($versionCode) device=$manufacturer/$model android=${Build.VERSION.RELEASE}(api=${Build.VERSION.SDK_INT}) screen=${widthDp}x${heightDp}dp(${widthPx}x${heightPx}px) density=${"%.2f".format(Locale.US, density)} fontScale=${"%.2f".format(Locale.US, fontScale)} navMode=$navMode locale=$locale tz=$tz"
    }.getOrElse {
      "app=$versionName($versionCode) android_api=${Build.VERSION.SDK_INT}"
    }

    i("Startup", summary)
  }

  fun markSessionForeground(context: Context) {
    runCatching {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(PREF_LAST_SESSION_CLEAN_EXIT, false)
        .putString(PREF_LAST_SESSION_ID, sessionId)
        .apply()
    }
  }

  fun markCleanBackground(context: Context) {
    runCatching {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(PREF_LAST_SESSION_CLEAN_EXIT, true)
        .apply()
    }
  }

  private fun detectNavigationMode(context: Context): String {
    return runCatching {
      val resId = context.resources.getIdentifier("config_navBarInteractionMode", "integer", "android")
      if (resId == 0) {
        "unknown"
      } else {
        when (context.resources.getInteger(resId)) {
          0 -> "3button"
          1 -> "2button"
          2 -> "gestures"
          else -> "other"
        }
      }
    }.getOrDefault("unknown")
  }

  /**
   * Inicia monitoreo pasivo de red (Wi-Fi / Datos / Ethernet / sin red, VPN activa y DNS privado).
   * Jamás registra IP pública ni ubicación.
   */
  fun startNetworkMonitor(context: Context) {
    initialize(context)
    if (!networkCallbackRegistered.compareAndSet(false, true)) return
    runCatching {
      val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return@runCatching
      activeConnectivityManager = cm
      logCurrentNetworkSnapshot(cm, reason = "init")
      val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
          logNetworkState(cm, network, reason = "available")
        }

        override fun onLost(network: Network) {
          logCurrentNetworkSnapshot(cm, reason = "lost")
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
          val linkProps = runCatching { cm.getLinkProperties(network) }.getOrNull()
          emitNetworkState(
            description = describeNetworkState(networkCapabilities, linkProps),
            reason = "caps"
          )
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
          val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
          emitNetworkState(
            description = describeNetworkState(caps, linkProperties),
            reason = "link"
          )
        }
      }
      activeNetworkCallback = callback
      cm.registerDefaultNetworkCallback(callback)
    }.onFailure { err ->
      networkCallbackRegistered.set(false)
      w("Network", "No se pudo registrar monitor de red", err)
    }
  }

  fun stopNetworkMonitor() {
    val cm = activeConnectivityManager
    val cb = activeNetworkCallback
    activeConnectivityManager = null
    activeNetworkCallback = null
    networkCallbackRegistered.set(false)
    if (cm != null && cb != null) {
      runCatching { cm.unregisterNetworkCallback(cb) }
    }
  }

  private fun logCurrentNetworkSnapshot(cm: ConnectivityManager, reason: String) {
    val active = runCatching { cm.activeNetwork }.getOrNull()
    if (active == null) {
      emitNetworkState("transport=NONE vpn=false validated=false privateDns=unknown", reason)
      return
    }
    logNetworkState(cm, active, reason)
  }

  private fun logNetworkState(cm: ConnectivityManager, network: Network, reason: String) {
    val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
    val linkProps = runCatching { cm.getLinkProperties(network) }.getOrNull()
    emitNetworkState(describeNetworkState(caps, linkProps), reason)
  }

  internal fun describeNetworkState(
    caps: NetworkCapabilities?,
    linkProps: LinkProperties?
  ): String {
    if (caps == null) {
      return "transport=NONE vpn=false validated=false privateDns=unknown"
    }
    val transport = when {
      caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
      caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
      caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
      caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "BLUETOOTH"
      else -> "OTHER"
    }
    val hasVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    val internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    val privateDnsPart = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && linkProps != null) {
      val active = linkProps.isPrivateDnsActive
      val server = linkProps.privateDnsServerName?.trim()?.takeIf { it.isNotBlank() }
      if (active && server != null) {
        "privateDns=strict($server)"
      } else if (active) {
        "privateDns=opportunistic"
      } else {
        "privateDns=off"
      }
    } else {
      "privateDns=unavailable"
    }
    return "transport=$transport vpn=$hasVpn internet=$internet validated=$validated $privateDnsPart"
  }

  private fun emitNetworkState(description: String, reason: String) {
    if (reason != "init" && description == lastNetworkSignature) return
    lastNetworkSignature = description
    i("Network", "state($reason): $description")
  }

  fun installUncaughtExceptionHandler(context: Context) {
    initialize(context)
    if (!uncaughtHandlerInstalled.compareAndSet(false, true)) return
    val appContext = context.applicationContext
    val prev = Thread.getDefaultUncaughtExceptionHandler()
    previousUncaughtHandler = prev
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
      try {
        val stackSummary = throwable.stackTrace.take(5).joinToString(" <- ") {
          "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}"
        }
        val crashSummary = sanitizeMessage("${throwable.javaClass.simpleName}: ${throwable.message ?: "sin detalle"} [$stackSummary]")
        runCatching {
          appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(PREF_LAST_SESSION_CLEAN_EXIT, false)
            .putString(PREF_LAST_SESSION_ID, sessionId)
            .putLong(PREF_LAST_CRASH_AT_MS, System.currentTimeMillis())
            .putString(PREF_LAST_CRASH_SUMMARY, crashSummary.take(260))
            .commit()
        }
        val line = formatLogLine(
          AppLogLevel.ERROR,
          "UncaughtException",
          "Fallo no capturado en hilo=${thread.name} stack=[$stackSummary]",
          throwable
        )
        pushToMemoryRing(line)
        val latch = CountDownLatch(1)
        writerExecutor.execute {
          appendLineToDiskSafely(line)
          latch.countDown()
        }
        latch.await(600, TimeUnit.MILLISECONDS)
      } catch (_: Throwable) {
      } finally {
        prev?.uncaughtException(thread, throwable)
      }
    }
  }

  /**
   * Reduce una URL a esquema + dominio + ruta únicamente, eliminando query params,
   * fragmentos y credenciales para registro seguro en Logdebug.
   */
  fun sanitizeUrlForLog(rawUrl: String?): String {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isBlank()) return "(sin-url)"
    return runCatching {
      val uri = URI(trimmed)
      val scheme = uri.scheme?.lowercase(Locale.US)?.takeIf { it.isNotBlank() } ?: return@runCatching "(url-invalida)"
      val host = uri.host?.lowercase(Locale.US)?.takeIf { it.isNotBlank() } ?: return@runCatching "(url-invalida)"
      val path = uri.rawPath?.takeIf { it.isNotBlank() } ?: "/"
      val cleanPath = path.take(140)
      "$scheme://$host$cleanPath"
    }.getOrElse {
      val withoutQuery = trimmed.substringBefore('?').substringBefore('#')
      if (withoutQuery.startsWith("http://", ignoreCase = true) ||
        withoutQuery.startsWith("https://", ignoreCase = true)
      ) {
        withoutQuery.take(160)
      } else {
        "(url-invalida)"
      }
    }
  }

  fun sanitizeMessage(raw: String): String {
    var s = raw
      .replace("\r", " ")
      .replace("\n", " | ")
    // Claves de proveedores de IA / Google / Bearer / SQLCipher hex
    s = s.replace(
      Regex("(AIza[0-9A-Za-z\\-_]{8,}|sk-[0-9A-Za-z\\-_]{8,}|gsk_[0-9A-Za-z\\-_]{8,}|xai-[0-9A-Za-z\\-_]{8,})"),
      "[REDACTED_API_KEY]"
    )
    s = s.replace(
      Regex("(?i)(Bearer\\s+)[A-Za-z0-9\\-._~+/=]{6,}"),
      "$1[REDACTED_TOKEN]"
    )
    s = s.replace(
      Regex("(?i)\\b(api[_-]?key|apikey|token|access_token|refresh_token|secret|password|passphrase|passwd|pwd|master[_-]?key|db[_-]?key|cipher[_-]?key|pin|authorization)\\b(\\s*[:=]\\s*|\\s+)([^\\s,;\"'\\]}]+)"),
      "$1$2[REDACTED]"
    )
    // Cookies y sesiones HTTP
    s = s.replace(
      Regex("(?i)\\b(set-cookie|cookie|phpsessid|jsessionid|session[_-]?id|cf_clearance|__cf_bm|id_currency|prestashop-[a-z0-9]+)\\b(\\s*[:=]\\s*)([^;\\s,\\]}]+)"),
      "$1$2[REDACTED_COOKIE]"
    )
    // Parámetros de consulta potencialmente sensibles en URLs incrustadas
    s = s.replace(
      Regex("(https?://[^\\s?#]+)\\?[^\\s#]+"),
      "$1?[REDACTED_QUERY]"
    )
    // Defensa en profundidad: enmascarar montos financieros explícitos (sin tocar códigos HTTP ni tiempos ms)
    s = s.replace(
      Regex("([¥￥€£$]\\s?\\d[\\d.,]*)"),
      "[AMOUNT]"
    )
    s = s.replace(
      Regex("(?i)\\b\\d[\\d.,]*\\s?(MXN|USD|JPY|EUR|GBP|CAD|pesos|yenes)\\b"),
      "[AMOUNT]"
    )
    s = s.replace(
      Regex("(?i)\\b(MXN|USD|JPY|EUR|GBP|CAD)\\s?\\$?\\d[\\d.,]*\\b"),
      "[AMOUNT]"
    )
    // Cadenas hexadecimales largas (>= 32 chars) que pudieran representar claves DB/criptográficas
    s = s.replace(Regex("\\b[0-9a-fA-F]{32,}\\b"), "[REDACTED_SECRET]")
    return s.take(600)
  }

  private fun formatLogLine(
    level: AppLogLevel,
    tag: String,
    message: String,
    throwable: Throwable?
  ): String {
    val ts = try {
      Instant.now().toString()
    } catch (_: Throwable) {
      System.currentTimeMillis().toString()
    }
    val safeTag = tag.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(36).ifBlank { "App" }
    val safeMsg = sanitizeMessage(message)
    val errPart = if (throwable != null) {
      val errMsg = sanitizeMessage(throwable.message ?: "sin detalle")
      " | ${throwable.javaClass.simpleName}: $errMsg"
    } else {
      ""
    }
    return "$ts [sid=$sessionId] [${level.label}] [$safeTag] $safeMsg$errPart"
  }

  private fun pushToMemoryRing(line: String) {
    memoryRing.addFirst(line)
    while (memoryRing.size > MEMORY_RING_CAPACITY) {
      memoryRing.pollLast()
    }
  }

  private fun appendLineToDiskSafely(line: String) {
    if (simulateDiskFailureForTests) return
    val dir = logsDir ?: return
    try {
      if (!dir.exists() && !dir.mkdirs()) return
      val currentFile = File(dir, CURRENT_LOG_FILE_NAME)
      val rotatedFile = File(dir, ROTATED_LOG_FILE_NAME)
      val maxBytes = maxFileBytesForTests.coerceAtLeast(1024L)
      val projectedSize = (if (currentFile.exists()) currentFile.length() else 0L) +
        line.toByteArray(Charsets.UTF_8).size + 1L
      if (currentFile.exists() && projectedSize > maxBytes) {
        if (rotatedFile.exists()) {
          rotatedFile.delete()
        }
        if (!currentFile.renameTo(rotatedFile)) {
          currentFile.copyTo(rotatedFile, overwrite = true)
          currentFile.writeText("", Charsets.UTF_8)
        }
      }
      currentFile.appendText(line + "\n", Charsets.UTF_8)
    } catch (_: Throwable) {
      // Fallback silencioso a ring-buffer en memoria: nunca bloquear ni crashear la app
    }
  }

  fun getLogsDirectory(context: Context): File {
    initialize(context)
    return logsDir ?: File(context.applicationContext.filesDir, LOGS_DIR_NAME)
  }

  fun readRecentLines(context: Context? = null, limit: Int = 200): List<String> {
    if (context != null) initialize(context)
    val dir = logsDir
    val diskLines = if (dir != null && dir.exists()) {
      try {
        val current = File(dir, CURRENT_LOG_FILE_NAME)
        val rotated = File(dir, ROTATED_LOG_FILE_NAME)
        val combined = mutableListOf<String>()
        if (rotated.exists()) {
          combined.addAll(rotated.readLines(Charsets.UTF_8))
        }
        if (current.exists()) {
          combined.addAll(current.readLines(Charsets.UTF_8))
        }
        combined
      } catch (_: Throwable) {
        emptyList()
      }
    } else {
      emptyList()
    }

    if (diskLines.isNotEmpty()) {
      return diskLines.takeLast(limit).asReversed()
    }
    return memoryRing.toList().take(limit)
  }

  fun clearLogs(context: Context? = null) {
    if (context != null) initialize(context)
    memoryRing.clear()
    val dir = logsDir ?: return
    writerExecutor.execute {
      try {
        File(dir, CURRENT_LOG_FILE_NAME).takeIf { it.exists() }?.delete()
        File(dir, ROTATED_LOG_FILE_NAME).takeIf { it.exists() }?.delete()
      } catch (_: Throwable) {
      }
    }
  }

  fun prepareLogFileForExport(context: Context): File? {
    initialize(context)
    val dir = getLogsDirectory(context)
    return try {
      if (!dir.exists()) dir.mkdirs()
      val current = File(dir, CURRENT_LOG_FILE_NAME)
      if (!current.exists() || current.length() == 0L) {
        val memLines = memoryRing.toList().asReversed()
        val body = if (memLines.isNotEmpty()) {
          memLines.joinToString("\n") + "\n"
        } else {
          "${Instant.now()} [sid=$sessionId] [INFO] [AppLogger] Registro inicializado sin eventos previos.\n"
        }
        current.writeText(body, Charsets.UTF_8)
      }
      current
    } catch (_: Throwable) {
      null
    }
  }

  fun getExportUri(context: Context): Uri? {
    val appContext = context.applicationContext
    val file = prepareLogFileForExport(appContext) ?: return null
    return try {
      val authority = "${appContext.packageName}.fileprovider"
      FileProvider.getUriForFile(appContext, authority, file)
    } catch (e: Throwable) {
      w("AppLogger", "No se pudo obtener URI segura de exportación", e)
      null
    }
  }

  fun createShareLogIntent(context: Context): Intent? {
    val uri = getExportUri(context) ?: return null
    return Intent(Intent.ACTION_SEND).apply {
      type = "text/plain"
      putExtra(Intent.EXTRA_SUBJECT, "FlujoControl Pro — Registro de eventos")
      putExtra(Intent.EXTRA_STREAM, uri)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
  }

  fun flushForTests(timeoutMs: Long = 3000): Boolean {
    val latch = CountDownLatch(1)
    writerExecutor.execute { latch.countDown() }
    return try {
      latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    } catch (_: InterruptedException) {
      false
    }
  }

  internal fun isMainThread(): Boolean {
    return try {
      Looper.getMainLooper().thread == Thread.currentThread()
    } catch (_: Throwable) {
      false
    }
  }
}
