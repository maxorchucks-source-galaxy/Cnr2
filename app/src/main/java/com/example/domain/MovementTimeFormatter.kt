package com.example.domain

import com.example.data.local.MovementEntity
import java.time.LocalTime
import java.util.Locale

/**
 * 6.2.32 — Utilidad centralizada para hora local de movimientos (`HH:mm` persistido,
 * `h:mm a. m./p. m.` visible) con reloj inyectable para pruebas deterministas.
 *
 * Regla de integridad: los movimientos antiguos tienen `time = null`. Nunca se inventa `00:00`.
 */
object MovementTimeFormatter {

  private val TIME_REGEX = Regex("^(\\d{1,2}):(\\d{2})$")

  @Volatile
  var currentTimeProvider: () -> LocalTime = { LocalTime.now() }

  fun resetClock() {
    currentTimeProvider = { LocalTime.now() }
  }

  /** Hora actual del reloj (o proveedor inyectado) en formato persistido `HH:mm`. */
  fun nowHHmm(): String {
    val t = currentTimeProvider()
    return "%02d:%02d".format(Locale.US, t.hour, t.minute)
  }

  /**
   * Valida y normaliza una cadena de hora a `HH:mm` (`00:00`..`23:59`).
   * Si es `null`, vacía o inválida, devuelve `null` (nunca `"00:00"`).
   */
  fun sanitizeTimeOrNull(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val match = TIME_REGEX.matchEntire(trimmed) ?: return null
    val hour = match.groupValues[1].toIntOrNull() ?: return null
    val minute = match.groupValues[2].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return "%02d:%02d".format(Locale.US, hour, minute)
  }

  fun parseHourMinuteOrNull(raw: String?): Pair<Int, Int>? {
    val clean = sanitizeTimeOrNull(raw) ?: return null
    val parts = clean.split(":")
    val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
    val m = parts.getOrNull(1)?.toIntOrNull() ?: return null
    return h to m
  }

  fun formatHHmm(hour24: Int, minute: Int): String {
    val safeH = hour24.coerceIn(0, 23)
    val safeM = minute.coerceIn(0, 59)
    return "%02d:%02d".format(Locale.US, safeH, safeM)
  }

  /**
   * Convierte `HH:mm` a formato visible de 12 horas en español (`h:mm a. m.` / `h:mm p. m.`).
   * Devuelve `null` si la hora no existe o es inválida.
   */
  fun formatDisplayTime12h(rawHHmm: String?): String? {
    val (hour, minute) = parseHourMinuteOrNull(rawHHmm) ?: return null
    val (h12, suffix) = when {
      hour == 0 -> 12 to "a. m."
      hour in 1..11 -> hour to "a. m."
      hour == 12 -> 12 to "p. m."
      else -> (hour - 12) to "p. m."
    }
    return "%d:%02d %s".format(Locale.US, h12, minute, suffix)
  }

  /**
   * Muestra `"YYYY-MM-DD • h:mm a. m./p. m."` cuando existe hora,
   * o solo `"YYYY-MM-DD"` para movimientos antiguos (`time = null`).
   */
  fun formatDateAndTime(dateIso: String, rawHHmm: String?): String {
    val displayTime = formatDisplayTime12h(rawHHmm)
    return if (displayTime != null) "$dateIso • $displayTime" else dateIso
  }

  /** Etiqueta para formularios y vistas de detalle (`"Sin hora"` si es `null`). */
  fun formatDetailTimeLabel(rawHHmm: String?): String {
    return formatDisplayTime12h(rawHHmm) ?: "Sin hora"
  }

  /**
   * Orden determinista: fecha descendente; en el mismo día, hora descendente;
   * movimientos sin hora (`null`) aparecen después de los que sí tienen hora; desempate por `id DESC`.
   */
  val RECENT_FIRST_COMPARATOR: Comparator<MovementEntity> =
    compareByDescending<MovementEntity> { it.date }
      .thenBy { sanitizeTimeOrNull(it.time) == null }
      .thenByDescending { sanitizeTimeOrNull(it.time) ?: "" }
      .thenByDescending { it.id }
}
