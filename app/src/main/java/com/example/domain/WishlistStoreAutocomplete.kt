package com.example.domain

import java.util.Locale

/**
 * Ronda 7 (v6.2.14 / versionCode 24, BD v8):
 * Utilidades puras para autocompletado y normalización de nombres de tienda / vendedor
 * en Preventas y Deseos, sin tabla extra y preservando el exportador de Excel intacto.
 */
object WishlistStoreAutocomplete {

  const val MAX_SUGGESTIONS = 8

  /**
   * Limpia, recorta espacios y deduplica sin distinción de mayúsculas una lista de tiendas,
   * preservando la ortografía original y ordenándolas alfabéticamente.
   */
  fun canonicalDistinctStores(rawStores: List<String>): List<String> {
    val byLower = linkedMapOf<String, String>()
    rawStores.forEach { raw ->
      val trimmed = raw.trim()
      if (trimmed.isNotEmpty()) {
        val key = trimmed.lowercase(Locale.getDefault())
        if (!byLower.containsKey(key)) {
          byLower[key] = trimmed
        }
      }
    }
    return byLower.values.sortedWith(
      compareBy<String> { it.lowercase(Locale.getDefault()) }.thenBy { it }
    )
  }

  /**
   * Filtra sugerencias para el campo "Tienda / Vendedor":
   * - Si [query] está en blanco, no muestra sugerencias.
   * - Coincidencia al inicio o dentro del nombre, sin distinción de mayúsculas/minúsculas.
   * - Máximo [maxSuggestions] (8 por defecto), ordenadas alfabéticamente.
   */
  fun filterSuggestions(
    query: String,
    existingStores: List<String>,
    maxSuggestions: Int = MAX_SUGGESTIONS
  ): List<String> {
    val cleanQuery = query.trim()
    if (cleanQuery.isEmpty() || maxSuggestions <= 0) return emptyList()
    return canonicalDistinctStores(existingStores)
      .filter { it.contains(cleanQuery, ignoreCase = true) }
      .take(maxSuggestions)
  }

  /**
   * Normaliza el nombre de tienda al guardar (crear o editar):
   * - Recorta espacios en blanco al inicio y al final.
   * - Si coincide sin distinguir mayúsculas/minúsculas con una tienda existente,
   *   devuelve el nombre exacto guardado originalmente (ej. "amiami" -> "Amiami").
   * - Si es una tienda nueva, la devuelve recortada tal como se escribió.
   */
  fun normalizeStoreName(
    rawStore: String,
    existingStores: List<String>
  ): String {
    val trimmed = rawStore.trim()
    if (trimmed.isEmpty()) return ""
    val cleanedExisting = existingStores.mapNotNull { candidate ->
      candidate.trim().takeIf { it.isNotEmpty() }
    }
    // Preferir coincidencia exacta si ya existía duplicado histórico; si no, primera coincidencia case-insensitive.
    cleanedExisting.firstOrNull { it == trimmed }?.let { return it }
    cleanedExisting.firstOrNull { it.equals(trimmed, ignoreCase = true) }?.let { return it }
    return trimmed
  }
}
