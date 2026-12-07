package com.example.data.security

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.core.content.FileProvider
import java.io.File
import java.time.Instant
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
 * Logger persistente y asíncrono de FlujoControl Pro.
 * - Escribe en segundo plano en un único hilo dedicado (nunca bloquea el hilo principal).
 * - Persiste en `context.filesDir/logs/app_log.txt` con rotación al superar 2 MB (máximo 2 archivos).
 * - Sanitiza claves API, tokens, contraseñas y secretos de base de datos antes de guardar.
 * - Si falla la escritura a disco, conserva un ring-buffer en memoria sin lanzar excepciones.
 */
object AppLogger {

  private const val PREFS_NAME = "flujocontrol_native_prefs"
  private const val PREF_DEBUG_ENABLED = "pref_app_log_debug_enabled"
  private const val LOGS_DIR_NAME = "logs"
  const val CURRENT_LOG_FILE_NAME = "app_log.txt"
  const val ROTATED_LOG_FILE_NAME = "app_log.1.txt"
  const val DEFAULT_MAX_FILE_BYTES = 2L * 1024L * 1024L // 2 MB
  private const val MEMORY_RING_CAPACITY = 250

  private val writerExecutor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "FlujoAppLoggerWriter").apply { isDaemon = true }
  }

  private val memoryRing = ConcurrentLinkedDeque<String>()
  private val initialized = AtomicBoolean(false)
  private val uncaughtHandlerInstalled = AtomicBoolean(false)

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
      // Volcar eventos tempranos que hayan entrado en memoria antes de initialize()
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

  fun log(level: AppLogLevel, tag: String, message: String, throwable: Throwable? = null) {
    if (level == AppLogLevel.DEBUG && !detailedDebugEnabled) return
    val line = formatLogLine(level, tag, message, throwable)
    pushToMemoryRing(line)
    writerExecutor.execute {
      appendLineToDiskSafely(line)
    }
  }

  fun installUncaughtExceptionHandler(context: Context) {
    initialize(context)
    if (!uncaughtHandlerInstalled.compareAndSet(false, true)) return
    val prev = Thread.getDefaultUncaughtExceptionHandler()
    previousUncaughtHandler = prev
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
      try {
        val stackSummary = throwable.stackTrace.take(5).joinToString(" <- ") {
          "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}"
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
    return "$ts [${level.label}] [$safeTag] $safeMsg$errPart"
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
          "${Instant.now()} [INFO] [AppLogger] Registro inicializado sin eventos previos.\n"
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
    // Nunca esperar en el hilo principal en producción salvo tests explícitos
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
