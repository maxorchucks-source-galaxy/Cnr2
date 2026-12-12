package com.example.ui.screens

import android.view.ViewGroup
import com.example.data.local.AccountEntity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.example.data.local.MovementEntity
import com.example.domain.ChartScaleFormatter
import com.example.domain.FinancialEngine
import com.example.domain.MetricsFlowKind
import com.example.domain.toPesos
import com.example.ui.components.FlujoAccountDropdownSelector
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.components.FlujoSafeModalDialog
import com.example.ui.components.IconMapper
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.ui.theme.VioletAccent
import com.example.viewmodel.FlujoUiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private data class ChartBucket(
  val key: String,
  val label: String,
  val fullTitle: String,
  val income: Double,
  val expense: Double,
  val transfer: Double,
  val categoryAmounts: Map<String, Double>
) {
  val net: Double get() = income - expense
}

private data class CategoryRankItem(
  val name: String,
  val amount: Double,
  val count: Int,
  val dominantFlow: String // EXPENSE, INCOME, TRANSFER
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChartsScreen(
  state: FlujoUiState,
  onExportHtmlReport: (periodLabel: String, startDate: String, endDate: String, accountId: String) -> Unit,
  onShareHtmlReport: (periodLabel: String, startDate: String, endDate: String, accountId: String) -> Unit = { _, _, _, _ -> },
  onExportCsvReport: (List<MovementEntity>) -> Unit,
  onShareCsvReport: (List<MovementEntity>) -> Unit = {},
  onExportHtmlWithHorizon: ((periodLabel: String, startDate: String, endDate: String, accountId: String, customHorizonMonths: Int?) -> Unit)? = null,
  onShareHtmlWithHorizon: ((periodLabel: String, startDate: String, endDate: String, accountId: String, customHorizonMonths: Int?) -> Unit)? = null
) {
  val todayIso = remember { FinancialEngine.todayISO() }
  val default30DaysAgo = remember {
    val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -29) }
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.time)
  }

  var selectedPeriod by remember { mutableStateOf("MONTHLY") } // WEEKLY, MONTHLY, BIMONTHLY, SEMESTRAL, ANNUAL, CUSTOM
  var selectedAccountId by remember { mutableStateOf("ALL") }

  // 3 Main Report Views inspired by user screenshots:
  // "DATE_REPORT" -> Reportes por fecha (Barras + tarjetas por mes con Ingreso +, Gasto -, =)
  // "CATEGORY_REPORT" -> Reportes por categoría (Barras con % + Pastel/Dona con leyenda)
  // "CATEGORY_TRENDS" -> Tendencias en categorías (Lineal multicategoría + selector de 5+ categorías + acordeón mensual)
  var reportViewMode by remember { mutableStateOf("CATEGORY_REPORT") }
  // Sub-display inside CATEGORY_REPORT: "BOTH", "BARS", "DONUT"
  var categoryChartSubMode by remember { mutableStateOf("BOTH") }

  // 4-Flow selector for category ranking & trends: EXPENSE, INCOME, TRANSFER, ALL
  var selectedCategoryFlow by remember { mutableStateOf("EXPENSE") }

  // Multi-category selector modal state for CATEGORY_TRENDS (supports 5 or more categories)
  var showSelectCategoriesModal by remember { mutableStateOf(false) }
  var selectedTrendCategories by remember { mutableStateOf<Set<String>>(emptySet()) }
  val expandedPeriodKeys = remember { mutableStateMapOf<String, Boolean>() }

  // Fullscreen expanded chart mode (supports live portrait <-> landscape rotation cleanly):
  // null | "DATE_BARS" | "CATEGORY_DONUT" | "CATEGORY_BARS" | "CATEGORY_TRENDS"
  var expandedChartMode by rememberSaveable { mutableStateOf<String?>(null) }

  BackHandler(enabled = expandedChartMode != null) {
    expandedChartMode = null
  }

  var customStart by remember { mutableStateOf(default30DaysAgo) }
  var customEnd by remember { mutableStateOf(todayIso) }
  var pickingStartDate by remember { mutableStateOf(false) }
  var pickingEndDate by remember { mutableStateOf(false) }
  var pendingHtmlExportAction by remember { mutableStateOf<String?>(null) } // "SAVE" | "SHARE"
  var customHorizonInput by remember { mutableStateOf("") }

  // Calculate effective start & end dates for the active period
  val (effectiveStart, effectiveEnd) = remember(selectedPeriod, customStart, customEnd, todayIso) {
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val startCal = Calendar.getInstance()
    when (selectedPeriod) {
      "WEEKLY" -> {
        startCal.add(Calendar.DAY_OF_MONTH, -6)
        sdf.format(startCal.time) to todayIso
      }
      "MONTHLY" -> {
        startCal.set(Calendar.DAY_OF_MONTH, 1)
        sdf.format(startCal.time) to todayIso
      }
      "BIMONTHLY" -> {
        startCal.add(Calendar.MONTH, -1)
        startCal.set(Calendar.DAY_OF_MONTH, 1)
        sdf.format(startCal.time) to todayIso
      }
      "SEMESTRAL" -> {
        startCal.add(Calendar.MONTH, -5)
        startCal.set(Calendar.DAY_OF_MONTH, 1)
        sdf.format(startCal.time) to todayIso
      }
      "ANNUAL" -> {
        startCal.set(Calendar.MONTH, Calendar.JANUARY)
        startCal.set(Calendar.DAY_OF_MONTH, 1)
        sdf.format(startCal.time) to todayIso
      }
      else -> {
        val s = if (customStart <= customEnd) customStart else customEnd
        val e = if (customStart <= customEnd) customEnd else customStart
        s to e
      }
    }
  }

  // Number of days & automatic intelligent X-axis grouping
  val diffDays = remember(effectiveStart, effectiveEnd) {
    FinancialEngine.daysBetweenInclusive(effectiveStart, effectiveEnd)
  }

  val groupingModeLabel = remember(diffDays) {
    when {
      diffDays <= 14 -> "Agrupación diaria ($diffDays días)"
      diffDays <= 62 -> "Agrupación semanal ($diffDays días)"
      diffDays <= 730 -> "Agrupación mensual ($diffDays días)"
      else -> "Comparativa anual ($diffDays días)"
    }
  }

  // Filter movements by account and date range
  val filteredMovements = remember(state.movements, selectedAccountId, effectiveStart, effectiveEnd) {
    state.movements.filter { m ->
      val inAccount = selectedAccountId == "ALL" || m.accountId == selectedAccountId || m.toAccountId == selectedAccountId
      val inDate = m.date >= effectiveStart && m.date <= effectiveEnd
      inAccount && inDate
    }
  }

  val accountsById = remember(state.accounts) { state.accounts.associateBy { it.id } }

  val totalIncome = remember(filteredMovements, accountsById) {
    filteredMovements.sumOf {
      val cat = FinancialEngine.categorizeForMetrics(it, accountsById)
      if (cat.countsAsIncome) cat.amountCents.toPesos() else 0.0
    }
  }
  val totalExpense = remember(filteredMovements, accountsById) {
    filteredMovements.sumOf {
      val cat = FinancialEngine.categorizeForMetrics(it, accountsById)
      if (cat.countsAsExpense) cat.amountCents.toPesos() else 0.0
    }
  }
  val totalTransfer = remember(filteredMovements, accountsById) {
    filteredMovements.sumOf {
      val cat = FinancialEngine.categorizeForMetrics(it, accountsById)
      if (cat.countsAsTransfer || cat.countsAsSaving) cat.amountCents.toPesos() else 0.0
    }
  }
  val netBalance = totalIncome - totalExpense

  // Filter movements by active flow (EXPENSE, INCOME, TRANSFER, ALL)
  val flowFilteredMovements = remember(filteredMovements, selectedCategoryFlow, accountsById) {
    filteredMovements.filter { m ->
      val cat = FinancialEngine.categorizeForMetrics(m, accountsById)
      val role = cat.kind
      when (selectedCategoryFlow) {
        "EXPENSE" -> cat.countsAsExpense
        "INCOME" -> role == MetricsFlowKind.INCOME
        "TRANSFER" -> role == MetricsFlowKind.TRANSFER || role == MetricsFlowKind.SAVING
        else -> role != MetricsFlowKind.ADJUST // "ALL" (excludes internal reconciliation adjustments)
      }
    }
  }

  // Build time buckets (including per-category amounts per bucket for Trends!)
  val buckets = remember(filteredMovements, flowFilteredMovements, effectiveStart, effectiveEnd, diffDays, accountsById) {
    buildIntelligentBuckets(
      allMovements = filteredMovements,
      flowMovements = flowFilteredMovements,
      startDate = effectiveStart,
      endDate = effectiveEnd,
      diffDays = diffDays,
      accountsById = accountsById
    )
  }

  // Build ranked categories for the selected flow: EXPENSE, INCOME, TRANSFER, ALL
  val rankedCategories: List<CategoryRankItem> = remember(flowFilteredMovements, state.accountCategories, selectedAccountId, selectedCategoryFlow, accountsById) {
    val grouped = flowFilteredMovements.groupBy { m ->
      FinancialEngine.normalizeCategoryKey(normalizeCategoryName(m.category))
    }
    val list = grouped.map { (_, movList) ->
      val displayCatName = movList
        .groupingBy { normalizeCategoryName(it.category) }
        .eachCount()
        .maxByOrNull { it.value }?.key ?: "Sin categoría"
      val sum = movList.sumOf { FinancialEngine.categorizeForMetrics(it, accountsById).amountCents.toPesos() as Double }
      val expSum = movList.sumOf {
        val cat = FinancialEngine.categorizeForMetrics(it, accountsById)
        if (cat.countsAsExpense) cat.amountCents.toPesos() else 0.0
      }
      val incSum = movList.sumOf {
        val cat = FinancialEngine.categorizeForMetrics(it, accountsById)
        if (cat.countsAsIncome) cat.amountCents.toPesos() else 0.0
      }
      val trfSum = movList.sumOf {
        val cat = FinancialEngine.categorizeForMetrics(it, accountsById)
        if (cat.countsAsTransfer || cat.countsAsSaving) cat.amountCents.toPesos() else 0.0
      }
      val dom = when {
        incSum >= expSum && incSum >= trfSum && incSum > 0 -> "INCOME"
        trfSum >= expSum && trfSum >= incSum && trfSum > 0 -> "TRANSFER"
        else -> "EXPENSE"
      }
      CategoryRankItem(
        name = displayCatName,
        amount = sum,
        count = movList.size,
        dominantFlow = dom
      )
    }.sortedByDescending { it.amount }
    list
  }

  // All selectable categories for Trends (rankedCategories + accountCategories from manager)
  val allSelectableTrendCategories = remember(rankedCategories, state.accountCategories, selectedAccountId, selectedCategoryFlow) {
    val fromRanked = rankedCategories.map { it.name }
    val fromManager = state.accountCategories.filter { cat ->
      val matchAcc = selectedAccountId == "ALL" || cat.accountId == selectedAccountId
      val matchType = when (selectedCategoryFlow) {
        "INCOME" -> cat.type == "INCOME"
        "EXPENSE" -> cat.type == "EXPENSE"
        else -> true
      }
      matchAcc && matchType
    }.map { it.name }
    (fromRanked + fromManager + listOf("Sin categoría")).distinctBy { FinancialEngine.normalizeCategoryKey(it) }
  }

  // Initialize selectedTrendCategories automatically with up to top 5 active categories
  LaunchedEffect(rankedCategories, allSelectableTrendCategories) {
    val validCurrent = selectedTrendCategories.intersect(allSelectableTrendCategories.toSet())
    if (validCurrent.isEmpty()) {
      val defaultSelection = if (rankedCategories.isNotEmpty()) {
        rankedCategories.take(5).map { it.name }.toSet()
      } else {
        allSelectableTrendCategories.take(5).toSet()
      }
      selectedTrendCategories = defaultSelection
    }
  }

  val activeCategoryTotal = remember(rankedCategories) {
    rankedCategories.sumOf { it.amount }
  }

  // Map category names to custom icon names from accountCategories (prioritizing selectedAccountId)
  val customCatIconMap = remember(state.accountCategories, selectedAccountId) {
    val map = mutableMapOf<String, String>()
    state.accountCategories.forEach { cat ->
      if (!map.containsKey(cat.name) || cat.accountId == selectedAccountId) {
        map[cat.name] = cat.icon
      }
    }
    map
  }

  val flowOptions = listOf(
    "EXPENSE" to "Gastos",
    "INCOME" to "Ingresos",
    "TRANSFER" to "Transferencias",
    "ALL" to "Todos"
  )

  val periodOptions = listOf(
    "WEEKLY" to "Semanal",
    "MONTHLY" to "Mensual",
    "BIMONTHLY" to "Bimestral",
    "SEMESTRAL" to "Semestral",
    "ANNUAL" to "Anual",
    "CUSTOM" to "Personalizado"
  )

  val periodLabel = remember(selectedPeriod, effectiveStart, effectiveEnd) {
    val name = periodOptions.find { it.first == selectedPeriod }?.second ?: "Mensual"
    "$name ($effectiveStart a $effectiveEnd)"
  }

  val selectedAccountTitle = remember(selectedAccountId, state.accounts) {
    if (selectedAccountId == "ALL") {
      "Todas las cuentas (${state.accounts.size})"
    } else {
      state.accounts.find { it.id == selectedAccountId }?.name ?: "Cuenta seleccionada"
    }
  }

  val primaryAccent = MaterialTheme.colorScheme.primary
  val onPrimaryAccent = MaterialTheme.colorScheme.onPrimary

  val palette = remember(primaryAccent) {
    com.example.ui.theme.ChartSeriesPalette
  }

  val orderedSelectedCats = remember(selectedTrendCategories, allSelectableTrendCategories) {
    allSelectableTrendCategories.filter { it in selectedTrendCategories }
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    // 1. HEADER & EXPORT BUTTONS (.HTML & .CSV)
    item {
      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Column(modifier = Modifier.fillMaxWidth()) {
            Text(
              text = "Centro de Gráficos y Reportes",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.ExtraBold
            )
            Text(
              text = "Reportes por fecha, por categoría y tendencias multicategoría en tamaño compacto",
              fontSize = 12.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Button(
              onClick = {
                pendingHtmlExportAction = "SAVE"
              },
              colors = ButtonDefaults.buttonColors(
                containerColor = primaryAccent,
                contentColor = onPrimaryAccent
              ),
              modifier = Modifier
                .weight(1f)
                .testTag("export_html_report_button"),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
              Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Reporte Interactivo (.html)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
              onClick = { onExportCsvReport(filteredMovements) },
              modifier = Modifier
                .weight(1f)
                .testTag("export_csv_charts_button"),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
              Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Google Sheets (.csv)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedButton(
              onClick = {
                pendingHtmlExportAction = "SHARE"
              },
              modifier = Modifier
                .weight(1f)
                .testTag("share_html_report_button"),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
              Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Compartir HTML", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
              onClick = { onShareCsvReport(filteredMovements) },
              modifier = Modifier
                .weight(1f)
                .testTag("share_csv_charts_button"),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
            ) {
              Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Compartir CSV", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
          }
        }
      }
    }

    // 2. 3-VIEW SELECTOR (POR FECHA | POR CATEGORÍA | TENDENCIAS EN CATEGORÍAS)
    item {
      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(12.dp)
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = "Selecciona el tipo de reporte visual:",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            val reportTabs = listOf(
              Triple("DATE_REPORT", "Reportes por fecha", Icons.Default.BarChart),
              Triple("CATEGORY_REPORT", "Reportes por categoría", Icons.Default.DonutLarge),
              Triple("CATEGORY_TRENDS", "Tendencias en categorías", Icons.Default.ShowChart)
            )
            reportTabs.forEach { (modeKey, modeLabel, modeIcon) ->
              val isSelected = reportViewMode == modeKey
              Surface(
                modifier = Modifier
                  .weight(1f)
                  .clickable { reportViewMode = modeKey }
                  .testTag("report_view_tab_$modeKey"),
                shape = RoundedCornerShape(14.dp),
                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(
                  width = if (isSelected) 1.5.dp else 1.dp,
                  color = if (isSelected) primaryAccent else MaterialTheme.colorScheme.outlineVariant
                )
              ) {
                Column(
                  modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                  Icon(
                    imageVector = modeIcon,
                    contentDescription = null,
                    tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                  )
                  Text(
                    text = modeLabel,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    textAlign = TextAlign.Center,
                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                  )
                }
              }
            }
          }
        }
      }
    }

    // 3. PERIOD SELECTOR, ACCOUNT FILTER & FLOW FILTER
    item {
      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(14.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Text("Periodo y cuenta de análisis", fontSize = 12.sp, fontWeight = FontWeight.Bold)
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            periodOptions.chunked(3).forEach { rowOptions ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                rowOptions.forEach { (key, label) ->
                  val isSelected = selectedPeriod == key
                  Surface(
                    modifier = Modifier
                      .weight(1f)
                      .clickable { selectedPeriod = key },
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(
                      1.dp,
                      if (isSelected) primaryAccent else MaterialTheme.colorScheme.outlineVariant
                    )
                  ) {
                    Box(
                      modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                      contentAlignment = Alignment.Center
                    ) {
                      Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                      )
                    }
                  }
                }
              }
            }
          }

          if (selectedPeriod == "CUSTOM") {
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
              border = BorderStroke(1.dp, BluePrimaryDark.copy(alpha = 0.5f))
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Text(
                    text = "Calendario Personalizado",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = BluePrimaryDark
                  )
                  Text(
                    text = groupingModeLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = BluePrimaryDark
                  )
                }

                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                  OutlinedButton(
                    onClick = { pickingStartDate = true },
                    modifier = Modifier.weight(1f)
                  ) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Desde: $customStart", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                  }

                  OutlinedButton(
                    onClick = { pickingEndDate = true },
                    modifier = Modifier.weight(1f)
                  ) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Hasta: $customEnd", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                  }
                }

                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                  val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                  QuickRangeChip("Últimos 30 días") {
                    val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -29) }
                    customStart = sdf.format(c.time)
                    customEnd = todayIso
                  }
                  QuickRangeChip("Últimos 90 días") {
                    val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -89) }
                    customStart = sdf.format(c.time)
                    customEnd = todayIso
                  }
                  QuickRangeChip("Año actual") {
                    val y = Calendar.getInstance().get(Calendar.YEAR)
                    customStart = "$y-01-01"
                    customEnd = "$y-12-31"
                  }
                  QuickRangeChip("Año anterior") {
                    val y = Calendar.getInstance().get(Calendar.YEAR) - 1
                    customStart = "$y-01-01"
                    customEnd = "$y-12-31"
                  }
                  QuickRangeChip("Todo el historial") {
                    val minDate = state.movements.minByOrNull { it.date }?.date ?: "2024-01-01"
                    val maxDate = state.movements.maxByOrNull { it.date }?.date ?: todayIso
                    customStart = minDate
                    customEnd = maxDate
                  }
                }
              }
            }
          } else {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text(
                text = "Rango: $effectiveStart a $effectiveEnd",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              Text(
                text = groupingModeLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = BluePrimaryDark
              )
            }
          }

          // Compact Account Dropdown Filter
          FlujoAccountDropdownSelector(
            label = "Cuenta analizada",
            accounts = state.accounts,
            selectedAccountId = selectedAccountId,
            onSelectAccount = { selectedAccountId = it },
            includeAllOption = true,
            allOptionLabel = "Todas las cuentas (${state.accounts.size})"
          )

          // 4-Flow selector for Category Report & Category Trends
          if (reportViewMode != "DATE_REPORT") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = "Flujo por categoría a visualizar:",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                flowOptions.forEach { (key, label) ->
                  val isSelected = selectedCategoryFlow == key
                  Surface(
                    modifier = Modifier
                      .weight(1f)
                      .clickable { selectedCategoryFlow = key }
                      .testTag("chart_flow_filter_$key"),
                    shape = RoundedCornerShape(50),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(
                      1.dp,
                      if (isSelected) primaryAccent else MaterialTheme.colorScheme.outlineVariant
                    )
                  ) {
                    Box(
                      modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                      contentAlignment = Alignment.Center
                    ) {
                      Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }
    }

    // 4. KPI SUMMARY GRID (INGRESOS, GASTOS, TRANSFERENCIAS / ABONOS, BALANCE NETO)
    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          KpiMiniBox(
            title = "INGRESOS (+)",
            value = FinancialEngine.money(totalIncome),
            color = EmeraldAccent,
            modifier = Modifier.weight(1f)
          )
          KpiMiniBox(
            title = "GASTOS (-)",
            value = FinancialEngine.money(totalExpense),
            color = RoseAccent,
            modifier = Modifier.weight(1f)
          )
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          KpiMiniBox(
            title = "TRANSFERENCIAS / ABONOS",
            value = FinancialEngine.money(totalTransfer),
            color = CyanAccent,
            modifier = Modifier.weight(1f)
          )
          KpiMiniBox(
            title = "BALANCE NETO (=)",
            value = FinancialEngine.money(netBalance),
            color = if (netBalance >= 0) BluePrimaryDark else AmberAccent,
            modifier = Modifier.weight(1f)
          )
        }
      }
    }

    // ================================================================================
    // VIEW 1: REPORTES POR FECHA (Capturas 1 y 3 — Gráfica de Barras compacta + Bloques por Mes)
    // ================================================================================
    if (reportViewMode == "DATE_REPORT") {
      item {
        FlujoAmoledCard(
          cornerRadius = 18.dp,
          contentPadding = PaddingValues(16.dp)
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Reporte por Fecha — Gráfica de Barras",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.ExtraBold
                )
                Text(
                  text = "$selectedAccountTitle • $periodLabel",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }

              OutlinedButton(
                onClick = { expandedChartMode = "DATE_BARS" },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.testTag("expand_date_bars_chart_button")
              ) {
                Icon(Icons.Default.OpenInFull, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("Expandir horizontal", fontSize = 11.sp, fontWeight = FontWeight.Bold)
              }
            }

            NativeBarChartCanvas(buckets = buckets, isExpandedLandscape = false)
          }
        }
      }

      item {
        FlujoAmoledCard(
          cornerRadius = 18.dp,
          contentPadding = PaddingValues(16.dp)
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Text(
              text = "Desglose por Fecha ($selectedAccountTitle)",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.ExtraBold
            )

            buckets.forEach { b ->
              Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
              ) {
                Column(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                  Text(
                    text = b.fullTitle,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface
                  )

                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text(
                      text = "Ingreso:",
                      fontSize = 13.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.padding(start = 16.dp)
                    )
                    Text(
                      text = "${"%,.2f".format(Locale.US, b.income)} +",
                      fontSize = 14.sp,
                      fontWeight = FontWeight.Bold,
                      color = EmeraldAccent
                    )
                  }

                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text(
                      text = "Gasto:",
                      fontSize = 13.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.padding(start = 16.dp)
                    )
                    Text(
                      text = "${"%,.2f".format(Locale.US, b.expense)} -",
                      fontSize = 14.sp,
                      fontWeight = FontWeight.Bold,
                      color = RoseAccent
                    )
                  }

                  if (b.transfer > 0.0) {
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically
                    ) {
                      Text(
                        text = "Transferencias / Abonos:",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp)
                      )
                      Text(
                        text = "${"%,.2f".format(Locale.US, b.transfer)} ⇄",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = CyanAccent
                      )
                    }
                  }

                  HorizontalDivider(
                    modifier = Modifier.padding(vertical = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                  )

                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    val netVal = b.net
                    Text(
                      text = "${"%,.2f".format(Locale.US, netVal)} =",
                      fontSize = 14.sp,
                      fontWeight = FontWeight.ExtraBold,
                      color = if (netVal >= 0.0) BluePrimaryDark else RoseAccent
                    )
                  }
                }
              }
            }

            // Bottom Totals Summary Box (like Screenshot 1 bottom bar)
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = MaterialTheme.colorScheme.surface,
              border = BorderStroke(1.5.dp, primaryAccent.copy(alpha = 0.6f))
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column {
                  Text(
                    text = "Total acumulado del periodo",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                  )
                  Text(
                    text = "Calculado con: MXN",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                Column(horizontalAlignment = Alignment.End) {
                  Text(
                    text = "${"%,.2f".format(Locale.US, totalIncome)} +",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = EmeraldAccent
                  )
                  Text(
                    text = "${"%,.2f".format(Locale.US, totalExpense)} -",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = RoseAccent
                  )
                  Text(
                    text = "${"%,.2f".format(Locale.US, netBalance)} =",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (netBalance >= 0) BluePrimaryDark else AmberAccent
                  )
                }
              }
            }
          }
        }
      }
    }

    // ================================================================================
    // VIEW 2: REPORTES POR CATEGORÍA (Capturas 5 y 6 — Dona compacta + Barras con % e ícono)
    // ================================================================================
    if (reportViewMode == "CATEGORY_REPORT") {
      item {
        FlujoAmoledCard(
          cornerRadius = 18.dp,
          contentPadding = PaddingValues(16.dp)
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Reportes por Categoría",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.ExtraBold
                )
                Text(
                  text = "$selectedAccountTitle • ${flowOptions.find { it.first == selectedCategoryFlow }?.second ?: "Gastos"}",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }

              OutlinedButton(
                onClick = {
                  expandedChartMode = if (categoryChartSubMode == "BARS") "CATEGORY_BARS" else "CATEGORY_DONUT"
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.testTag("expand_category_chart_button")
              ) {
                Icon(Icons.Default.OpenInFull, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("Expandir horizontal", fontSize = 11.sp, fontWeight = FontWeight.Bold)
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              FilterChip(
                selected = categoryChartSubMode == "BOTH",
                onClick = { categoryChartSubMode = "BOTH" },
                label = { Text("Ambos", fontSize = 11.sp) }
              )
              FilterChip(
                selected = categoryChartSubMode == "DONUT",
                onClick = { categoryChartSubMode = "DONUT" },
                label = { Text("Dona", fontSize = 11.sp) }
              )
              FilterChip(
                selected = categoryChartSubMode == "BARS",
                onClick = { categoryChartSubMode = "BARS" },
                label = { Text("Barras", fontSize = 11.sp) }
              )
            }

            if (rankedCategories.isEmpty()) {
              Text(
                text = "No hay movimientos registrados para este flujo en el rango seleccionado.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            } else {
              // Compact Donut Chart + Full Legend Table (Screenshot 6)
              if (categoryChartSubMode == "BOTH" || categoryChartSubMode == "DONUT") {
                NativeDonutChartWithTable(
                  categories = rankedCategories,
                  total = activeCategoryTotal,
                  palette = palette,
                  isExpandedLandscape = false
                )
              }

              if (categoryChartSubMode == "BOTH") {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
              }

              // Category Bars with Circular Colored Icon, Count (N), Amount +/- and Framed % Bar (Screenshot 5)
              if (categoryChartSubMode == "BOTH" || categoryChartSubMode == "BARS") {
                Text(
                  text = "Ranking de Categorías de Mayor a Menor (${rankedCategories.sumOf { it.count }} movs)",
                  fontWeight = FontWeight.Bold,
                  fontSize = 13.sp
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  rankedCategories.forEachIndexed { idx, item ->
                    val pct = if (activeCategoryTotal > 0.0) {
                      ((item.amount / activeCategoryTotal) * 100.0).coerceIn(0.0, 100.0)
                    } else 0.0
                    val itemColor = palette[idx % palette.size]
                    val iconVec = customCatIconMap[item.name]?.let { IconMapper.getIcon(it) }
                      ?: IconMapper.getCategoryDefaultIcon(item.name)
                    val signChar = when (item.dominantFlow) {
                      "INCOME" -> "+"
                      "TRANSFER" -> "⇄"
                      else -> "-"
                    }
                    val signColor = when (item.dominantFlow) {
                      "INCOME" -> EmeraldAccent
                      "TRANSFER" -> CyanAccent
                      else -> RoseAccent
                    }

                    Surface(
                      shape = RoundedCornerShape(14.dp),
                      color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                      Row(
                        modifier = Modifier
                          .fillMaxWidth()
                          .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                      ) {
                        // Circular Colored Icon Badge (Screenshot 5)
                        Box(
                          modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(itemColor.copy(alpha = 0.22f))
                            .border(1.5.dp, itemColor, CircleShape),
                          contentAlignment = Alignment.Center
                        ) {
                          Icon(
                            imageVector = iconVec,
                            contentDescription = null,
                            tint = itemColor,
                            modifier = Modifier.size(22.dp)
                          )
                        }

                        Column(
                          modifier = Modifier.weight(1f),
                          verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                          Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                          ) {
                            Text(
                              text = "${item.name} (${item.count})",
                              fontWeight = FontWeight.Bold,
                              fontSize = 14.sp,
                              maxLines = 1,
                              overflow = TextOverflow.Ellipsis,
                              modifier = Modifier.weight(1f)
                            )
                            Row(
                              verticalAlignment = Alignment.CenterVertically,
                              horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                              Text(
                                text = "%,.2f".format(Locale.US, item.amount),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface
                              )
                              Text(
                                text = signChar,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp,
                                color = signColor
                              )
                            }
                          }

                          // Framed Progress Bar with centered % text (Screenshot 5 style)
                          Box(
                            modifier = Modifier
                              .fillMaxWidth()
                              .height(22.dp)
                              .clip(RoundedCornerShape(6.dp))
                              .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                              .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                          ) {
                            Box(
                              modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth((pct / 100.0).toFloat().coerceIn(0.015f, 1f))
                                .background(itemColor.copy(alpha = 0.85f))
                            )
                            Text(
                              text = "${"%.2f".format(Locale.US, pct)} %",
                              fontSize = 11.sp,
                              fontWeight = FontWeight.ExtraBold,
                              color = MaterialTheme.colorScheme.onSurface,
                              modifier = Modifier.align(Alignment.Center)
                            )
                          }
                        }
                      }
                    }
                  }
                }

                // Bottom Total Bar (like Screenshot 5 bottom bar)
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  color = MaterialTheme.colorScheme.surface,
                  border = BorderStroke(1.dp, primaryAccent.copy(alpha = 0.55f))
                ) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text(
                      text = "Total (${flowOptions.find { it.first == selectedCategoryFlow }?.second ?: "Categorías"})",
                      fontSize = 12.sp,
                      fontWeight = FontWeight.Bold,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column(horizontalAlignment = Alignment.End) {
                      Text(
                        text = "${"%,.2f".format(Locale.US, rankedCategories.sumOf { it.amount })} =",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = primaryAccent
                      )
                      Text(
                        text = "Calculado con: MXN",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }
    }

    // ================================================================================
    // VIEW 3: TENDENCIAS EN CATEGORÍAS (Capturas 4, 7 y 8 — Selector 5+ categorías + Lineal Multicategoría + Acordeón Mensual)
    // ================================================================================
    if (reportViewMode == "CATEGORY_TRENDS") {
      item {
        FlujoAmoledCard(
          cornerRadius = 18.dp,
          contentPadding = PaddingValues(16.dp)
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Tendencias en Categorías",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.ExtraBold
                )
                Text(
                  text = "$selectedAccountTitle • Comparativa lineal por categoría",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }

              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                  onClick = { expandedChartMode = "CATEGORY_TRENDS" },
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                  modifier = Modifier.testTag("expand_trends_chart_button")
                ) {
                  Icon(Icons.Default.OpenInFull, contentDescription = null, modifier = Modifier.size(14.dp))
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("Expandir", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                  onClick = { showSelectCategoriesModal = true },
                  colors = ButtonDefaults.buttonColors(
                    containerColor = primaryAccent,
                    contentColor = onPrimaryAccent
                  ),
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                  modifier = Modifier.testTag("open_select_trend_categories_button")
                ) {
                  Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(14.dp))
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("Categorías (${orderedSelectedCats.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
              }
            }

            // Selected categories summary bar (Screenshot 8 top selector bar)
            Surface(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { showSelectCategoriesModal = true },
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
              border = BorderStroke(1.dp, primaryAccent.copy(alpha = 0.5f))
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  text = if (orderedSelectedCats.isEmpty()) {
                    "Toca aquí para elegir 5 o más categorías…"
                  } else {
                    orderedSelectedCats.joinToString(", ")
                  },
                  fontSize = 12.sp,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f)
                )
                Icon(
                  imageVector = Icons.Default.ExpandMore,
                  contentDescription = null,
                  tint = primaryAccent
                )
              }
            }

            // Compact Multi-Category Line Chart (Screenshot 7 adapted to compact height)
            NativeMultiCategoryLineChartCanvas(
              buckets = buckets,
              selectedCategories = orderedSelectedCats,
              palette = palette,
              isExpandedLandscape = false
            )
          }
        }
      }

      // Monthly / Period Expandable Breakdown by Selected Categories (Screenshot 8)
      item {
        FlujoAmoledCard(
          cornerRadius = 18.dp,
          contentPadding = PaddingValues(16.dp)
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Text(
              text = "Desglose por Periodo de las Categorías Seleccionadas",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.ExtraBold
            )

            var grandTotalSelected = 0.0
            val signSuffix = when (selectedCategoryFlow) {
              "INCOME" -> "+"
              "TRANSFER" -> "⇄"
              else -> "-"
            }
            val signColor = when (selectedCategoryFlow) {
              "INCOME" -> EmeraldAccent
              "TRANSFER" -> CyanAccent
              else -> RoseAccent
            }

            buckets.forEach { b ->
              val isExpanded = expandedPeriodKeys[b.key] ?: true
              val bucketSubtotal = orderedSelectedCats.sumOf { cat -> b.categoryAmounts[cat] ?: 0.0 }
              grandTotalSelected += bucketSubtotal

              Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
              ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                  // Period Header Row (^ Enero)
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .clickable { expandedPeriodKeys[b.key] = !isExpanded }
                      .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                      Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                      )
                      Text(
                        text = b.fullTitle,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                      )
                    }
                    Text(
                      text = "${"%,.2f".format(Locale.US, bucketSubtotal)} =",
                      fontWeight = FontWeight.ExtraBold,
                      fontSize = 13.sp,
                      color = BluePrimaryDark
                    )
                  }

                  if (isExpanded) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(
                      modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                      verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                      orderedSelectedCats.forEachIndexed { catIdx, catName ->
                        val catAmt = b.categoryAmounts[catName] ?: 0.0
                        val catColor = palette[catIdx % palette.size]
                        val iconVec = customCatIconMap[catName]?.let { IconMapper.getIcon(it) }
                          ?: IconMapper.getCategoryDefaultIcon(catName)

                        Row(
                          modifier = Modifier.fillMaxWidth(),
                          horizontalArrangement = Arrangement.SpaceBetween,
                          verticalAlignment = Alignment.CenterVertically
                        ) {
                          Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                          ) {
                            Box(
                              modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(catColor.copy(alpha = 0.22f))
                                .border(1.dp, catColor, CircleShape),
                              contentAlignment = Alignment.Center
                            ) {
                              Icon(
                                imageVector = iconVec,
                                contentDescription = null,
                                tint = catColor,
                                modifier = Modifier.size(16.dp)
                              )
                            }
                            Text(
                              text = catName,
                              fontSize = 13.sp,
                              fontWeight = FontWeight.Medium,
                              maxLines = 1,
                              overflow = TextOverflow.Ellipsis
                            )
                          }
                          Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                          ) {
                            Text(
                              text = "%,.2f".format(Locale.US, catAmt),
                              fontSize = 13.sp,
                              fontWeight = if (catAmt > 0) FontWeight.Bold else FontWeight.Normal,
                              color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                              text = signSuffix,
                              fontSize = 13.sp,
                              fontWeight = FontWeight.Bold,
                              color = signColor
                            )
                          }
                        }
                      }

                      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                      ) {
                        Text(
                          text = "${"%,.2f".format(Locale.US, bucketSubtotal)} =",
                          fontSize = 14.sp,
                          fontWeight = FontWeight.ExtraBold,
                          color = BluePrimaryDark
                        )
                      }
                    }
                  }
                }
              }
            }

            // Bottom Grand Total Bar (like Screenshot 8 bottom bar)
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surface,
              border = BorderStroke(1.5.dp, primaryAccent.copy(alpha = 0.6f))
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  text = "Total acumulado (${orderedSelectedCats.size} categorías)",
                  fontSize = 12.sp,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(horizontalAlignment = Alignment.End) {
                  Text(
                    text = "${"%,.2f".format(Locale.US, grandTotalSelected)} =",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = BluePrimaryDark
                  )
                  Text(
                    text = "Calculado con: MXN",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }
            }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(72.dp)) }
  }

  // Modal Dialog: "Elija categorías" (Screenshot 4 — allows selecting 5 or more categories)
  if (showSelectCategoriesModal) {
    val rankAmountMap = remember(rankedCategories) {
      rankedCategories.associate { it.name to it.amount }
    }
    var draftSelected by remember(selectedTrendCategories) {
      mutableStateOf(selectedTrendCategories)
    }

    Dialog(onDismissRequest = { showSelectCategoriesModal = false }) {
      Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
          ) {
            Text(
              text = "Elija categorías",
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.ExtraBold
            )
            Text(
              text = "Selecciona 5 o más categorías para comparar en tendencias (${draftSelected.size} elegidas):",
              fontSize = 12.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center
            )
          }

          // Quick selection helper buttons
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            OutlinedButton(
              onClick = { draftSelected = allSelectableTrendCategories.take(5).toSet() },
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
              modifier = Modifier.weight(1f)
            ) {
              Text("Top 5", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
              onClick = { draftSelected = allSelectableTrendCategories.take(8).toSet() },
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
              modifier = Modifier.weight(1f)
            ) {
              Text("Top 8", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
              onClick = { draftSelected = allSelectableTrendCategories.toSet() },
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
              modifier = Modifier.weight(1f)
            ) {
              Text("Todas", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
              onClick = { draftSelected = emptySet() },
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
              modifier = Modifier.weight(1f)
            ) {
              Text("Limpiar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
          }

          Column(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 360.dp)
              .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            allSelectableTrendCategories.forEachIndexed { idx, catName ->
              val isChecked = catName in draftSelected
              val itemColor = palette[idx % palette.size]
              val iconVec = customCatIconMap[catName]?.let { IconMapper.getIcon(it) }
                ?: IconMapper.getCategoryDefaultIcon(catName)
              val amt = rankAmountMap[catName] ?: 0.0

              Surface(
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable {
                    draftSelected = if (isChecked) {
                      draftSelected - catName
                    } else {
                      draftSelected + catName
                    }
                  },
                shape = RoundedCornerShape(12.dp),
                color = if (isChecked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                  ) {
                    Box(
                      modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(itemColor.copy(alpha = 0.22f))
                        .border(1.dp, itemColor, CircleShape),
                      contentAlignment = Alignment.Center
                    ) {
                      Icon(
                        imageVector = iconVec,
                        contentDescription = null,
                        tint = itemColor,
                        modifier = Modifier.size(18.dp)
                      )
                    }
                    Column {
                      Text(
                        text = catName,
                        fontSize = 14.sp,
                        fontWeight = if (isChecked) FontWeight.ExtraBold else FontWeight.Medium
                      )
                      if (amt > 0.0) {
                        Text(
                          text = FinancialEngine.money(amt),
                          fontSize = 11.sp,
                          color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                      }
                    }
                  }

                  if (isChecked) {
                    Icon(
                      imageVector = Icons.Default.Check,
                      contentDescription = "Seleccionada",
                      tint = primaryAccent,
                      modifier = Modifier.size(20.dp)
                    )
                  }
                }
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Button(
              onClick = {
                selectedTrendCategories = draftSelected
                showSelectCategoriesModal = false
              },
              colors = ButtonDefaults.buttonColors(
                containerColor = BluePrimaryDark,
                contentColor = Color.White
              ),
              modifier = Modifier.weight(1f)
            ) {
              Text("Aceptar", fontWeight = FontWeight.ExtraBold)
            }
            OutlinedButton(
              onClick = { showSelectCategoriesModal = false },
              modifier = Modifier.weight(1f)
            ) {
              Text("Cerrar", fontWeight = FontWeight.Bold)
            }
          }
        }
      }
    }
  }

  // Date Pickers for Custom Start & End
  if (pickingStartDate) {
    val pickerState = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
    DatePickerDialog(
      onDismissRequest = { pickingStartDate = false },
      confirmButton = {
        Button(
          onClick = {
            pickerState.selectedDateMillis?.let { millis ->
              customStart = FinancialEngine.epochMillisFromDatePickerToIso(millis)
            }
            pickingStartDate = false
          }
        ) { Text("Seleccionar Desde") }
      },
      dismissButton = {
        TextButton(onClick = { pickingStartDate = false }) { Text("Cancelar") }
      }
    ) {
      DatePicker(state = pickerState)
    }
  }

  if (pickingEndDate) {
    val pickerState = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
    DatePickerDialog(
      onDismissRequest = { pickingEndDate = false },
      confirmButton = {
        Button(
          onClick = {
            pickerState.selectedDateMillis?.let { millis ->
              customEnd = FinancialEngine.epochMillisFromDatePickerToIso(millis)
            }
            pickingEndDate = false
          }
        ) { Text("Seleccionar Hasta") }
      },
      dismissButton = {
        TextButton(onClick = { pickingEndDate = false }) { Text("Cancelar") }
      }
    ) {
      DatePicker(state = pickerState)
    }
  }

  // HTML Export / Share Dialog with optional Custom Horizon (months)
  pendingHtmlExportAction?.let { actionMode ->
    val parsedHorizon = customHorizonInput.trim().toIntOrNull()?.takeIf { it in 1..600 }
    val horizonInputError = customHorizonInput.isNotBlank() && parsedHorizon == null
    FlujoSafeModalDialog(
      title = if (actionMode == "SHARE") "Compartir Reporte HTML" else "Exportar Reporte HTML",
      subtitle = "Proyecciones a 3, 6 meses, 1, 2 y 5 años descontando pagos programados pendientes",
      onDismiss = { pendingHtmlExportAction = null },
      footer = {
        TextButton(
          onClick = { pendingHtmlExportAction = null },
          modifier = Modifier.testTag("cancel_export_html_button")
        ) {
          Text("Cancelar")
        }
        Button(
          onClick = {
            if (!horizonInputError) {
              val horizonToUse = parsedHorizon
              val action = actionMode
              pendingHtmlExportAction = null
              if (action == "SHARE") {
                if (onShareHtmlWithHorizon != null) {
                  onShareHtmlWithHorizon(periodLabel, effectiveStart, effectiveEnd, selectedAccountId, horizonToUse)
                } else {
                  onShareHtmlReport(periodLabel, effectiveStart, effectiveEnd, selectedAccountId)
                }
              } else {
                if (onExportHtmlWithHorizon != null) {
                  onExportHtmlWithHorizon(periodLabel, effectiveStart, effectiveEnd, selectedAccountId, horizonToUse)
                } else {
                  onExportHtmlReport(periodLabel, effectiveStart, effectiveEnd, selectedAccountId)
                }
              }
            }
          },
          enabled = !horizonInputError,
          modifier = Modifier.testTag("confirm_export_html_button")
        ) {
          Text(if (actionMode == "SHARE") "Compartir" else "Generar HTML", fontWeight = FontWeight.Bold)
        }
      }
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .testTag("html_export_dialog"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text(
          text = "Cada fila descuenta únicamente los pagos programados pendientes cuyo vencimiento cae dentro de ese horizonte.",
          fontSize = 12.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
          value = customHorizonInput,
          onValueChange = { raw ->
            customHorizonInput = raw.filter { ch -> ch.isDigit() }.take(3)
          },
          label = { Text("Horizonte personalizado (meses, opcional)") },
          placeholder = { Text("Ej. 18") },
          singleLine = true,
          isError = horizonInputError,
          supportingText = {
            Text(
              text = if (horizonInputError) "Ingresa entre 1 y 600 meses o deja vacío."
              else "Opcional: agrega una fila extra en Proyecciones (1 a 600 meses)."
            )
          },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("html_export_custom_horizon_input")
        )
      }
    }
  }

  // Fullscreen Horizontal (Landscape) Chart Overlay with Exit Button & BackHandler
  expandedChartMode?.let { currentMode ->
    FullscreenLandscapeChartOverlay(
      activeMode = currentMode,
      onSwitchMode = { expandedChartMode = it },
      onExit = { expandedChartMode = null },
      onOpenCategoriesPicker = { showSelectCategoriesModal = true },
      selectedAccountTitle = selectedAccountTitle,
      periodLabel = periodLabel,
      flowLabel = flowOptions.find { it.first == selectedCategoryFlow }?.second ?: "Gastos",
      buckets = buckets,
      rankedCategories = rankedCategories,
      activeCategoryTotal = activeCategoryTotal,
      orderedSelectedCats = orderedSelectedCats,
      customCatIconMap = customCatIconMap,
      palette = palette
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FullscreenLandscapeChartOverlay(
  activeMode: String,
  onSwitchMode: (String) -> Unit,
  onExit: () -> Unit,
  onOpenCategoriesPicker: () -> Unit,
  selectedAccountTitle: String,
  periodLabel: String,
  flowLabel: String,
  buckets: List<ChartBucket>,
  rankedCategories: List<CategoryRankItem>,
  activeCategoryTotal: Double,
  orderedSelectedCats: List<String>,
  customCatIconMap: Map<String, String>,
  palette: List<Color>
) {
  BackHandler(enabled = true) {
    onExit()
  }

  Dialog(
    onDismissRequest = onExit,
    properties = DialogProperties(
      usePlatformDefaultWidth = false,
      decorFitsSystemWindows = false,
      dismissOnBackPress = true,
      dismissOnClickOutside = false
    )
  ) {
    val dialogView = LocalView.current
    SideEffect {
      (dialogView.parent as? DialogWindowProvider)?.window?.apply {
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setDimAmount(0f)
      }
    }

    BackHandler(enabled = true) {
      onExit()
    }

    Surface(
      modifier = Modifier.fillMaxSize(),
      color = MaterialTheme.colorScheme.background
    ) {
      BoxWithConstraints(
        modifier = Modifier
          .fillMaxSize()
          .windowInsetsPadding(WindowInsets.safeDrawing)
          .padding(horizontal = 12.dp, vertical = 8.dp)
          .testTag("fullscreen_chart_container")
      ) {
        val isWideLayout = maxWidth >= 520.dp

        Column(
          modifier = Modifier.fillMaxSize(),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          // Adaptive Header Bar: never clips or crushes title/buttons in portrait or landscape
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                  val modeTitle = when (activeMode) {
                    "DATE_BARS" -> "Vista ampliada — Barras por Fecha"
                    "CATEGORY_DONUT" -> "Vista ampliada — Dona por Categoría ($flowLabel)"
                    "CATEGORY_BARS" -> "Vista ampliada — Barras por Categoría ($flowLabel)"
                    else -> "Vista ampliada — Tendencias ($flowLabel)"
                  }
                  Text(
                    text = modeTitle,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    maxLines = if (isWideLayout) 1 else 2,
                    overflow = TextOverflow.Ellipsis
                  )
                  Text(
                    text = "$selectedAccountTitle • $periodLabel",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                }

                Button(
                  onClick = onExit,
                  colors = ButtonDefaults.buttonColors(
                    containerColor = RoseAccent,
                    contentColor = Color.White
                  ),
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                  modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("exit_fullscreen_chart_button")
                ) {
                  Icon(Icons.Default.CloseFullscreen, contentDescription = "Salir de pantalla completa", modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    text = if (isWideLayout) "Salir de pantalla completa" else "Salir",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold
                  )
                }
              }

              FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                val modes = listOf(
                  "DATE_BARS" to "Barras Fecha",
                  "CATEGORY_DONUT" to "Dona",
                  "CATEGORY_BARS" to "Barras Cat.",
                  "CATEGORY_TRENDS" to "Tendencias"
                )
                modes.forEach { (mKey, mLabel) ->
                  val isSel = activeMode == mKey
                  Surface(
                    modifier = Modifier
                      .clickable { onSwitchMode(mKey) }
                      .testTag("fullscreen_chart_mode_$mKey"),
                    shape = RoundedCornerShape(50),
                    color = if (isSel) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(
                      1.dp,
                      if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    )
                  ) {
                    Text(
                      text = mLabel,
                      fontSize = 11.sp,
                      fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.SemiBold,
                      color = if (isSel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                  }
                }

                if (activeMode == "CATEGORY_TRENDS") {
                  OutlinedButton(
                    onClick = onOpenCategoriesPicker,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 32.dp)
                  ) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Categorías (${orderedSelectedCats.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                  }
                }
              }
            }
          }

          // Expanded Responsive Chart Body filling remaining width and height
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            BoxWithConstraints(
              modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
              when (activeMode) {
                "DATE_BARS" -> {
                  NativeBarChartCanvas(
                    buckets = buckets,
                    isExpandedLandscape = true
                  )
                }
                "CATEGORY_DONUT" -> {
                  if (rankedCategories.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                      Text(
                        text = "No hay movimientos registrados para este flujo en el rango seleccionado.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                      )
                    }
                  } else {
                    NativeDonutChartWithTable(
                      categories = rankedCategories,
                      total = activeCategoryTotal,
                      palette = palette,
                      isExpandedLandscape = true
                    )
                  }
                }
                "CATEGORY_BARS" -> {
                  if (rankedCategories.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                      Text(
                        text = "No hay movimientos registrados para este flujo en el rango seleccionado.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                      )
                    }
                  } else {
                    NativeCategoryBarsLandscape(
                      categories = rankedCategories,
                      total = activeCategoryTotal,
                      customCatIconMap = customCatIconMap,
                      palette = palette
                    )
                  }
                }
                else -> {
                  NativeMultiCategoryLineChartCanvas(
                    buckets = buckets,
                    selectedCategories = orderedSelectedCats,
                    palette = palette,
                    isExpandedLandscape = true
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun NativeCategoryBarsLandscape(
  categories: List<CategoryRankItem>,
  total: Double,
  customCatIconMap: Map<String, String>,
  palette: List<Color>
) {
  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val columns = if (maxWidth >= 520.dp) 2 else 1
    Column(
      modifier = Modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState()),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      categories.chunked(columns).forEachIndexed { rowIdx, rowItems ->
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          rowItems.forEachIndexed { colIdx, item ->
            val idx = rowIdx * columns + colIdx
            val pct = if (total > 0.0) ((item.amount / total) * 100.0).coerceIn(0.0, 100.0) else 0.0
            val itemColor = palette[idx % palette.size]
            val iconVec = customCatIconMap[item.name]?.let { IconMapper.getIcon(it) }
              ?: IconMapper.getCategoryDefaultIcon(item.name)
            val signChar = when (item.dominantFlow) {
              "INCOME" -> "+"
              "TRANSFER" -> "⇄"
              else -> "-"
            }
            val signColor = when (item.dominantFlow) {
              "INCOME" -> EmeraldAccent
              "TRANSFER" -> CyanAccent
              else -> RoseAccent
            }

            Surface(
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                Box(
                  modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(itemColor.copy(alpha = 0.22f))
                    .border(1.5.dp, itemColor, CircleShape),
                  contentAlignment = Alignment.Center
                ) {
                  Icon(
                    imageVector = iconVec,
                    contentDescription = null,
                    tint = itemColor,
                    modifier = Modifier.size(20.dp)
                  )
                }

                Column(
                  modifier = Modifier.weight(1f),
                  verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text(
                      text = "${item.name} (${item.count})",
                      fontWeight = FontWeight.Bold,
                      fontSize = 13.sp,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f)
                    )
                    Text(
                      text = "${"%,.2f".format(Locale.US, item.amount)} $signChar",
                      fontWeight = FontWeight.ExtraBold,
                      fontSize = 13.sp,
                      color = signColor
                    )
                  }

                  Box(
                    modifier = Modifier
                      .fillMaxWidth()
                      .height(20.dp)
                      .clip(RoundedCornerShape(6.dp))
                      .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                      .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                  ) {
                    Box(
                      modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth((pct / 100.0).toFloat().coerceIn(0.015f, 1f))
                        .background(itemColor.copy(alpha = 0.85f))
                    )
                    Text(
                      text = "${"%.2f".format(Locale.US, pct)} %",
                      fontSize = 11.sp,
                      fontWeight = FontWeight.ExtraBold,
                      color = MaterialTheme.colorScheme.onSurface,
                      modifier = Modifier.align(Alignment.Center)
                    )
                  }
                }
              }
            }
          }
          if (columns == 2 && rowItems.size == 1) {
            Spacer(modifier = Modifier.weight(1f))
          }
        }
      }
    }
  }
}

private fun normalizeCategoryName(raw: String): String {
  val trimmed = raw.trim()
  return if (trimmed.isBlank() || trimmed.startsWith("Sin categor", ignoreCase = true)) {
    "Sin categoría"
  } else {
    trimmed
  }
}

@Composable
private fun QuickRangeChip(label: String, onClick: () -> Unit) {
  Surface(
    modifier = Modifier.clickable(onClick = onClick),
    shape = RoundedCornerShape(50),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
  ) {
    Text(
      text = label,
      fontSize = 11.sp,
      fontWeight = FontWeight.SemiBold,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
    )
  }
}

@Composable
private fun KpiMiniBox(
  title: String,
  value: String,
  color: Color,
  modifier: Modifier = Modifier
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(14.dp),
    color = color.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
  ) {
    Column(modifier = Modifier.padding(12.dp)) {
      Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Spacer(modifier = Modifier.height(3.dp))
      Text(
        text = value,
        fontSize = 15.sp,
        fontWeight = FontWeight.ExtraBold,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
    }
  }
}

/**
 * Responsive Bar Chart (~200.dp height in normal view, proportional full-screen in expanded view)
 * with nice round compact Y-axis scale labels, aligned X-axis labels, and dotted horizontal lines.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NativeBarChartCanvas(
  buckets: List<ChartBucket>,
  isExpandedLandscape: Boolean = false
) {
  if (buckets.isEmpty()) {
    Text("Sin datos para graficar.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    return
  }
  val rawMaxVal = remember(buckets) {
    buckets.maxOfOrNull { max(max(it.income, it.expense), it.transfer) } ?: 0.0
  }
  val yScale = remember(rawMaxVal) {
    ChartScaleFormatter.computeNiceYAxisScale(rawMaxVal)
  }
  val yLabels = remember(yScale) { yScale.formattedLabelsDescending() }
  val gridColor = MaterialTheme.colorScheme.outlineVariant
  var canvasPixelSize by remember { mutableStateOf(IntSize.Zero) }

  BoxWithConstraints(
    modifier = if (isExpandedLandscape) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
  ) {
    val containerWidthDp = maxWidth
    val maxTicks = remember(containerWidthDp, isExpandedLandscape) {
      val estimatedSlots = (containerWidthDp.value / 56f).toInt()
      estimatedSlots.coerceIn(4, if (isExpandedLandscape) 14 else 7)
    }

    Column(
      modifier = if (isExpandedLandscape) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      Row(
        modifier = if (isExpandedLandscape) {
          Modifier
            .fillMaxWidth()
            .weight(1f)
        } else {
          Modifier
            .fillMaxWidth()
            .height(200.dp)
        },
        verticalAlignment = Alignment.Top
      ) {
        // Y-Axis Scale Column aligned with gridlines
        Column(
          modifier = Modifier
            .fillMaxHeight()
            .padding(end = 8.dp),
          verticalArrangement = Arrangement.SpaceBetween,
          horizontalAlignment = Alignment.End
        ) {
          yLabels.forEach { label ->
            Text(
              text = label,
              fontSize = 11.sp,
              fontWeight = FontWeight.Medium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.End,
              maxLines = 1,
              softWrap = false
            )
          }
        }

        // Right Column containing Canvas + synchronized X-Axis row
        Column(
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
        ) {
          Canvas(
            modifier = Modifier
              .fillMaxWidth()
              .weight(1f)
              .onSizeChanged { canvasPixelSize = it }
          ) {
            val w = size.width
            val h = size.height
            val topInset = 7.dp.toPx()
            val bottomInset = 7.dp.toPx()
            val drawableHeight = (h - topInset - bottomInset).coerceAtLeast(1f)
            val baselineY = h - bottomInset
            val intervals = yScale.intervalCount
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

            for (step in 0..intervals) {
              val ratio = step.toFloat() / intervals.toFloat()
              val y = baselineY - ratio * drawableHeight
              drawLine(
                color = if (step == 0) gridColor else gridColor.copy(alpha = 0.72f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = if (step == 0) 1.5f else 1.2f,
                pathEffect = if (step == 0) null else dashEffect
              )
            }

            val scaleMax = yScale.maxAxisValue.coerceAtLeast(1.0)
            val count = buckets.size.coerceAtLeast(1)
            val slotWidth = w / count
            val barWidth = (slotWidth * 0.25f).coerceIn(3.dp.toPx(), if (isExpandedLandscape) 26.dp.toPx() else 16.dp.toPx())
            val barGap = (slotWidth * 0.04f).coerceIn(1.5.dp.toPx(), 4.dp.toPx())

            buckets.forEachIndexed { index, b ->
              val hasTransfer = b.transfer > 0.0
              val barsInGroup = if (hasTransfer) 3 else 2
              val totalGroupW = barsInGroup * barWidth + (barsInGroup - 1) * barGap
              val xBase = index * slotWidth + (slotWidth - totalGroupW) / 2f

              val incH = if (b.income > 0.0) {
                ((b.income / scaleMax) * drawableHeight).toFloat().coerceIn(2.dp.toPx(), drawableHeight)
              } else 0f
              val expH = if (b.expense > 0.0) {
                ((b.expense / scaleMax) * drawableHeight).toFloat().coerceIn(2.dp.toPx(), drawableHeight)
              } else 0f
              val trfH = if (b.transfer > 0.0) {
                ((b.transfer / scaleMax) * drawableHeight).toFloat().coerceIn(2.dp.toPx(), drawableHeight)
              } else 0f

              if (incH > 0f) {
                drawRoundRect(
                  color = BluePrimaryDark,
                  topLeft = Offset(xBase, baselineY - incH),
                  size = Size(barWidth, incH),
                  cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
              }
              if (expH > 0f) {
                drawRoundRect(
                  color = RoseAccent,
                  topLeft = Offset(xBase + barWidth + barGap, baselineY - expH),
                  size = Size(barWidth, expH),
                  cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
              }
              if (trfH > 0f) {
                drawRoundRect(
                  color = CyanAccent,
                  topLeft = Offset(xBase + (barWidth + barGap) * 2f, baselineY - trfH),
                  size = Size(barWidth, trfH),
                  cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
              }
            }
          }
        }
      }

      // X-Axis Labels aligned with right chart column
      Row(
        modifier = Modifier.fillMaxWidth()
      ) {
        // Reserve invisible matching width or rely on weight/spacing? Better: put X-Axis row under canvas, OR measure Y column!
        // Since Y-axis labels are short compact values ("$15 mil"), render invisible spacer matching longest label + 8.dp
        val longestYLabel = remember(yLabels) { yLabels.maxByOrNull { it.length } ?: "$0" }
        Box(modifier = Modifier.padding(end = 8.dp)) {
          Text(
            text = longestYLabel,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = Color.Transparent,
            maxLines = 1,
            softWrap = false
          )
        }
        Row(
          modifier = Modifier.weight(1f),
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          val visibleBuckets = if (buckets.size > maxTicks) {
            val step = max(1, buckets.size / (maxTicks - 1))
            buckets.filterIndexed { idx, _ -> idx % step == 0 || idx == buckets.lastIndex }
          } else {
            buckets
          }
          visibleBuckets.forEach { b ->
            Text(
              text = b.label,
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              softWrap = false
            )
          }
        }
      }

      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        LegendDotInline(BluePrimaryDark, "Ingresos")
        LegendDotInline(RoseAccent, "Gastos")
        LegendDotInline(CyanAccent, "Transferencias / Abonos")
      }
    }
  }
}

/**
 * Responsive Donut Chart + Aligned Category Legend Table adapting cleanly between portrait and landscape.
 */
@Composable
private fun NativeDonutChartWithTable(
  categories: List<CategoryRankItem>,
  total: Double,
  palette: List<Color>,
  isExpandedLandscape: Boolean = false
) {
  if (isExpandedLandscape) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val wideSplit = maxWidth >= 520.dp
      val donutOuterSize = if (wideSplit) {
        min(maxHeight * 0.78f, maxWidth * 0.36f).coerceIn(130.dp, 260.dp)
      } else {
        min(maxWidth * 0.50f, maxHeight * 0.36f).coerceIn(120.dp, 200.dp)
      }
      val donutCanvasSize = (donutOuterSize - 24.dp).coerceAtLeast(100.dp)

      val donutBlock: @Composable () -> Unit = {
        Box(
          modifier = Modifier.size(donutOuterSize),
          contentAlignment = Alignment.Center
        ) {
          Canvas(modifier = Modifier.size(donutCanvasSize)) {
            val strokePx = (size.minDimension * 0.22f).coerceIn(18.dp.toPx(), 34.dp.toPx())
            var startAngle = -90f
            categories.forEachIndexed { idx, item ->
              val sweep = if (total > 0.0) ((item.amount / total) * 360.0).toFloat() else 0f
              drawArc(
                color = palette[idx % palette.size],
                startAngle = startAngle,
                sweepAngle = sweep,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Butt)
              )
              startAngle += sweep
            }
          }
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("TOTAL", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
            Text(
              text = FinancialEngine.money0(total),
              fontSize = 15.sp,
              fontWeight = FontWeight.ExtraBold
            )
          }
        }
      }

      val tableBlock: @Composable (Modifier) -> Unit = { mod ->
        Column(
          modifier = mod.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          categories.forEachIndexed { idx, item ->
            val pct = if (total > 0.0) (item.amount / total) * 100.0 else 0.0
            val color = palette[idx % palette.size]
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1.4f)
              ) {
                Box(
                  modifier = Modifier
                    .size(14.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(color)
                )
                Text(
                  text = "${item.name} (${item.count})",
                  fontSize = 13.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }

              Text(
                text = "%,.2f".format(Locale.US, item.amount),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(0.9f)
              )

              Text(
                text = "% ${"%.2f".format(Locale.US, pct)}",
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = color,
                textAlign = TextAlign.End,
                modifier = Modifier.width(76.dp)
              )
            }
          }
        }
      }

      if (wideSplit) {
        Row(
          modifier = Modifier.fillMaxSize(),
          horizontalArrangement = Arrangement.spacedBy(20.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          donutBlock()
          tableBlock(Modifier.weight(1f).fillMaxHeight())
        }
      } else {
        Column(
          modifier = Modifier.fillMaxSize(),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          donutBlock()
          tableBlock(Modifier.weight(1f).fillMaxWidth())
        }
      }
    }
    return
  }

  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    Box(
      modifier = Modifier.size(175.dp),
      contentAlignment = Alignment.Center
    ) {
      Canvas(modifier = Modifier.size(155.dp)) {
        var startAngle = -90f
        categories.forEachIndexed { idx, item ->
          val sweep = if (total > 0.0) ((item.amount / total) * 360.0).toFloat() else 0f
          drawArc(
            color = palette[idx % palette.size],
            startAngle = startAngle,
            sweepAngle = sweep,
            useCenter = false,
            style = Stroke(width = 36f, cap = StrokeCap.Butt)
          )
          startAngle += sweep
        }
      }
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("TOTAL", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
        Text(
          text = FinancialEngine.money0(total),
          fontSize = 14.sp,
          fontWeight = FontWeight.ExtraBold
        )
      }
    }

    // Aligned Table: [Color Square] Category Name | Amount | % Share
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
      categories.forEachIndexed { idx, item ->
        val pct = if (total > 0.0) (item.amount / total) * 100.0 else 0.0
        val color = palette[idx % palette.size]
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1.3f)
          ) {
            Box(
              modifier = Modifier
                .size(13.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color)
            )
            Text(
              text = item.name,
              fontSize = 12.sp,
              fontWeight = FontWeight.SemiBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }

          Text(
            text = "%,.2f".format(Locale.US, item.amount),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.9f)
          )

          Text(
            text = "% ${"%.2f".format(Locale.US, pct)}",
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = color,
            textAlign = TextAlign.End,
            modifier = Modifier.width(68.dp)
          )
        }
      }
    }
  }
}

/**
 * Multi-Category Line Chart with unobstructed Canvas (zero floating overlay labels),
 * tap-to-inspect point values, nice Y-axis scale, and full wrapping legend placed BELOW the chart.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NativeMultiCategoryLineChartCanvas(
  buckets: List<ChartBucket>,
  selectedCategories: List<String>,
  palette: List<Color>,
  isExpandedLandscape: Boolean = false
) {
  if (buckets.isEmpty() || selectedCategories.isEmpty()) {
    Text(
      text = "Selecciona al menos una categoría en 'Elija categorías' para visualizar su tendencia.",
      fontSize = 12.sp,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    return
  }

  val legendEntries = remember(selectedCategories, palette) {
    ChartScaleFormatter.buildTrendLegendItems(selectedCategories, palette)
  }

  val rawMaxVal = remember(buckets, legendEntries) {
    var m = 0.0
    buckets.forEach { b ->
      legendEntries.forEach { entry ->
        val v = b.categoryAmounts[entry.category] ?: 0.0
        if (v > m) m = v
      }
    }
    m
  }
  val yScale = remember(rawMaxVal) {
    ChartScaleFormatter.computeNiceYAxisScale(rawMaxVal)
  }
  val yLabels = remember(yScale) { yScale.formattedLabelsDescending() }
  val gridColor = MaterialTheme.colorScheme.outlineVariant
  val guideColor = MaterialTheme.colorScheme.primary
  var touchedBucketIndex by remember(buckets, legendEntries) { mutableStateOf<Int?>(null) }

  BoxWithConstraints(
    modifier = if (isExpandedLandscape) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
  ) {
    val containerWidthDp = maxWidth
    val containerHeightDp = maxHeight
    val maxTicks = remember(containerWidthDp, isExpandedLandscape) {
      val estimatedSlots = (containerWidthDp.value / 58f).toInt()
      estimatedSlots.coerceIn(4, if (isExpandedLandscape) 14 else 6)
    }

    Column(
      modifier = if (isExpandedLandscape) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      // Unobstructed Chart Area (no overlaid legend box!)
      Row(
        modifier = if (isExpandedLandscape) {
          Modifier
            .fillMaxWidth()
            .weight(1f)
            .heightIn(min = 120.dp)
        } else {
          Modifier
            .fillMaxWidth()
            .height(210.dp)
        },
        verticalAlignment = Alignment.Top
      ) {
        // Y-Axis Scale Column
        Column(
          modifier = Modifier
            .fillMaxHeight()
            .padding(end = 8.dp),
          verticalArrangement = Arrangement.SpaceBetween,
          horizontalAlignment = Alignment.End
        ) {
          yLabels.forEach { label ->
            Text(
              text = label,
              fontSize = 11.sp,
              fontWeight = FontWeight.Medium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.End,
              maxLines = 1,
              softWrap = false
            )
          }
        }

        // Multi-Line Canvas (free of text overlays; tap inspects points)
        Canvas(
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .testTag("trends_line_chart_canvas")
            .pointerInput(buckets, legendEntries) {
              detectTapGestures { tapOffset ->
                val n = buckets.size
                if (n <= 0 || size.width <= 0) return@detectTapGestures
                val horizontalPad = 10.dp.toPx()
                val usableW = (size.width - horizontalPad * 2f).coerceAtLeast(1f)
                val nearestIdx = if (n == 1) {
                  0
                } else {
                  val ratio = ((tapOffset.x - horizontalPad) / usableW).coerceIn(0f, 1f)
                  (ratio * (n - 1)).roundToInt().coerceIn(0, n - 1)
                }
                touchedBucketIndex = if (touchedBucketIndex == nearestIdx) null else nearestIdx
              }
            }
        ) {
          val w = size.width
          val h = size.height
          val n = buckets.size
          val topInset = 7.dp.toPx()
          val bottomInset = 7.dp.toPx()
          val drawableHeight = (h - topInset - bottomInset).coerceAtLeast(1f)
          val baselineY = h - bottomInset
          val horizontalPad = 10.dp.toPx()
          val usableW = (w - horizontalPad * 2f).coerceAtLeast(1f)
          val intervals = yScale.intervalCount
          val scaleMax = yScale.maxAxisValue.coerceAtLeast(1.0)
          val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

          for (step in 0..intervals) {
            val ratio = step.toFloat() / intervals.toFloat()
            val y = baselineY - ratio * drawableHeight
            drawLine(
              color = if (step == 0) gridColor else gridColor.copy(alpha = 0.72f),
              start = Offset(0f, y),
              end = Offset(w, y),
              strokeWidth = if (step == 0) 1.5f else 1.2f,
              pathEffect = if (step == 0) null else dashEffect
            )
          }

          fun pointFor(idx: Int, value: Double): Offset {
            val x = if (n <= 1) w / 2f else horizontalPad + (idx.toFloat() / (n - 1).toFloat()) * usableW
            val normalized = (value.coerceAtLeast(0.0) / scaleMax).toFloat().coerceIn(0f, 1f)
            val y = baselineY - normalized * drawableHeight
            return Offset(x, y)
          }

          touchedBucketIndex?.let { selIdx ->
            if (selIdx in buckets.indices) {
              val x = pointFor(selIdx, 0.0).x
              drawLine(
                color = guideColor.copy(alpha = 0.45f),
                start = Offset(x, topInset),
                end = Offset(x, baselineY),
                strokeWidth = 2.dp.toPx()
              )
            }
          }

          val strokeWidthPx = if (isExpandedLandscape) 2.5.dp.toPx() else 2.2.dp.toPx()
          val dotRadiusPx = if (isExpandedLandscape) 3.5.dp.toPx() else 3.dp.toPx()

          legendEntries.forEach { entry ->
            val path = Path()
            buckets.forEachIndexed { bIdx, b ->
              val v = b.categoryAmounts[entry.category] ?: 0.0
              val pt = pointFor(bIdx, v)
              if (bIdx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            drawPath(
              path = path,
              color = entry.color,
              style = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
            )
            buckets.forEachIndexed { bIdx, b ->
              val v = b.categoryAmounts[entry.category] ?: 0.0
              val pt = pointFor(bIdx, v)
              val isActivePt = touchedBucketIndex == bIdx
              drawCircle(
                color = entry.color,
                radius = if (isActivePt) dotRadiusPx * 1.6f else dotRadiusPx,
                center = pt
              )
            }
          }
        }
      }

      // X-Axis Labels aligned cleanly with Canvas left edge
      Row(modifier = Modifier.fillMaxWidth()) {
        val longestYLabel = remember(yLabels) { yLabels.maxByOrNull { it.length } ?: "$0" }
        Box(modifier = Modifier.padding(end = 8.dp)) {
          Text(
            text = longestYLabel,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = Color.Transparent,
            maxLines = 1,
            softWrap = false
          )
        }
        Row(
          modifier = Modifier.weight(1f),
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          val visibleBuckets = if (buckets.size > maxTicks) {
            val step = max(1, buckets.size / (maxTicks - 1))
            buckets.filterIndexed { idx, _ -> idx % step == 0 || idx == buckets.lastIndex }
          } else {
            buckets
          }
          visibleBuckets.forEach { b ->
            Text(
              text = b.label,
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              softWrap = false
            )
          }
        }
      }

      // Optional touch-to-inspect readout rendered below X-axis (never covering lines)
      touchedBucketIndex?.let { selIdx ->
        val activeBucket = buckets.getOrNull(selIdx)
        if (activeBucket != null) {
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("trends_touched_bucket_panel"),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  text = activeBucket.fullTitle,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(
                  onClick = { touchedBucketIndex = null },
                  contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                  modifier = Modifier.heightIn(min = 24.dp)
                ) {
                  Text("Ocultar", fontSize = 11.sp)
                }
              }
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                legendEntries.forEach { entry ->
                  val amt = activeBucket.categoryAmounts[entry.category] ?: 0.0
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                  ) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(entry.color))
                    Text(
                      text = "${entry.category}: ${FinancialEngine.money0(amt)}",
                      fontSize = 11.sp,
                      fontWeight = FontWeight.SemiBold,
                      color = MaterialTheme.colorScheme.onSurface
                    )
                  }
                }
              }
            }
          }
        }
      }

      // Bottom Wrapping Legend BELOW the chart: colored dot + full category name (never truncated)
      val legendModifier = if (isExpandedLandscape) {
        val maxLegendH = (containerHeightDp * 0.28f).coerceIn(56.dp, 130.dp)
        Modifier
          .fillMaxWidth()
          .heightIn(max = maxLegendH)
          .verticalScroll(rememberScrollState())
          .testTag("trends_legend_container")
      } else {
        Modifier
          .fillMaxWidth()
          .testTag("trends_legend_container")
      }

      FlowRow(
        modifier = legendModifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        legendEntries.forEachIndexed { idx, entry ->
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.testTag("trends_legend_item_$idx")
          ) {
            Box(
              modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(entry.color)
            )
            Text(
              text = entry.category,
              fontSize = 11.sp,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface,
              softWrap = true
            )
          }
        }
      }
    }
  }
}

@Composable
private fun LegendDotInline(color: Color, label: String) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
    Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(color))
    Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

private val MONTHS_ES_FULL = listOf(
  "Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio",
  "Julio", "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre"
)
private val MONTHS_ES_SHORT = listOf(
  "Ene", "Feb", "Mar", "Abr", "May", "Jun",
  "Jul", "Ago", "Sep", "Oct", "Nov", "Dic"
)

private fun formatYearMonthSpanish(ym: String, full: Boolean): String {
  if (ym.length < 7) return ym
  val monthIdx = ym.substring(5, 7).toIntOrNull()?.minus(1) ?: return ym
  if (monthIdx !in 0..11) return ym
  return if (full) "${MONTHS_ES_FULL[monthIdx]} ${ym.take(4)}" else MONTHS_ES_SHORT[monthIdx]
}

private fun buildIntelligentBuckets(
  allMovements: List<MovementEntity>,
  flowMovements: List<MovementEntity>,
  startDate: String,
  endDate: String,
  diffDays: Int,
  accountsById: Map<String, AccountEntity> = emptyMap()
): List<ChartBucket> {
  val totalsMap = linkedMapOf<String, Triple<Double, Double, Double>>() // key -> (inc, exp, trf)
  val catMapPerBucket = linkedMapOf<String, MutableMap<String, Double>>()
  val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)

  fun bucketKey(dateStr: String): String {
    return when {
      diffDays <= 14 -> dateStr
      diffDays <= 62 -> {
        try {
          val d = sdf.parse(dateStr)
          val cal = Calendar.getInstance().apply { if (d != null) time = d }
          val dow = cal.get(Calendar.DAY_OF_WEEK) - 1
          cal.add(Calendar.DAY_OF_MONTH, -dow)
          sdf.format(cal.time)
        } catch (_: Exception) {
          dateStr
        }
      }
      diffDays <= 730 -> FinancialEngine.ymOfOrNull(dateStr) ?: dateStr.take(7)
      else -> dateStr.take(4)
    }
  }

  // Pre-seed buckets so chart never fails even on sparse ranges
  try {
    val startParsed = sdf.parse(startDate)
    val endParsed = sdf.parse(endDate)
    if (startParsed != null && endParsed != null) {
      val cursor = Calendar.getInstance().apply { time = startParsed }
      val endCal = Calendar.getInstance().apply { time = endParsed }
      var safety = 0
      while (!cursor.after(endCal) && safety < 120) {
        val iso = sdf.format(cursor.time)
        val k = bucketKey(iso)
        if (!totalsMap.containsKey(k)) {
          totalsMap[k] = Triple(0.0, 0.0, 0.0)
          catMapPerBucket[k] = mutableMapOf()
        }
        when {
          diffDays <= 14 -> cursor.add(Calendar.DAY_OF_MONTH, 1)
          diffDays <= 62 -> cursor.add(Calendar.DAY_OF_MONTH, 7)
          diffDays <= 730 -> cursor.add(Calendar.MONTH, 1)
          else -> cursor.add(Calendar.YEAR, 1)
        }
        safety++
      }
    }
  } catch (_: Exception) {
  }

  val validAllMovements = allMovements.filter { m ->
    val ok = FinancialEngine.ymOfOrNull(m.date) != null
    if (!ok) {
      com.example.data.security.SecurityAuditLogger.recordEvent(
        "INVALID_CHART_DATE",
        "Movimiento ${m.id} excluido de gráficos por fecha inválida"
      )
    }
    ok
  }
  val validFlowMovements = flowMovements.filter { m ->
    FinancialEngine.ymOfOrNull(m.date) != null
  }

  val canonicalDisplayNames = validFlowMovements
    .groupBy { FinancialEngine.normalizeCategoryKey(normalizeCategoryName(it.category)) }
    .mapValues { (_, movs) ->
      movs.groupingBy { normalizeCategoryName(it.category) }
        .eachCount()
        .maxByOrNull { it.value }?.key ?: "Sin categoría"
    }

  validAllMovements.sortedBy { it.date }.forEach { m ->
    val k = bucketKey(m.date)
    val prev = totalsMap[k] ?: Triple(0.0, 0.0, 0.0)
    val catMetric = FinancialEngine.categorizeForMetrics(m, accountsById)
    val amt = catMetric.amountCents.toPesos()
    if (catMetric.countsAsIncome) {
      totalsMap[k] = Triple(prev.first + amt, prev.second, prev.third)
    } else if (catMetric.countsAsExpense) {
      totalsMap[k] = Triple(prev.first, prev.second + amt, prev.third)
    } else if (catMetric.countsAsTransfer || catMetric.countsAsSaving) {
      totalsMap[k] = Triple(prev.first, prev.second, prev.third + amt)
    }
    if (!catMapPerBucket.containsKey(k)) {
      catMapPerBucket[k] = mutableMapOf()
    }
  }

  validFlowMovements.forEach { m ->
    val k = bucketKey(m.date)
    val mapForBucket = catMapPerBucket.getOrPut(k) { mutableMapOf() }
    val normKey = FinancialEngine.normalizeCategoryKey(normalizeCategoryName(m.category))
    val catName = canonicalDisplayNames[normKey] ?: normalizeCategoryName(m.category)
    val amt = FinancialEngine.categorizeForMetrics(m, accountsById).amountCents.toPesos()
    mapForBucket[catName] = (mapForBucket[catName] ?: 0.0) + amt
  }

  if (totalsMap.isEmpty()) {
    val ym = FinancialEngine.ymOfOrNull(startDate) ?: FinancialEngine.ymOf(FinancialEngine.todayISO())
    totalsMap[ym] = Triple(0.0, 0.0, 0.0)
    catMapPerBucket[ym] = mutableMapOf()
  }

  return totalsMap.entries.map { (k, triple) ->
    val shortLabel = when {
      diffDays <= 14 && k.length >= 10 -> k.substring(5)
      diffDays <= 62 && k.length >= 10 -> "Sem ${k.substring(5)}"
      diffDays <= 730 && k.length == 7 -> formatYearMonthSpanish(k, full = false)
      else -> k
    }
    val fullTitle = when {
      diffDays <= 14 && k.length >= 10 -> "Día $k"
      diffDays <= 62 && k.length >= 10 -> "Semana del $k"
      diffDays <= 730 && k.length == 7 -> formatYearMonthSpanish(k, full = true)
      else -> "Año $k"
    }
    ChartBucket(
      key = k,
      label = shortLabel,
      fullTitle = fullTitle,
      income = triple.first,
      expense = triple.second,
      transfer = triple.third,
      categoryAmounts = catMapPerBucket[k] ?: emptyMap()
    )
  }
}
