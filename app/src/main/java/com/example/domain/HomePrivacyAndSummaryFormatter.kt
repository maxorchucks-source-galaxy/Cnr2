package com.example.domain

import androidx.compose.runtime.Immutable
import kotlin.math.min

/**
 * Helpers puros de formato para privacidad en Inicio, píldoras de resumen y barra superior (Ronda 1 / 6.2.5 / 6.2.31).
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

  /**
   * Formatea centavos exactos (`Cents`/`Long`) directamente mediante `Money.formatCents2`
   * o `Money.formatCents0`, sin pasar por `Double`.
   */
  fun formatHomeAmountCents(
    amountCents: Cents,
    hideAmounts: Boolean,
    includeDecimals: Boolean = true
  ): String {
    if (hideAmounts) return MASKED_HOME_AMOUNT
    return if (includeDecimals) Money.formatCents2(amountCents) else Money.formatCents0(amountCents)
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

  /**
   * Construye el contenido de la píldora de cabecera con centavos exactos sin redondear
   * ni pasar por `Double` (v6.2.31 §2).
   */
  fun buildSummaryPillContent(
    label: String,
    amountCents: Cents,
    hideAmounts: Boolean
  ): SummaryPillContent = SummaryPillContent(
    label = label,
    amountText = formatHomeAmountCents(amountCents, hideAmounts = hideAmounts, includeDecimals = true)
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
   * Tamaño de fuente dinámico para cantidades de hasta 7+ dígitos (incluyendo centavos y signo negativo)
   * dentro de píldoras compactas sin truncar con "...".
   */
  fun resolvePillAmountFontSizeSp(amountText: String): Float =
    resolvePillAmountFontSizeSp(amountText = amountText, availableWidthDp = 160f)

  fun resolvePillAmountFontSizeSp(
    amountText: String,
    availableWidthDp: Float
  ): Float {
    val base = when {
      amountText.length >= 15 -> 10.5f
      amountText.length >= 14 -> 11.0f
      amountText.length >= 12 -> 11.5f
      amountText.length >= 10 -> 12.5f
      amountText.length >= 8 -> 13.5f
      else -> 14.5f
    }
    val usableDp = (availableWidthDp - 20f).coerceAtLeast(80f)
    val maxByWidth = usableDp / (amountText.length.coerceAtLeast(1) * 0.62f)
    return min(base, maxByWidth).coerceIn(10.0f, 14.5f)
  }

  fun formatUnreadBellBadge(unreadCount: Int): String? = when {
    unreadCount <= 0 -> null
    unreadCount > 9 -> "9+"
    else -> unreadCount.toString()
  }
}
