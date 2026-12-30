package com.example.domain

import androidx.compose.runtime.Immutable
import com.example.data.local.AccountEntity
import com.example.data.local.MovementEntity
import kotlin.math.atan2
import kotlin.math.hypot

@Immutable
data class DashboardBarSelectionDetail(
  val index: Int,
  val ym: String,
  val label: String,
  val fullLabel: String,
  val incomeCents: Cents,
  val expenseCents: Cents,
  val netCents: Cents,
  val activitySharePct: Double,
  val movementCount: Int
)

@Immutable
data class DashboardDonutSlice(
  val label: String,
  val amountCents: Cents,
  val movementCount: Int
)

@Immutable
data class DashboardDonutSelectionDetail(
  val index: Int,
  val label: String,
  val amountCents: Cents,
  val percentage: Double,
  val movementCount: Int
)

@Immutable
data class CategoryDrilldownResult(
  val categoryName: String,
  val normalizedCategoryKey: String,
  val periodLabel: String,
  val dominantFlow: String,
  val accountFilterLabel: String,
  val movements: List<MovementEntity>,
  val totalCents: Cents,
  val movementCount: Int
)

/**
 * Helpers puros para interacción en gráficas del panel principal y drilldown del ranking
 * de categorías (v6.2.31). No altera ninguna fórmula financiera ni agrega horas ficticias.
 */
object InteractiveChartHelper {

  fun normalizeChartCategoryName(raw: String): String {
    val trimmed = raw.trim()
    return if (trimmed.isBlank() || trimmed.startsWith("Sin categor", ignoreCase = true)) {
      "Sin categoría"
    } else {
      trimmed
    }
  }

  fun formatMonthYearLabel(ym: String, fallbackLabel: String): String {
    if (ym.length >= 4 && fallbackLabel.isNotBlank()) {
      return "${fallbackLabel.replaceFirstChar { it.uppercase() }} ${ym.take(4)}"
    }
    return fallbackLabel.ifBlank { ym }
  }

  fun hitTestBarColumn(tapX: Float, canvasWidth: Float, barCount: Int): Int? {
    if (barCount <= 0 || canvasWidth <= 0f || tapX < 0f || tapX > canvasWidth) return null
    val slotWidth = canvasWidth / barCount.toFloat()
    return (tapX / slotWidth).toInt().coerceIn(0, barCount - 1)
  }

  fun buildDashboardBarSelection(
    months6: List<MonthBarData>,
    selectedIndex: Int?
  ): DashboardBarSelectionDetail? {
    if (selectedIndex == null || selectedIndex !in months6.indices) return null
    val item = months6[selectedIndex]
    val incCents = item.incCents
    val expCents = item.expCents
    val netCents = incCents - expCents
    val totalSemesterActivity = months6.sumOf { (it.incCents + it.expCents).coerceAtLeast(0L) }
    val itemActivity = (incCents + expCents).coerceAtLeast(0L)
    val sharePct = if (totalSemesterActivity > 0L) {
      ((itemActivity.toDouble() / totalSemesterActivity.toDouble()) * 100.0).coerceIn(0.0, 100.0)
    } else {
      0.0
    }
    return DashboardBarSelectionDetail(
      index = selectedIndex,
      ym = item.ym,
      label = item.label,
      fullLabel = formatMonthYearLabel(item.ym, item.label),
      incomeCents = incCents,
      expenseCents = expCents,
      netCents = netCents,
      activitySharePct = sharePct,
      movementCount = item.movementCount
    )
  }

  fun buildDashboardDonutSlices(metrics: FinancialMetrics): List<DashboardDonutSlice> {
    val rawPairs: List<Pair<String, Cents>> = if (metrics.byCatCents.isNotEmpty()) {
      metrics.byCatCents
    } else {
      metrics.byCat.map { it.first to it.second.toCents() }
    }
    val nonNegative = rawPairs.filter { it.second > 0L }
    if (nonNegative.isEmpty()) return emptyList()

    val counts = metrics.byCatCounts
    return if (nonNegative.size <= 6) {
      nonNegative.map { (cat, cents) ->
        DashboardDonutSlice(
          label = cat,
          amountCents = cents,
          movementCount = counts[cat] ?: 0
        )
      }
    } else {
      val first5 = nonNegative.take(5).map { (cat, cents) ->
        DashboardDonutSlice(
          label = cat,
          amountCents = cents,
          movementCount = counts[cat] ?: 0
        )
      }
      val rest = nonNegative.drop(5)
      val othersCents = rest.sumOf { it.second }
      val othersCount = rest.sumOf { counts[it.first] ?: 0 }
      first5 + DashboardDonutSlice(
        label = "Otros",
        amountCents = othersCents,
        movementCount = othersCount
      )
    }
  }

  fun hitTestDonutSlice(
    tapX: Float,
    tapY: Float,
    canvasWidth: Float,
    canvasHeight: Float,
    strokeWidthPx: Float,
    slices: List<DashboardDonutSlice>
  ): Int? {
    if (slices.isEmpty() || canvasWidth <= 0f || canvasHeight <= 0f) return null
    val totalCents = slices.sumOf { it.amountCents.coerceAtLeast(0L) }
    if (totalCents <= 0L) return null

    val cx = canvasWidth / 2f
    val cy = canvasHeight / 2f
    val dx = tapX - cx
    val dy = tapY - cy
    val radius = hypot(dx.toDouble(), dy.toDouble()).toFloat()

    val outerRadius = minOf(canvasWidth, canvasHeight) / 2f
    val innerRadius = (outerRadius - strokeWidthPx).coerceAtLeast(0f)
    val tolerance = (strokeWidthPx * 0.45f).coerceAtLeast(10f)
    if (radius < (innerRadius - tolerance).coerceAtLeast(0f) || radius > outerRadius + tolerance) {
      return null
    }

    val angleFromTop = (Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 90.0 + 360.0) % 360.0
    var cumulative = 0.0
    slices.forEachIndexed { idx, slice ->
      val sweep = (slice.amountCents.coerceAtLeast(0L).toDouble() / totalCents.toDouble()) * 360.0
      val next = cumulative + sweep
      if (angleFromTop >= cumulative && (angleFromTop < next || idx == slices.lastIndex)) {
        return idx
      }
      cumulative = next
    }
    return null
  }

  fun buildDashboardDonutSelection(
    slices: List<DashboardDonutSlice>,
    selectedIndex: Int?
  ): DashboardDonutSelectionDetail? {
    if (selectedIndex == null || selectedIndex !in slices.indices) return null
    val totalCents = slices.sumOf { it.amountCents.coerceAtLeast(0L) }
    if (totalCents <= 0L) return null
    val slice = slices[selectedIndex]
    val pct = ((slice.amountCents.coerceAtLeast(0L).toDouble() / totalCents.toDouble()) * 100.0)
      .coerceIn(0.0, 100.0)
    return DashboardDonutSelectionDetail(
      index = selectedIndex,
      label = slice.label,
      amountCents = slice.amountCents,
      percentage = pct,
      movementCount = slice.movementCount
    )
  }

  fun resolveCategoryDrilldownMovements(
    allMovements: List<MovementEntity>,
    accountsById: Map<String, AccountEntity>,
    startDate: String,
    endDate: String,
    selectedAccountId: String,
    selectedCategoryFlow: String,
    normalizedCategoryKey: String,
    categoryDisplayName: String,
    periodLabel: String,
    dominantFlow: String,
    filterByAccountId: String? = null
  ): CategoryDrilldownResult {
    val effectiveAccountId = filterByAccountId ?: selectedAccountId
    val matched = allMovements.filter { m ->
      val inAccount = effectiveAccountId == "ALL" ||
        m.accountId == effectiveAccountId ||
        m.toAccountId == effectiveAccountId
      if (!inAccount) return@filter false

      if (m.date < startDate || m.date > endDate) return@filter false

      val catMetric = FinancialEngine.categorizeForMetrics(m, accountsById)
      val inFlow = when (selectedCategoryFlow) {
        "EXPENSE" -> catMetric.countsAsExpense
        "INCOME" -> catMetric.kind == MetricsFlowKind.INCOME
        "TRANSFER" -> catMetric.kind == MetricsFlowKind.TRANSFER || catMetric.kind == MetricsFlowKind.SAVING
        else -> catMetric.kind != MetricsFlowKind.ADJUST
      }
      if (!inFlow) return@filter false

      val movCatKey = FinancialEngine.normalizeCategoryKey(normalizeChartCategoryName(m.category))
      movCatKey == normalizedCategoryKey
    }.sortedWith(compareByDescending<MovementEntity> { it.date }.thenByDescending { it.id })

    val totalCents = matched.sumOf { FinancialEngine.categorizeForMetrics(it, accountsById).amountCents }
    val accountFilterLabel = if (effectiveAccountId == "ALL") {
      "Todas las cuentas"
    } else {
      accountsById[effectiveAccountId]?.name ?: "Cuenta seleccionada"
    }

    return CategoryDrilldownResult(
      categoryName = categoryDisplayName,
      normalizedCategoryKey = normalizedCategoryKey,
      periodLabel = periodLabel,
      dominantFlow = dominantFlow,
      accountFilterLabel = accountFilterLabel,
      movements = matched,
      totalCents = totalCents,
      movementCount = matched.size
    )
  }
}
