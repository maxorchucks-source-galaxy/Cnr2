package com.example.data.security

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedDeque

/**
 * Fase 1 (Secciones 3.1.2, 3.3.1, 3.5.4 y 3.7.4):
 * Registro de auditoría de seguridad en memoria (NO persistente y SIN datos personales ni claves).
 * Evita por completo el uso de `android.util.Log` en producción y permite auditar eventos
 * como intentos de Intent rechazados, fallos de red genéricos o respaldos de Keystore.
 */
object SecurityAuditLogger {

  enum class Category {
    INTENT_REJECTED,
    NETWORK_SECURITY_REJECTED,
    BACKUP_VALIDATION_FAILED,
    KEYSTORE_EVENT,
    BIOMETRIC_EVENT
  }

  private const val MAX_EVENTS = 100
  private val events = ConcurrentLinkedDeque<String>()

  fun record(category: Category, summary: String) {
    recordEvent(category.name, summary)
  }

  fun record(category: String, summary: String) {
    recordEvent(category, summary)
  }

  fun recordEvent(category: String, summary: String) {
    val sanitizedSummary = AppLogger.sanitizeMessage(summary).take(180)
    val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
    val entry = "[$ts] [$category] $sanitizedSummary"
    events.addFirst(entry)
    while (events.size > MAX_EVENTS) {
      events.pollLast()
    }
    val level = when {
      category.contains("FAILED", ignoreCase = true) ||
        category.contains("ERROR", ignoreCase = true) ||
        category.contains("REJECTED", ignoreCase = true) -> AppLogLevel.WARN
      else -> AppLogLevel.INFO
    }
    AppLogger.log(level, "Audit/$category", sanitizedSummary)
  }

  fun getRecentEvents(): List<String> = events.toList()

  fun clearEvents() {
    events.clear()
  }
}
