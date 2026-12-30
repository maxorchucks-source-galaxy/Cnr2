package com.example.domain

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

data class NiceYAxisScale(
  val ticksAscending: List<Double>,
  val step: Double,
  val maxAxisValue: Double
) {
  val ticksDescending: List<Double>
    get() = ticksAscending.asReversed()

  val intervalCount: Int
    get() = (ticksAscending.size - 1).coerceAtLeast(1)

  fun formattedLabelsDescending(hideAmounts: Boolean = false): List<String> =
    if (hideAmounts) {
      List(ticksDescending.size) { ChartScaleFormatter.MASKED_Y_AXIS_LABEL }
    } else {
      ticksDescending.map { ChartScaleFormatter.formatCompactCurrency(it) }
    }
}

data class TrendLegendItem<T>(
  val category: String,
  val color: T
)

/**
 * Funciones puras para escala redonda ("bonita") del eje Y, formato compacto de moneda
 * y construcción de entradas de leyenda sin recortes para Tendencias.
 */
object ChartScaleFormatter {

  const val MASKED_Y_AXIS_LABEL = "••••••"

  private val NICE_STEP_FACTORS = listOf(1.0, 2.0, 2.5, 5.0, 10.0)

  fun computeNiceYAxisScale(
    maxVisibleValue: Double,
    preferredIntervals: IntRange = 3..4
  ): NiceYAxisScale {
    if (!maxVisibleValue.isFinite() || maxVisibleValue <= 0.0) {
      return NiceYAxisScale(
        ticksAscending = listOf(0.0, 100.0, 200.0, 300.0),
        step = 100.0,
        maxAxisValue = 300.0
      )
    }

    val safeMinInterval = preferredIntervals.first.coerceAtLeast(2)
    val safeMaxInterval = preferredIntervals.last.coerceAtLeast(safeMinInterval)

    var bestIntervals = safeMinInterval
    var bestStep = 0.0
    var bestTop = Double.POSITIVE_INFINITY

    for (intervals in safeMinInterval..safeMaxInterval) {
      val rawStep = maxVisibleValue / intervals.toDouble()
      if (!rawStep.isFinite() || rawStep <= 0.0) continue

      val exponent = floor(log10(rawStep))
      val magnitude = 10.0.pow(exponent)
      val fraction = rawStep / magnitude

      var chosenFactor = NICE_STEP_FACTORS.firstOrNull { it >= fraction - 1e-9 } ?: 10.0
      var step = normalizeFloatingStep(chosenFactor * magnitude)
      var top = normalizeFloatingStep(step * intervals.toDouble())

      if (top + 1e-9 < maxVisibleValue) {
        val nextIdx = NICE_STEP_FACTORS.indexOf(chosenFactor) + 1
        chosenFactor = if (nextIdx < NICE_STEP_FACTORS.size) NICE_STEP_FACTORS[nextIdx] else 10.0
        step = normalizeFloatingStep(chosenFactor * magnitude)
        top = normalizeFloatingStep(step * intervals.toDouble())
      }

      val waste = top - maxVisibleValue
      val currentBestWaste = bestTop - maxVisibleValue
      if (bestStep <= 0.0 || waste + 1e-6 < currentBestWaste) {
        bestIntervals = intervals
        bestStep = step
        bestTop = top
      }
    }

    if (bestStep <= 0.0 || !bestTop.isFinite()) {
      return NiceYAxisScale(
        ticksAscending = listOf(0.0, 100.0, 200.0, 300.0),
        step = 100.0,
        maxAxisValue = 300.0
      )
    }

    val ticks = (0..bestIntervals).map { idx ->
      if (idx == 0) 0.0 else normalizeFloatingStep(bestStep * idx.toDouble())
    }
    return NiceYAxisScale(
      ticksAscending = ticks,
      step = bestStep,
      maxAxisValue = ticks.last()
    )
  }

  private fun normalizeFloatingStep(value: Double): Double {
    if (value <= 0.0) return 0.0
    val exponent = floor(log10(value))
    val scale = 10.0.pow(exponent - 4.0)
    return (value / scale).roundToLong().toDouble() * scale
  }

  fun formatCompactCurrency(amount: Double): String {
    if (!amount.isFinite() || abs(amount) < 0.005) return "$0"
    val sign = if (amount < 0.0) "-" else ""
    val absVal = abs(amount)

    if (absVal >= 1_000_000.0) {
      return formatScaledUnit(sign, absVal / 1_000_000.0, "M")
    }

    if (absVal >= 1_000.0) {
      val kRoundedTenths = (absVal / 100.0).roundToLong() // décimas de millar
      if (kRoundedTenths >= 10_000L) {
        return formatScaledUnit(sign, absVal / 1_000_000.0, "M")
      }
      return formatScaledTenths(sign, kRoundedTenths, "mil")
    }

    val roundedCents = (absVal * 100.0).roundToLong()
    return if (roundedCents % 100L == 0L) {
      "$sign$${roundedCents / 100L}"
    } else if (roundedCents % 10L == 0L) {
      "$sign$${String.format(Locale.US, "%.1f", roundedCents / 100.0)}"
    } else {
      "$sign$${String.format(Locale.US, "%.2f", roundedCents / 100.0)}"
    }
  }

  private fun formatScaledUnit(sign: String, scaled: Double, suffix: String): String {
    val tenths = (scaled * 10.0).roundToLong()
    return formatScaledTenths(sign, tenths, suffix)
  }

  private fun formatScaledTenths(sign: String, tenths: Long, suffix: String): String {
    val whole = tenths / 10L
    val dec = tenths % 10L
    return if (dec == 0L) {
      "$sign$$whole $suffix"
    } else {
      "$sign$$whole.$dec $suffix"
    }
  }

  fun <T> buildTrendLegendItems(
    selectedCategories: List<String>,
    palette: List<T>
  ): List<TrendLegendItem<T>> {
    if (selectedCategories.isEmpty() || palette.isEmpty()) return emptyList()
    return selectedCategories
      .filter { it.isNotBlank() }
      .mapIndexed { idx, catName ->
        TrendLegendItem(
          category = catName,
          color = palette[idx % palette.size]
        )
      }
  }
}
