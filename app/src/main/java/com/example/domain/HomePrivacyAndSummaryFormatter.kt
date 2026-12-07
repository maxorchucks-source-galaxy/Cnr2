package com.example.domain

import androidx.compose.runtime.Immutable

/**
 * Helpers puros de formato para privacidad en Inicio, píldoras de resumen y barra superior (Ronda 1 / 6.2.5).
 * No modifica ninguna fórmula financiera ni cálculos de métricas.
 */
object HomePrivacyAndSummaryFormatter {

  const val MASKED_HOME_AMOUNT = "$ ••••••"
  const val FULL_APP_TITLE = "FlujoControl Pro"
  const val SHORT_APP_TITLE = "FlujoControl"

  @Immutable
  data class SummaryPillContent(
    val label: String,
    val amountText: String
  )

  fun formatHomeAmount(
    amount: Double,
    hideAmounts: Boolean,
    includeDecimals: Boolean = true
  ): String {
    if (hideAmounts) return MASKED_HOME_AMOUNT
    return if (includeDecimals) FinancialEngine.money(amount) else FinancialEngine.money0(amount)
  }

  fun formatLabeledHomeAmount(
    label: String,
    amount: Double,
    hideAmounts: Boolean,
    includeDecimals: Boolean = false
  ): String = "$label: ${formatHomeAmount(amount, hideAmounts, includeDecimals)}"

  fun buildSummaryPillContent(
    label: String,
    amount: Double,
    hideAmounts: Boolean
  ): SummaryPillContent = SummaryPillContent(
    label = label,
    amountText = formatHomeAmount(amount, hideAmounts = hideAmounts, includeDecimals = false)
  )

  fun composeSummaryPillText(
    label: String,
    amount: Double,
    hideAmounts: Boolean
  ): String {
    val content = buildSummaryPillContent(label, amount, hideAmounts)
    return "${content.label}\n${content.amountText}"
  }

  /**
   * Ajusta tamaño/etiqueta del título en TopAppBar para evitar cortes ("Fl...") en 360dp y 400dp.
   */
  fun resolveTopBarBrandTitle(
    availableWidthDp: Float,
    fontScale: Float = 1f
  ): Pair<String, Float> {
    val safeScale = fontScale.coerceAtLeast(1f)
    return when {
      availableWidthDp >= 165f * safeScale -> FULL_APP_TITLE to 15.5f
      availableWidthDp >= 122f * safeScale -> FULL_APP_TITLE to 13.5f
      else -> SHORT_APP_TITLE to 14f
    }
  }

  /**
   * Tamaño de fuente dinámico para cantidades de hasta 7+ dígitos dentro de píldoras compactas
   * sin truncar con "...".
   */
  fun resolvePillAmountFontSizeSp(amountText: String): Float = when {
    amountText.length >= 13 -> 11.5f
    amountText.length >= 11 -> 12.5f
    amountText.length >= 9 -> 13.5f
    else -> 14.5f
  }

  fun formatUnreadBellBadge(unreadCount: Int): String? = when {
    unreadCount <= 0 -> null
    unreadCount > 9 -> "9+"
    else -> unreadCount.toString()
  }
}
