package com.example.domain

import com.example.data.local.AccountEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class HtmlDonutSlice(
  val category: String,
  val amount: Double,
  val percentTenths: Int,
  val colorHex: String
) {
  val percent: Double
    get() = percentTenths / 10.0

  val formattedPercent: String
    get() = String.format(Locale.US, "%.1f%%", percent)
}

data class CategoryLinePoint(
  val bucketKey: String,
  val category: String,
  val amount: Double
)

data class CategoryLineChartData(
  val buckets: List<String>,
  val categories: List<String>,
  val seriesByCategory: Map<String, List<CategoryLinePoint>>
)

data class LiquidityProjectionRow(
  val label: String,
  val months: Int,
  val calculationBasis: String,
  val baseLiquidity: Double,
  val pendingObligationsDeduction: Double,
  val estimatedLiquidity: Double
)

object HtmlReportGenerator {

  const val CSP_HEADER =
    "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; object-src 'none'; base-uri 'none'; form-action 'none';"

  const val PROJECTION_CALCULATION_BASIS =
    "Flujo mensual constante menos pagos programados pendientes en el horizonte"

  private val REPORT_PALETTE = listOf(
    "#2563EB", "#10B981", "#F59E0B", "#EF4444",
    "#8B5CF6", "#EC4899", "#06B6D4", "#64748B",
    "#14B8A6", "#F97316", "#6366F1", "#84CC16"
  )

  fun computeDonutSlices(categoryAmounts: Map<String, Double>): List<HtmlDonutSlice> {
    val positiveEntries = categoryAmounts.entries
      .filter { it.value > 0.0 && it.value.isFinite() }
      .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
    if (positiveEntries.isEmpty()) return emptyList()

    val total = positiveEntries.sumOf { it.value }
    if (total <= 0.0) return emptyList()

    val rawTenths = positiveEntries.map { (it.value / total) * 1000.0 }
    val floors = rawTenths.map { floor(it).toInt() }.toMutableList()
    var remainder = 1000 - floors.sum()

    val rankedRemainders = rawTenths
      .mapIndexed { idx, exact -> idx to (exact - floors[idx]) }
      .sortedByDescending { it.second }

    var cursor = 0
    while (remainder > 0 && rankedRemainders.isNotEmpty()) {
      val idx = rankedRemainders[cursor % rankedRemainders.size].first
      floors[idx] += 1
      remainder -= 1
      cursor++
    }
    while (remainder < 0 && rankedRemainders.isNotEmpty()) {
      val idx = rankedRemainders[(rankedRemainders.size - 1) - (cursor % rankedRemainders.size)].first
      if (floors[idx] > 0) {
        floors[idx] -= 1
        remainder += 1
      }
      cursor++
    }

    return positiveEntries.mapIndexed { idx, entry ->
      HtmlDonutSlice(
        category = entry.key,
        amount = entry.value,
        percentTenths = floors[idx],
        colorHex = REPORT_PALETTE[idx % REPORT_PALETTE.size]
      )
    }
  }

  fun filterMovementsForReport(
    movements: List<MovementEntity>,
    startDate: String,
    endDate: String,
    selectedCategories: Set<String>? = null,
    query: String = ""
  ): List<MovementEntity> {
    val cleanQuery = query.trim().lowercase(Locale.getDefault())
    return movements.filter { m ->
      val inDate = m.date >= startDate && m.date <= endDate
      val inCategory = selectedCategories == null || m.category in selectedCategories
      val inSearch = cleanQuery.isEmpty() ||
        m.title.lowercase(Locale.getDefault()).contains(cleanQuery) ||
        m.category.lowercase(Locale.getDefault()).contains(cleanQuery)
      inDate && inCategory && inSearch
    }
  }

  fun computeBucketKey(dateIso: String, diffDays: Int): String {
    if (diffDays <= 14 && dateIso.length >= 10) return dateIso.substring(5)
    if (diffDays <= 730 && dateIso.length >= 7) return dateIso.substring(0, 7)
    return dateIso.take(4)
  }

  fun buildExpenseCategoryLineSeries(
    movements: List<MovementEntity>,
    startDate: String,
    endDate: String,
    selectedCategories: Set<String>? = null
  ): CategoryLineChartData {
    val diffDays = FinancialEngine.daysBetweenInclusive(startDate, endDate)
    val filtered = filterMovementsForReport(
      movements = movements,
      startDate = startDate,
      endDate = endDate,
      selectedCategories = selectedCategories
    ).filter { it.type == "EXPENSE" }

    if (filtered.isEmpty()) {
      return CategoryLineChartData(
        buckets = emptyList(),
        categories = emptyList(),
        seriesByCategory = emptyMap()
      )
    }

    val buckets = filtered.map { computeBucketKey(it.date, diffDays) }.distinct().sorted()
    val categoryTotals = linkedMapOf<String, Double>()
    val byBucketCat = hashMapOf<Pair<String, String>, Double>()

    filtered.forEach { m ->
      val cat = m.category.ifBlank { "Sin categoría" }
      val bucket = computeBucketKey(m.date, diffDays)
      categoryTotals[cat] = (categoryTotals[cat] ?: 0.0) + m.amount
      byBucketCat[bucket to cat] = (byBucketCat[bucket to cat] ?: 0.0) + m.amount
    }

    val sortedCategories = categoryTotals.entries
      .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
      .map { it.key }

    val seriesMap = linkedMapOf<String, List<CategoryLinePoint>>()
    sortedCategories.forEach { cat ->
      seriesMap[cat] = buckets.map { b ->
        CategoryLinePoint(
          bucketKey = b,
          category = cat,
          amount = byBucketCat[b to cat] ?: 0.0
        )
      }
    }

    return CategoryLineChartData(
      buckets = buckets,
      categories = sortedCategories,
      seriesByCategory = seriesMap
    )
  }

  fun buildLiquidityProjections(
    metrics: FinancialMetrics,
    obligations: List<ObligationEntity>,
    accounts: List<AccountEntity>,
    customHorizonMonths: Int? = null,
    referenceDateIso: String = FinancialEngine.todayISO()
  ): List<LiquidityProjectionRow> {
    val refDate = FinancialEngine.parseIsoDateOrNull(referenceDateIso) ?: FinancialEngine.todayLocalDate()
    val accountsById = accounts.associateBy { it.id }
    val monthlyNetFlow = metrics.incM - metrics.expM

    val horizons = mutableListOf(
      3 to "Proyección a 3 Meses",
      6 to "Proyección a 6 Meses",
      12 to "Proyección a 12 Meses (1 año)",
      24 to "Proyección a 24 Meses (2 años)",
      60 to "Proyección a 60 Meses (5 años)"
    )
    if (customHorizonMonths != null && customHorizonMonths > 0) {
      val unitLabel = if (customHorizonMonths == 1) "Mes" else "Meses"
      horizons.add(customHorizonMonths to "Proyección a $customHorizonMonths $unitLabel (Personalizado)")
    }

    return horizons.map { (months, label) ->
      val horizonEnd = refDate.plusMonths(months.toLong())
      var pendingCents = 0L
      for (ob in obligations) {
        if (ob.done || ob.isCutoffNotice) continue
        if (ob.type == "INCOME") continue
        if (ob.totalInstallments != null && (ob.paidInstallments ?: 0) >= ob.totalInstallments) continue

        val linkedAcc = ob.linkedAccountId?.let { accountsById[it] }
        if (FinancialEngine.isCreditCardMsiObligation(ob, linkedAcc)) continue
        if (FinancialEngine.isObligationPaidThisPeriod(ob, referenceDateIso, linkedAcc)) continue

        val unpaidDueIso = FinancialEngine.nextUnpaidDueDateIso(ob, referenceDateIso, linkedAcc)
        val unpaidDueDate = FinancialEngine.parseIsoDateOrNull(unpaidDueIso) ?: continue
        if (!unpaidDueDate.isAfter(horizonEnd)) {
          pendingCents += max(0L, ob.amountCents)
        }
      }

      val pendingPesos = pendingCents.toPesos()
      val baseLiquidity = metrics.liquid + (monthlyNetFlow * months.toDouble())
      LiquidityProjectionRow(
        label = label,
        months = months,
        calculationBasis = PROJECTION_CALCULATION_BASIS,
        baseLiquidity = baseLiquidity,
        pendingObligationsDeduction = pendingPesos,
        estimatedLiquidity = baseLiquidity - pendingPesos
      )
    }
  }

  fun generateExecutiveHtmlReport(
    userName: String,
    periodLabel: String,
    initialStartDate: String,
    initialEndDate: String,
    selectedAccountName: String,
    accounts: List<AccountEntity>,
    movements: List<MovementEntity>,
    metrics: FinancialMetrics,
    advice: List<AdviceItem>,
    obligations: List<ObligationEntity> = emptyList(),
    customHorizonMonths: Int? = null,
    referenceDateIso: String = FinancialEngine.todayISO()
  ): String {
    val accountMap = accounts.associateBy { it.id }

    val movJsonArray = org.json.JSONArray()
    movements.sortedWith(MovementTimeFormatter.RECENT_FIRST_COMPARATOR.reversed()).forEach { m ->
      val obj = org.json.JSONObject()
      obj.put("id", m.id)
      obj.put("date", m.date)
      val cleanTime = MovementTimeFormatter.sanitizeTimeOrNull(m.time)
      obj.put("time", cleanTime ?: "")
      obj.put("timeDisplay", MovementTimeFormatter.formatDisplayTime12h(cleanTime) ?: "")
      obj.put("type", m.type)
      obj.put("typeLabel", FinancialEngine.movementTypeLabel(m.type))
      obj.put("title", m.title)
      obj.put("category", m.category.ifBlank { "Sin categoría" })
      obj.put("accountName", accountMap[m.accountId]?.name ?: "Cuenta")
      obj.put("amount", m.amount)
      movJsonArray.put(obj)
    }

    // Prevent script breakouts or unescaped HTML tags inside the embedded JSON literal
    val safeJsonMovements = movJsonArray.toString()
      .replace("</", "<\\/")
      .replace("<", "\\u003c")
      .replace(">", "\\u003e")

    val projectionRows = buildLiquidityProjections(
      metrics = metrics,
      obligations = obligations,
      accounts = accounts,
      customHorizonMonths = customHorizonMonths,
      referenceDateIso = referenceDateIso
    )
    val projectionsHtml = buildString {
      projectionRows.forEach { row ->
        val pendingNote = if (row.pendingObligationsDeduction > 0.0) {
          " (pendientes: -${escapeHtml(FinancialEngine.money(row.pendingObligationsDeduction))})"
        } else {
          ""
        }
        append(
          """
          <tr>
            <td><strong>${escapeHtml(row.label)}</strong></td>
            <td>${escapeHtml(row.calculationBasis)}$pendingNote</td>
            <td class="text-right blue"><strong>${escapeHtml(FinancialEngine.money(row.estimatedLiquidity))}</strong></td>
          </tr>
          """.trimIndent()
        )
        appendLine()
      }
    }

    val tipsHtml = buildString {
      advice.forEach { tip ->
        val badgeColor = when (tip.level) {
          "danger" -> "#dc2626"
          "warn" -> "#d97706"
          "good" -> "#059669"
          else -> "#2563eb"
        }
        append(
          """
          <div class="advice-item" style="border-left: 4px solid $badgeColor;">
            <div class="advice-title">${escapeHtml(tip.title)}</div>
            <div class="advice-body">${escapeHtml(tip.body)}</div>
          </div>
          """.trimIndent()
        )
      }
    }

    val safeStartDate = escapeHtml(initialStartDate)
    val safeEndDate = escapeHtml(initialEndDate)

    return """
<!DOCTYPE html>
<html lang="es">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <meta http-equiv="Content-Security-Policy" content="$CSP_HEADER" />
  <meta name="referrer" content="no-referrer" />
  <title>Reporte Ejecutivo — FlujoControl Pro</title>
  <style>
    * { box-sizing: border-box; margin: 0; padding: 0; }
    body {
      background: #FFFFFF;
      color: #0F172A;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
      line-height: 1.5;
      padding: 28px;
      max-width: 1180px;
      margin: 0 auto;
    }
    .header {
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      border-bottom: 2px solid #0F172A;
      padding-bottom: 16px;
      margin-bottom: 20px;
      flex-wrap: wrap;
      gap: 12px;
    }
    .brand-title { font-size: 24px; font-weight: 800; color: #0F172A; letter-spacing: -0.5px; }
    .brand-sub { font-size: 13px; color: #475569; margin-top: 2px; }
    .toolbar {
      background: #F8FAFC;
      border: 1px solid #E2E8F0;
      border-radius: 12px;
      padding: 14px 16px;
      margin-bottom: 16px;
      display: flex;
      flex-wrap: wrap;
      gap: 12px;
      align-items: center;
      justify-content: space-between;
    }
    .cat-filter-card {
      background: #F8FAFC;
      border: 1px solid #E2E8F0;
      border-radius: 12px;
      padding: 12px 16px;
      margin-bottom: 22px;
    }
    .cat-filter-head {
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      align-items: center;
      gap: 8px;
      margin-bottom: 10px;
    }
    .cat-filter-title { font-size: 12px; font-weight: 700; color: #334155; text-transform: uppercase; }
    .cat-filter-list {
      display: flex;
      flex-wrap: wrap;
      gap: 8px;
    }
    .cat-chip {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      padding: 5px 10px;
      background: #FFFFFF;
      border: 1px solid #CBD5E1;
      border-radius: 999px;
      font-size: 12px;
      font-weight: 600;
      color: #0F172A;
      cursor: pointer;
    }
    .date-controls { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; }
    .date-controls label { font-size: 12px; font-weight: 700; color: #334155; }
    .date-controls input[type="date"], .search-input {
      border: 1px solid #CBD5E1;
      border-radius: 8px;
      padding: 6px 10px;
      font-size: 13px;
      background: #FFFFFF;
      color: #0F172A;
    }
    .btn {
      border: 1px solid #CBD5E1;
      background: #FFFFFF;
      color: #0F172A;
      padding: 6px 12px;
      border-radius: 8px;
      font-size: 12px;
      font-weight: 600;
      cursor: pointer;
    }
    .btn:hover { background: #F1F5F9; }
    .btn-primary {
      background: #2563EB;
      color: #FFFFFF;
      border-color: #2563EB;
    }
    .btn-primary:hover { background: #1D4ED8; }
    .badge-group {
      font-size: 12px;
      font-weight: 700;
      color: #1E40AF;
      background: #DBEAFE;
      padding: 4px 10px;
      border-radius: 999px;
    }
    .kpi-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(175px, 1fr));
      gap: 12px;
      margin-bottom: 24px;
    }
    .kpi-card {
      background: #FFFFFF;
      border: 1px solid #E2E8F0;
      border-radius: 12px;
      padding: 14px;
    }
    .kpi-label { font-size: 11px; font-weight: 700; text-transform: uppercase; color: #64748B; }
    .kpi-val { font-size: 20px; font-weight: 800; margin-top: 4px; }
    .kpi-sub { font-size: 11px; color: #64748B; margin-top: 2px; }
    .inc { color: #059669; }
    .exp { color: #DC2626; }
    .blue { color: #2563EB; }
    .charts-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(340px, 1fr));
      gap: 18px;
      margin-bottom: 24px;
    }
    .card {
      background: #FFFFFF;
      border: 1px solid #E2E8F0;
      border-radius: 12px;
      padding: 16px;
      margin-bottom: 20px;
    }
    .card-title {
      font-size: 15px;
      font-weight: 800;
      color: #0F172A;
      margin-bottom: 12px;
      display: flex;
      justify-content: space-between;
      align-items: center;
      flex-wrap: wrap;
      gap: 8px;
    }
    canvas { width: 100%; height: 270px; display: block; }
    #lineCanvas { height: 290px; cursor: crosshair; }
    .donut-wrap {
      display: flex;
      flex-wrap: wrap;
      gap: 14px;
      align-items: center;
    }
    .donut-wrap canvas {
      width: 240px;
      height: 240px;
      flex: 0 0 auto;
    }
    .donut-legend {
      flex: 1 1 210px;
      display: flex;
      flex-direction: column;
      gap: 6px;
      max-height: 240px;
      overflow-y: auto;
    }
    .legend-row {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 8px;
      font-size: 12px;
      border-bottom: 1px solid #F1F5F9;
      padding-bottom: 4px;
    }
    .legend-left {
      display: flex;
      align-items: center;
      gap: 6px;
      min-width: 0;
    }
    .legend-dot {
      width: 10px;
      height: 10px;
      border-radius: 999px;
      flex: 0 0 auto;
    }
    .legend-name {
      font-weight: 600;
      color: #0F172A;
      word-break: break-word;
    }
    .legend-val {
      font-weight: 700;
      color: #334155;
      white-space: nowrap;
    }
    .line-tooltip {
      margin-top: 8px;
      padding: 8px 12px;
      border-radius: 8px;
      background: #EFF6FF;
      border: 1px solid #BFDBFE;
      font-size: 12px;
      font-weight: 600;
      color: #1E3A8A;
      min-height: 34px;
      display: flex;
      align-items: center;
    }
    .line-legend {
      margin-top: 10px;
      display: flex;
      flex-wrap: wrap;
      gap: 8px 14px;
    }
    .line-legend-item {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      font-size: 12px;
      font-weight: 600;
      color: #1E293B;
    }
    .two-col {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
      gap: 18px;
      margin-bottom: 20px;
    }
    .advice-item {
      background: #F8FAFC;
      padding: 10px 12px;
      border-radius: 8px;
      margin-bottom: 8px;
      border: 1px solid #E2E8F0;
    }
    .advice-title { font-size: 13px; font-weight: 700; color: #0F172A; }
    .advice-body { font-size: 12px; color: #475569; margin-top: 2px; }
    table {
      width: 100%;
      border-collapse: collapse;
      font-size: 13px;
    }
    th, td {
      border-bottom: 1px solid #E2E8F0;
      padding: 9px 8px;
      text-align: left;
    }
    th {
      font-size: 11px;
      text-transform: uppercase;
      color: #475569;
      background: #F8FAFC;
      font-weight: 700;
    }
    tfoot td {
      background: #F8FAFC;
      font-weight: 800;
      border-top: 2px solid #CBD5E1;
    }
    .text-right { text-align: right; }
    @media print {
      .no-print { display: none !important; }
      body { padding: 10px; }
      .card { break-inside: avoid; }
    }
  </style>
</head>
<body>
  <div class="header">
    <div>
      <div class="brand-title">FlujoControl Pro — Reporte Financiero Ejecutivo</div>
      <div class="brand-sub">Titular: ${escapeHtml(userName.ifBlank { "Usuario Principal" })} • Cuenta: ${escapeHtml(selectedAccountName)} • Periodo base: ${escapeHtml(periodLabel)}</div>
    </div>
    <div style="text-align: right;">
      <div style="font-size: 12px; color: #475569;">Generado el ${escapeHtml(FinancialEngine.todayISO())}</div>
      <button class="btn btn-primary no-print" style="margin-top: 6px;" onclick="window.print()">Imprimir / Guardar PDF</button>
    </div>
  </div>

  <div class="toolbar no-print">
    <div class="date-controls">
      <label>Desde:</label>
      <input type="date" id="startDate" value="$safeStartDate" onchange="updateReport()" />
      <label>Hasta:</label>
      <input type="date" id="endDate" value="$safeEndDate" onchange="updateReport()" />
      <span id="groupingBadge" class="badge-group">Agrupación automática</span>
    </div>
    <div class="date-controls">
      <button class="btn" onclick="quickRange(30)">Últimos 30 días</button>
      <button class="btn" onclick="quickRange(90)">Últimos 90 días</button>
      <button class="btn" onclick="quickYear(0)">Año actual</button>
      <button class="btn" onclick="quickYear(-1)">Año anterior</button>
      <button class="btn" onclick="quickAll()">Todo el historial</button>
    </div>
  </div>

  <div class="cat-filter-card no-print">
    <div class="cat-filter-head">
      <span class="cat-filter-title">Filtrar por categorías</span>
      <div class="date-controls">
        <button class="btn" onclick="toggleAllCategories(true)">Seleccionar todas</button>
        <button class="btn" onclick="toggleAllCategories(false)">Ninguna</button>
      </div>
    </div>
    <div id="categoryFilterList" class="cat-filter-list"></div>
  </div>

  <div class="kpi-grid">
    <div class="kpi-card">
      <div class="kpi-label">Ingresos del Rango</div>
      <div class="kpi-val inc" id="kpiInc">$0.00</div>
      <div class="kpi-sub">Entradas registradas</div>
    </div>
    <div class="kpi-card">
      <div class="kpi-label">Gastos del Rango</div>
      <div class="kpi-val exp" id="kpiExp">$0.00</div>
      <div class="kpi-sub">Salidas y cargos</div>
    </div>
    <div class="kpi-card">
      <div class="kpi-label">Balance Neto</div>
      <div class="kpi-val blue" id="kpiNet">$0.00</div>
      <div class="kpi-sub" id="kpiSavRate">Tasa ahorro: 0%</div>
    </div>
    <div class="kpi-card">
      <div class="kpi-label">Liquidez Disponible</div>
      <div class="kpi-val inc">${escapeHtml(FinancialEngine.money(metrics.liquid))}</div>
      <div class="kpi-sub">Deuda Total: ${escapeHtml(FinancialEngine.money(metrics.debt))}</div>
    </div>
    <div class="kpi-card">
      <div class="kpi-label">Salud Financiera</div>
      <div class="kpi-val blue">${metrics.score}/100</div>
      <div class="kpi-sub">Uso TDC: ${metrics.displayUtilization.roundToInt()}%</div>
    </div>
  </div>

  <div class="charts-grid">
    <div class="card">
      <div class="card-title">
        <span>1. Flujo de Ingresos vs Gastos (Barras)</span>
      </div>
      <canvas id="barCanvas" width="540" height="270"></canvas>
    </div>
    <div class="card">
      <div class="card-title">
        <span>2. Distribución por Categoría (Dona)</span>
        <select id="donutMode" class="btn no-print" onchange="updateReport()">
          <option value="EXPENSE">Ver Gastos</option>
          <option value="INCOME">Ver Ingresos</option>
        </select>
      </div>
      <div class="donut-wrap">
        <canvas id="donutCanvas" width="240" height="240"></canvas>
        <div id="donutLegend" class="donut-legend"></div>
      </div>
    </div>
  </div>

  <div class="card">
    <div class="card-title">
      <span>3. Curva de Evolución Financiera (Totales y Categorías de Gasto)</span>
    </div>
    <canvas id="lineCanvas" width="960" height="290"></canvas>
    <div id="lineTooltip" class="line-tooltip">Toca o pasa el cursor sobre un punto para ver fecha, categoría y cantidad.</div>
    <div id="lineLegend" class="line-legend"></div>
  </div>

  <div class="two-col">
    <div class="card">
      <div class="card-title">Proyecciones de Liquidez</div>
      <table>
        <thead>
          <tr><th>Horizonte</th><th>Cálculo Base</th><th class="text-right">Liquidez Estimada</th></tr>
        </thead>
        <tbody>
          <tr>
            <td><strong>Actual (Hoy)</strong></td>
            <td>Efectivo + Débito activo</td>
            <td class="text-right inc"><strong>${escapeHtml(FinancialEngine.money(metrics.liquid))}</strong></td>
          </tr>
          <tr>
            <td><strong>Fin de mes (14 días)</strong></td>
            <td>Considerando pagos programados</td>
            <td class="text-right"><strong>${escapeHtml(FinancialEngine.money(metrics.projectedEOM))}</strong></td>
          </tr>
          $projectionsHtml
        </tbody>
      </table>
    </div>

    <div class="card">
      <div class="card-title">Diagnóstico y Consejos Financieros</div>
      $tipsHtml
    </div>
  </div>

  <div class="card">
    <div class="card-title">Desglose Analítico por Categoría (Rango Seleccionado)</div>
    <table>
      <thead>
        <tr>
          <th>Categoría</th>
          <th>Tipo</th>
          <th class="text-right">Monto</th>
          <th class="text-right">% del Total</th>
        </tr>
      </thead>
      <tbody id="catTableBody"></tbody>
      <tfoot id="catTableFoot"></tfoot>
    </table>
  </div>

  <div class="card">
    <div class="card-title">
      <span>Historial Detallado de Movimientos (<span id="movCount">0</span>)</span>
      <input type="text" id="searchBox" class="search-input no-print" placeholder="Buscar concepto, cuenta o categoría..." oninput="updateReport()" />
    </div>
    <table>
      <thead>
        <tr>
          <th>Fecha</th>
          <th>Concepto</th>
          <th>Categoría</th>
          <th>Cuenta</th>
          <th>Tipo</th>
          <th class="text-right">Monto</th>
        </tr>
      </thead>
      <tbody id="movTableBody"></tbody>
    </table>
  </div>

  <script>
    const RAW_MOVEMENTS = $safeJsonMovements;
    const COLORS = ["#2563EB", "#10B981", "#F59E0B", "#EF4444", "#8B5CF6", "#EC4899", "#06B6D4", "#64748B", "#14B8A6", "#F97316", "#6366F1", "#84CC16"];
    const CAT_LINE_COLORS = ["#F59E0B", "#8B5CF6", "#EC4899", "#06B6D4", "#F97316", "#14B8A6", "#6366F1", "#84CC16", "#D946EF", "#0EA5E9"];
    const ALL_CATEGORIES = Array.from(new Set(RAW_MOVEMENTS.map(m => m.category || "Sin categoría"))).sort((a, b) => a.localeCompare(b, "es"));
    let selectedCategories = new Set(ALL_CATEGORIES);
    let lastLineHitPoints = [];

    function fmtMoney(n) {
      const sign = n < 0 ? "-" : "";
      return sign + "$" + Math.abs(n).toLocaleString("es-MX", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
    }

    function fmtCompact(amount) {
      if (!isFinite(amount) || Math.abs(amount) < 0.005) return "$0";
      const sign = amount < 0 ? "-" : "";
      const absVal = Math.abs(amount);
      if (absVal >= 1000000) {
        const tenths = Math.round((absVal / 1000000) * 10);
        const w = Math.floor(tenths / 10), d = tenths % 10;
        return sign + "$" + w + (d === 0 ? "" : "." + d) + " M";
      }
      if (absVal >= 1000) {
        const kTenths = Math.round(absVal / 100);
        if (kTenths >= 10000) {
          const tenths = Math.round((absVal / 1000000) * 10);
          const w = Math.floor(tenths / 10), d = tenths % 10;
          return sign + "$" + w + (d === 0 ? "" : "." + d) + " M";
        }
        const w = Math.floor(kTenths / 10), d = kTenths % 10;
        return sign + "$" + w + (d === 0 ? "" : "." + d) + " mil";
      }
      const cents = Math.round(absVal * 100);
      if (cents % 100 === 0) return sign + "$" + (cents / 100);
      if (cents % 10 === 0) return sign + "$" + (cents / 100).toFixed(1);
      return sign + "$" + (cents / 100).toFixed(2);
    }

    function computeNiceScale(maxVal, minVal) {
      const safeMin = minVal < 0 ? minVal : 0;
      const safeMax = Math.max(maxVal, 1);
      const span = Math.max(1, safeMax - safeMin);
      const factors = [1, 2, 2.5, 5, 10];
      let bestStep = 100, bestTop = 300, bestBottom = 0, bestCount = 4;

      for (let intervals = 3; intervals <= 4; intervals++) {
        const rawStep = span / intervals;
        const exp = Math.floor(Math.log10(rawStep));
        const mag = Math.pow(10, exp);
        const frac = rawStep / mag;
        let factor = factors.find(f => f >= frac - 1e-9) || 10;
        let step = factor * mag;
        let bottom = safeMin < 0 ? Math.floor(safeMin / step) * step : 0;
        let top = bottom + step * intervals;
        if (top + 1e-9 < safeMax) {
          const nextIdx = factors.indexOf(factor) + 1;
          factor = nextIdx < factors.length ? factors[nextIdx] : 10;
          step = factor * mag;
          bottom = safeMin < 0 ? Math.floor(safeMin / step) * step : 0;
          top = bottom + step * intervals;
        }
        if (intervals === 3 || (top - bottom) < (bestTop - bestBottom)) {
          bestStep = step;
          bestBottom = bottom;
          bestTop = top;
          bestCount = intervals;
        }
      }
      const ticks = [];
      for (let i = 0; i <= bestCount; i++) {
        ticks.push(bestBottom + bestStep * i);
      }
      return { ticks, min: bestBottom, max: Math.max(bestBottom + 1, bestTop) };
    }

    function computePercentTenths(entries) {
      const total = entries.reduce((acc, x) => acc + Math.max(0, x[1]), 0);
      if (total <= 0) return entries.map(() => 0);
      const exacts = entries.map(x => (Math.max(0, x[1]) / total) * 1000);
      const floors = exacts.map(v => Math.floor(v));
      let rem = 1000 - floors.reduce((a, b) => a + b, 0);
      const order = exacts.map((v, idx) => ({ idx, frac: v - floors[idx] })).sort((a, b) => b.frac - a.frac);
      let cursor = 0;
      while (rem > 0 && order.length > 0) {
        floors[order[cursor % order.length].idx] += 1;
        rem--;
        cursor++;
      }
      return floors;
    }

    function initCategoryFilter() {
      const container = document.getElementById("categoryFilterList");
      container.replaceChildren();
      ALL_CATEGORIES.forEach(cat => {
        const label = document.createElement("label");
        label.className = "cat-chip";

        const cb = document.createElement("input");
        cb.type = "checkbox";
        cb.className = "cat-checkbox";
        cb.value = cat;
        cb.checked = selectedCategories.has(cat);
        cb.addEventListener("change", () => {
          if (cb.checked) selectedCategories.add(cat);
          else selectedCategories.delete(cat);
          updateReport();
        });

        const span = document.createElement("span");
        span.textContent = cat;

        label.append(cb, span);
        container.appendChild(label);
      });
    }

    function toggleAllCategories(selectAll) {
      selectedCategories = selectAll ? new Set(ALL_CATEGORIES) : new Set();
      document.querySelectorAll(".cat-checkbox").forEach(cb => {
        cb.checked = selectAll;
      });
      updateReport();
    }

    function quickRange(days) {
      const end = new Date();
      const start = new Date();
      start.setDate(end.getDate() - days);
      document.getElementById("startDate").value = start.toISOString().slice(0, 10);
      document.getElementById("endDate").value = end.toISOString().slice(0, 10);
      updateReport();
    }

    function quickYear(offset) {
      const y = new Date().getFullYear() + offset;
      document.getElementById("startDate").value = y + "-01-01";
      document.getElementById("endDate").value = y + "-12-31";
      updateReport();
    }

    function quickAll() {
      if (RAW_MOVEMENTS.length === 0) return;
      document.getElementById("startDate").value = RAW_MOVEMENTS[0].date;
      document.getElementById("endDate").value = RAW_MOVEMENTS[RAW_MOVEMENTS.length - 1].date;
      updateReport();
    }

    function getBucketKey(dateStr, diffDays) {
      if (diffDays <= 14) return dateStr.slice(5);
      if (diffDays <= 62) {
        const d = new Date(dateStr + "T00:00:00");
        const day = d.getDay();
        d.setDate(d.getDate() - day);
        return "Sem " + d.toISOString().slice(5, 10);
      }
      if (diffDays <= 730) return dateStr.slice(0, 7);
      return dateStr.slice(0, 4);
    }

    function updateReport() {
      const s = document.getElementById("startDate").value || "2000-01-01";
      const e = document.getElementById("endDate").value || "2099-12-31";
      const q = (document.getElementById("searchBox").value || "").toLowerCase();
      const d1 = new Date(s + "T00:00:00");
      const d2 = new Date(e + "T00:00:00");
      const diffDays = Math.max(1, Math.round((d2 - d1) / 86400000) + 1);

      let groupLabel = "Agrupación mensual";
      if (diffDays <= 14) groupLabel = "Agrupación diaria (" + diffDays + "d)";
      else if (diffDays <= 62) groupLabel = "Agrupación semanal (" + diffDays + "d)";
      else if (diffDays <= 730) groupLabel = "Agrupación mensual (" + diffDays + "d)";
      else groupLabel = "Comparativa anual (" + diffDays + "d)";
      document.getElementById("groupingBadge").textContent = groupLabel;

      const filtered = RAW_MOVEMENTS.filter(m => {
        const cat = m.category || "Sin categoría";
        const inDate = m.date >= s && m.date <= e;
        const inCat = ALL_CATEGORIES.length === 0 || selectedCategories.has(cat);
        const inSearch = !q || m.title.toLowerCase().includes(q) || cat.toLowerCase().includes(q) || m.accountName.toLowerCase().includes(q);
        return inDate && inCat && inSearch;
      });

      let inc = 0, exp = 0;
      const buckets = {};
      const catExp = {}, catInc = {};

      filtered.forEach(m => {
        const k = getBucketKey(m.date, diffDays);
        const cat = m.category || "Sin categoría";
        if (!buckets[k]) buckets[k] = { inc: 0, exp: 0, catExp: {} };
        if (m.type === "INCOME") {
          inc += m.amount;
          buckets[k].inc += m.amount;
          catInc[cat] = (catInc[cat] || 0) + m.amount;
        } else if (m.type === "EXPENSE") {
          exp += m.amount;
          buckets[k].exp += m.amount;
          buckets[k].catExp[cat] = (buckets[k].catExp[cat] || 0) + m.amount;
          catExp[cat] = (catExp[cat] || 0) + m.amount;
        }
      });

      const net = inc - exp;
      const savRate = inc > 0 ? Math.round((net / inc) * 100) : 0;
      document.getElementById("kpiInc").textContent = fmtMoney(inc);
      document.getElementById("kpiExp").textContent = fmtMoney(exp);
      document.getElementById("kpiNet").textContent = fmtMoney(net);
      document.getElementById("kpiSavRate").textContent = "Tasa ahorro: " + savRate + "%";

      const keys = Object.keys(buckets).sort();
      drawBarChart(keys, buckets);
      const donutType = document.getElementById("donutMode").value;
      const activeCatMap = donutType === "INCOME" ? catInc : catExp;
      drawDonutChart(activeCatMap);
      const expenseCategories = Object.entries(catExp).sort((a, b) => b[1] - a[1]).map(x => x[0]);
      drawLineChart(keys, buckets, expenseCategories);

      // Category Table + Total Row — DOM safe (sin innerHTML con datos de usuario)
      const catBody = document.getElementById("catTableBody");
      const catFoot = document.getElementById("catTableFoot");
      catBody.replaceChildren();
      catFoot.replaceChildren();
      const activeCats = Object.entries(activeCatMap).filter(x => x[1] > 0).sort((a, b) => b[1] - a[1]);
      const tenthsList = computePercentTenths(activeCats);
      const totalCat = activeCats.reduce((acc, x) => acc + x[1], 0);
      activeCats.forEach(([cat, amt], idx) => {
        const pct = (tenthsList[idx] / 10).toFixed(1);
        const tr = document.createElement("tr");

        const tdCat = document.createElement("td");
        const strongCat = document.createElement("strong");
        strongCat.textContent = cat;
        tdCat.appendChild(strongCat);

        const tdType = document.createElement("td");
        tdType.textContent = donutType === "INCOME" ? "Ingreso" : "Gasto";

        const tdAmt = document.createElement("td");
        tdAmt.className = "text-right";
        tdAmt.textContent = fmtMoney(amt);

        const tdPct = document.createElement("td");
        tdPct.className = "text-right";
        tdPct.textContent = pct + "%";

        tr.append(tdCat, tdType, tdAmt, tdPct);
        catBody.appendChild(tr);
      });

      const footTr = document.createElement("tr");
      const footLabel = document.createElement("td");
      footLabel.textContent = "Total (" + activeCats.length + " categorías)";
      const footType = document.createElement("td");
      footType.textContent = donutType === "INCOME" ? "Ingresos" : "Gastos";
      const footAmt = document.createElement("td");
      footAmt.className = "text-right";
      footAmt.textContent = fmtMoney(totalCat);
      const footPct = document.createElement("td");
      footPct.className = "text-right";
      footPct.textContent = activeCats.length > 0 ? "100.0%" : "0.0%";
      footTr.append(footLabel, footType, footAmt, footPct);
      catFoot.appendChild(footTr);

      // Movements Table — DOM safe (sin innerHTML con datos de usuario)
      document.getElementById("movCount").textContent = String(filtered.length);
      const movBody = document.getElementById("movTableBody");
      movBody.replaceChildren();
      filtered.slice().reverse().forEach(m => {
        const isInc = m.type === "INCOME";
        const cls = isInc ? "inc" : (m.type === "EXPENSE" ? "exp" : "blue");
        const sign = isInc ? "+" : (m.type === "EXPENSE" ? "-" : "");
        const tr = document.createElement("tr");

        const tdDate = document.createElement("td");
        tdDate.textContent = m.timeDisplay ? (m.date + " • " + m.timeDisplay) : m.date;

        const tdTitle = document.createElement("td");
        const strongTitle = document.createElement("strong");
        strongTitle.textContent = m.title;
        tdTitle.appendChild(strongTitle);

        const tdCategory = document.createElement("td");
        tdCategory.textContent = m.category || "Sin categoría";

        const tdAccount = document.createElement("td");
        tdAccount.textContent = m.accountName;

        const tdType = document.createElement("td");
        tdType.textContent = m.typeLabel;

        const tdAmount = document.createElement("td");
        tdAmount.className = "text-right " + cls;
        const strongAmount = document.createElement("strong");
        strongAmount.textContent = sign + fmtMoney(m.amount);
        tdAmount.appendChild(strongAmount);

        tr.append(tdDate, tdTitle, tdCategory, tdAccount, tdType, tdAmount);
        movBody.appendChild(tr);
      });
    }

    function drawBarChart(keys, buckets) {
      const c = document.getElementById("barCanvas");
      const ctx = c.getContext("2d");
      ctx.clearRect(0, 0, c.width, c.height);
      if (keys.length === 0) return;

      const rawMax = Math.max(1, ...keys.map(k => Math.max(buckets[k].inc, buckets[k].exp)));
      const yScale = computeNiceScale(rawMax, 0);
      const padL = 62, padR = 14, padT = 26, padB = 34;
      const w = c.width - padL - padR;
      const h = c.height - padT - padB;

      // Eje Y con rejilla y cantidades
      ctx.font = "10px sans-serif";
      ctx.textBaseline = "middle";
      yScale.ticks.forEach(tick => {
        const ratio = (tick - yScale.min) / (yScale.max - yScale.min);
        const y = padT + h - ratio * h;
        ctx.strokeStyle = tick === 0 ? "#94A3B8" : "#E2E8F0";
        ctx.lineWidth = 1;
        ctx.beginPath();
        ctx.moveTo(padL, y);
        ctx.lineTo(c.width - padR, y);
        ctx.stroke();

        ctx.fillStyle = "#475569";
        ctx.textAlign = "right";
        ctx.fillText(fmtCompact(tick), padL - 6, y);
      });

      const step = w / keys.length;
      const showLabelsEvery = keys.length > 10 ? Math.ceil(keys.length / 8) : 1;

      keys.forEach((k, idx) => {
        const b = buckets[k];
        const groupCenter = padL + idx * step + step / 2;
        const bw = Math.max(5, Math.min(26, step * 0.34));
        const incX = groupCenter - bw - 1;
        const expX = groupCenter + 1;

        const incH = (b.inc / yScale.max) * h;
        const expH = (b.exp / yScale.max) * h;

        ctx.fillStyle = "#10B981";
        ctx.fillRect(incX, padT + h - incH, bw, incH);
        ctx.fillStyle = "#EF4444";
        ctx.fillRect(expX, padT + h - expH, bw, expH);

        // Cantidades encima de cada barra
        ctx.textAlign = "center";
        ctx.textBaseline = "bottom";
        ctx.font = "bold 9px sans-serif";
        if (b.inc > 0) {
          ctx.fillStyle = "#047857";
          ctx.fillText(fmtCompact(b.inc), incX + bw / 2, Math.max(11, padT + h - incH - 2));
        }
        if (b.exp > 0) {
          ctx.fillStyle = "#B91C1C";
          ctx.fillText(fmtCompact(b.exp), expX + bw / 2, Math.max(11, padT + h - expH - 2));
        }

        if (idx % showLabelsEvery === 0 || idx === keys.length - 1) {
          ctx.fillStyle = "#475569";
          ctx.font = "10px sans-serif";
          ctx.textBaseline = "top";
          ctx.fillText(k.length > 7 ? k.slice(-5) : k, groupCenter, padT + h + 8);
        }
      });
    }

    function drawDonutChart(catMap) {
      const c = document.getElementById("donutCanvas");
      const ctx = c.getContext("2d");
      const legendEl = document.getElementById("donutLegend");
      ctx.clearRect(0, 0, c.width, c.height);
      legendEl.replaceChildren();

      const entries = Object.entries(catMap).filter(x => x[1] > 0).sort((a, b) => b[1] - a[1]);
      const total = entries.reduce((acc, x) => acc + x[1], 0);
      if (total <= 0) {
        const empty = document.createElement("div");
        empty.className = "legend-name";
        empty.textContent = "Sin datos en las categorías seleccionadas.";
        legendEl.appendChild(empty);
        return;
      }

      const tenthsList = computePercentTenths(entries);
      let angle = -Math.PI / 2;
      const cx = c.width / 2, cy = c.height / 2, r = 98, innerR = 50;

      entries.forEach(([cat, val], idx) => {
        const slice = (val / total) * Math.PI * 2;
        const pctLabel = (tenthsList[idx] / 10).toFixed(1) + "%";
        const color = COLORS[idx % COLORS.length];

        ctx.beginPath();
        ctx.moveTo(cx, cy);
        ctx.arc(cx, cy, r, angle, angle + slice);
        ctx.closePath();
        ctx.fillStyle = color;
        ctx.fill();

        // Etiqueta dentro de la rebanada cuando cabe sin tapar vecinas
        if (slice >= 0.45) {
          const midAngle = angle + slice / 2;
          const labelR = (r + innerR) / 2;
          const lx = cx + Math.cos(midAngle) * labelR;
          const ly = cy + Math.sin(midAngle) * labelR;
          ctx.fillStyle = "#FFFFFF";
          ctx.textAlign = "center";
          ctx.textBaseline = "middle";
          ctx.font = "bold 10px sans-serif";
          ctx.fillText(pctLabel, lx, ly - 5);
          ctx.font = "9px sans-serif";
          ctx.fillText(fmtCompact(val), lx, ly + 6);
        }

        // Leyenda DOM segura con % y cantidad siempre visibles
        const row = document.createElement("div");
        row.className = "legend-row";
        const left = document.createElement("div");
        left.className = "legend-left";
        const dot = document.createElement("span");
        dot.className = "legend-dot";
        dot.style.backgroundColor = color;
        const nameSpan = document.createElement("span");
        nameSpan.className = "legend-name";
        nameSpan.textContent = cat;
        left.append(dot, nameSpan);

        const valSpan = document.createElement("span");
        valSpan.className = "legend-val";
        valSpan.textContent = pctLabel + " • " + fmtMoney(val);

        row.append(left, valSpan);
        legendEl.appendChild(row);

        angle += slice;
      });

      ctx.beginPath();
      ctx.arc(cx, cy, innerR, 0, Math.PI * 2);
      ctx.fillStyle = "#FFFFFF";
      ctx.fill();

      ctx.fillStyle = "#64748B";
      ctx.textAlign = "center";
      ctx.textBaseline = "middle";
      ctx.font = "bold 10px sans-serif";
      ctx.fillText("TOTAL", cx, cy - 8);
      ctx.fillStyle = "#0F172A";
      ctx.font = "bold 12px sans-serif";
      ctx.fillText(fmtCompact(total), cx, cy + 8);
    }

    function drawLineChart(keys, buckets, expenseCategories, highlightedPoint) {
      const c = document.getElementById("lineCanvas");
      const ctx = c.getContext("2d");
      const legendEl = document.getElementById("lineLegend");
      ctx.clearRect(0, 0, c.width, c.height);
      legendEl.replaceChildren();
      lastLineHitPoints = [];

      if (keys.length === 0) return;

      let rawMin = 0, rawMax = 1;
      keys.forEach(k => {
        const b = buckets[k];
        const net = b.inc - b.exp;
        rawMax = Math.max(rawMax, b.inc, b.exp, net);
        rawMin = Math.min(rawMin, net);
        expenseCategories.forEach(cat => {
          rawMax = Math.max(rawMax, b.catExp[cat] || 0);
        });
      });

      const yScale = computeNiceScale(rawMax, rawMin);
      const padL = 66, padR = 22, padT = 20, padB = 38;
      const w = c.width - padL - padR;
      const h = c.height - padT - padB;
      const rangeY = Math.max(1, yScale.max - yScale.min);

      // Rejilla y marcas eje Y
      ctx.font = "11px sans-serif";
      ctx.textBaseline = "middle";
      yScale.ticks.forEach(tick => {
        const y = padT + h - ((tick - yScale.min) / rangeY) * h;
        ctx.strokeStyle = Math.abs(tick) < 1e-6 ? "#94A3B8" : "#E2E8F0";
        ctx.lineWidth = 1;
        ctx.beginPath();
        ctx.moveTo(padL, y);
        ctx.lineTo(c.width - padR, y);
        ctx.stroke();

        ctx.fillStyle = "#475569";
        ctx.textAlign = "right";
        ctx.fillText(fmtCompact(tick), padL - 8, y);
      });

      // Marcas eje X (fechas/meses)
      const xLabelEvery = keys.length > 10 ? Math.ceil(keys.length / 8) : 1;
      keys.forEach((k, idx) => {
        const x = padL + (keys.length === 1 ? w / 2 : (idx / (keys.length - 1)) * w);
        ctx.strokeStyle = "#F1F5F9";
        ctx.beginPath();
        ctx.moveTo(x, padT);
        ctx.lineTo(x, padT + h);
        ctx.stroke();

        if (idx % xLabelEvery === 0 || idx === keys.length - 1) {
          ctx.fillStyle = "#475569";
          ctx.font = "11px sans-serif";
          ctx.textAlign = "center";
          ctx.textBaseline = "top";
          ctx.fillText(k, x, padT + h + 10);
        }
      });

      const allSeries = [
        { name: "Ingresos", color: "#10B981", width: 2.8, getVal: b => b.inc },
        { name: "Gastos", color: "#EF4444", width: 2.8, getVal: b => b.exp },
        { name: "Balance Neto", color: "#2563EB", width: 2.8, getVal: b => b.inc - b.exp }
      ];
      expenseCategories.forEach((cat, idx) => {
        allSeries.push({
          name: cat,
          color: CAT_LINE_COLORS[idx % CAT_LINE_COLORS.length],
          width: 2.0,
          getVal: b => b.catExp[cat] || 0
        });
      });

      allSeries.forEach(s => {
        ctx.beginPath();
        ctx.strokeStyle = s.color;
        ctx.lineWidth = s.width;
        const pts = [];
        keys.forEach((k, idx) => {
          const val = s.getVal(buckets[k]);
          const x = padL + (keys.length === 1 ? w / 2 : (idx / (keys.length - 1)) * w);
          const y = padT + h - ((val - yScale.min) / rangeY) * h;
          pts.push({ x, y, dateKey: k, category: s.name, amount: val, color: s.color });
          if (idx === 0) ctx.moveTo(x, y);
          else ctx.lineTo(x, y);
        });
        ctx.stroke();

        pts.forEach(pt => {
          lastLineHitPoints.push(pt);
          ctx.beginPath();
          ctx.arc(pt.x, pt.y, 3.5, 0, Math.PI * 2);
          ctx.fillStyle = pt.color;
          ctx.fill();
        });

        // Leyenda debajo de la gráfica (punto + nombre completo, sin texto sobre líneas)
        const item = document.createElement("div");
        item.className = "line-legend-item";
        const dot = document.createElement("span");
        dot.className = "legend-dot";
        dot.style.backgroundColor = s.color;
        const labelSpan = document.createElement("span");
        labelSpan.textContent = s.name;
        item.append(dot, labelSpan);
        legendEl.appendChild(item);
      });

      if (highlightedPoint) {
        ctx.beginPath();
        ctx.arc(highlightedPoint.x, highlightedPoint.y, 7, 0, Math.PI * 2);
        ctx.strokeStyle = highlightedPoint.color;
        ctx.lineWidth = 2.5;
        ctx.stroke();
      }
    }

    function handleLinePointer(ev) {
      const c = document.getElementById("lineCanvas");
      if (!c || lastLineHitPoints.length === 0) return;
      const rect = c.getBoundingClientRect();
      const clientX = ev.touches && ev.touches.length ? ev.touches[0].clientX : ev.clientX;
      const clientY = ev.touches && ev.touches.length ? ev.touches[0].clientY : ev.clientY;
      const scaleX = c.width / rect.width;
      const scaleY = c.height / rect.height;
      const px = (clientX - rect.left) * scaleX;
      const py = (clientY - rect.top) * scaleY;

      let nearest = null;
      let bestDist = Infinity;
      lastLineHitPoints.forEach(pt => {
        const d = Math.hypot(pt.x - px, pt.y - py);
        if (d < bestDist) {
          bestDist = d;
          nearest = pt;
        }
      });

      if (nearest && bestDist <= 38) {
        document.getElementById("lineTooltip").textContent =
          "Fecha: " + nearest.dateKey + " • Categoría: " + nearest.category + " • Cantidad: " + fmtMoney(nearest.amount);
        // Redibujar con punto resaltado usando el último estado
        const s = document.getElementById("startDate").value || "2000-01-01";
        const e = document.getElementById("endDate").value || "2099-12-31";
        const q = (document.getElementById("searchBox").value || "").toLowerCase();
        const d1 = new Date(s + "T00:00:00");
        const d2 = new Date(e + "T00:00:00");
        const diffDays = Math.max(1, Math.round((d2 - d1) / 86400000) + 1);
        const filtered = RAW_MOVEMENTS.filter(m => {
          const cat = m.category || "Sin categoría";
          return m.date >= s && m.date <= e && (ALL_CATEGORIES.length === 0 || selectedCategories.has(cat)) &&
            (!q || m.title.toLowerCase().includes(q) || cat.toLowerCase().includes(q) || m.accountName.toLowerCase().includes(q));
        });
        const buckets = {}, catExp = {};
        filtered.forEach(m => {
          const k = getBucketKey(m.date, diffDays);
          const cat = m.category || "Sin categoría";
          if (!buckets[k]) buckets[k] = { inc: 0, exp: 0, catExp: {} };
          if (m.type === "INCOME") buckets[k].inc += m.amount;
          else if (m.type === "EXPENSE") {
            buckets[k].exp += m.amount;
            buckets[k].catExp[cat] = (buckets[k].catExp[cat] || 0) + m.amount;
            catExp[cat] = (catExp[cat] || 0) + m.amount;
          }
        });
        const keys = Object.keys(buckets).sort();
        const expenseCategories = Object.entries(catExp).sort((a, b) => b[1] - a[1]).map(x => x[0]);
        drawLineChart(keys, buckets, expenseCategories, nearest);
      }
    }

    const lineCanvasEl = document.getElementById("lineCanvas");
    lineCanvasEl.addEventListener("mousemove", handleLinePointer);
    lineCanvasEl.addEventListener("click", handleLinePointer);
    lineCanvasEl.addEventListener("touchstart", handleLinePointer, { passive: true });

    initCategoryFilter();
    updateReport();
  </script>
</body>
</html>
    """.trimIndent()
  }

  fun escapeHtml(raw: String): String =
    raw
      .replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&#39;")
}
