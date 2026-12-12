package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.ChartScaleFormatter
import com.example.domain.FinancialEngine
import com.example.domain.FinancialMetrics
import com.example.domain.HtmlReportGenerator
import com.example.ui.screens.ChartsScreen
import com.example.viewmodel.FlujoUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Ronda 6 (v6.2.13 / versionCode 23, BD v8):
 * Verifica el reporte HTML de Gráficas con datos:
 * 1. Gráfica de barras con eje Y en pasos redondos, formato compacto y etiquetas de monto.
 * 2. Dona con porcentajes que suman exactamente 100.0% + montos en la leyenda y rebanadas.
 * 3. Gráfica de líneas con fechas en X, cantidades en Y, series por categoría de gasto, leyenda inferior y tooltip.
 * 4. Filtro personalizable de categorías (con recalculo total) y fila de totales en tabla por categoría.
 * 5. Proyecciones a 1, 2 y 5 años + horizonte personalizado en diálogo + resta exclusiva de obligaciones pendientes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseRonda633GraficasHtmlTest {

  @get:Rule
  val composeRule = createComposeRule()

  private fun sampleAccounts(): List<AccountEntity> = listOf(
    AccountEntity(id = "acc_debit", name = "BBVA Débito", type = "DEBIT", balance = 10_000.0)
  )

  private fun sampleMovements(): List<MovementEntity> = listOf(
    MovementEntity(
      id = "m1",
      date = "2026-10-05",
      type = "INCOME",
      amount = 18_000.0,
      accountId = "acc_debit",
      title = "Nómina Octubre",
      category = "Salario"
    ),
    MovementEntity(
      id = "m2",
      date = "2026-10-12",
      type = "EXPENSE",
      amount = 4_200.0,
      accountId = "acc_debit",
      title = "Súper mensual",
      category = "Comida"
    ),
    MovementEntity(
      id = "m3",
      date = "2026-10-20",
      type = "EXPENSE",
      amount = 2_800.0,
      accountId = "acc_debit",
      title = "Gasolina y casetas",
      category = "Transporte"
    ),
    MovementEntity(
      id = "m4",
      date = "2026-11-05",
      type = "INCOME",
      amount = 19_500.0,
      accountId = "acc_debit",
      title = "Nómina Noviembre",
      category = "Salario"
    ),
    MovementEntity(
      id = "m5",
      date = "2026-11-14",
      type = "EXPENSE",
      amount = 5_100.0,
      accountId = "acc_debit",
      title = "Despensa y restaurantes",
      category = "Comida"
    ),
    MovementEntity(
      id = "m6",
      date = "2026-11-25",
      type = "EXPENSE",
      amount = 1_500.0,
      accountId = "acc_debit",
      title = "Luz e internet",
      category = "Servicios"
    )
  )

  @Test
  fun r6_01_barChartNiceYAxisScaleAndHtmlBarDataHelpers() {
    val testMaxima = listOf(450.0, 13_200.0, 14_200.0, 1_250_000.0)
    testMaxima.forEach { maxVal ->
      val scale = ChartScaleFormatter.computeNiceYAxisScale(maxVal)
      assertEquals(0.0, scale.ticksAscending.first(), 1e-6)
      assertTrue(scale.maxAxisValue + 1e-6 >= maxVal)
      for (i in 1 until scale.ticksAscending.size) {
        assertTrue(scale.ticksAscending[i] > scale.ticksAscending[i - 1])
        assertEquals(scale.step, scale.ticksAscending[i] - scale.ticksAscending[i - 1], 1e-3)
      }
    }
    assertEquals(
      listOf("$15 mil", "$10 mil", "$5 mil", "$0"),
      ChartScaleFormatter.computeNiceYAxisScale(13_200.0).formattedLabelsDescending()
    )
    assertEquals("$1.5 M", ChartScaleFormatter.formatCompactCurrency(1_500_000.0))

    val accounts = sampleAccounts()
    val movements = sampleMovements()
    val metrics = FinancialEngine.computeMetrics(
      accounts = accounts,
      movements = movements,
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      referenceDateIso = "2026-11-26"
    )
    val html = HtmlReportGenerator.generateExecutiveHtmlReport(
      userName = "Ana",
      periodLabel = "Octubre - Noviembre 2026",
      initialStartDate = "2026-10-01",
      initialEndDate = "2026-11-30",
      selectedAccountName = "Todas las cuentas",
      accounts = accounts,
      movements = movements,
      metrics = metrics,
      advice = emptyList(),
      referenceDateIso = "2026-11-26"
    )

    assertTrue(html.contains("function computeNiceScale(maxVal, minVal)"))
    assertTrue(html.contains("function fmtCompact(amount)"))
    assertTrue(html.contains("function drawBarChart(keys, buckets)"))
    assertTrue(html.contains("ctx.fillText(fmtCompact(b.inc), incX + bw / 2"))
    assertTrue(html.contains("ctx.fillText(fmtCompact(b.exp), expX + bw / 2"))
    assertFalse("Debe respetar política segura sin innerHTML", html.contains("tr.innerHTML"))
  }

  @Test
  fun r6_02_donutSlicesAlwaysSumTo100PercentAndShowAmounts() {
    val equalThirds = HtmlReportGenerator.computeDonutSlices(
      mapOf("Comida" to 100.0, "Transporte" to 100.0, "Servicios" to 100.0)
    )
    assertEquals(3, equalThirds.size)
    assertEquals(1000, equalThirds.sumOf { it.percentTenths })

    val weighted = HtmlReportGenerator.computeDonutSlices(
      mapOf(
        "Renta" to 8_543.21,
        "Comida" to 4_321.10,
        "Transporte" to 1_987.65,
        "Ocio" to 512.34,
        "Salud" to 19.99,
        "Vacio" to 0.0
      )
    )
    assertEquals(5, weighted.size)
    assertEquals(1000, weighted.sumOf { it.percentTenths })
    assertEquals(8_543.21, weighted.first { it.category == "Renta" }.amount, 1e-6)
    assertEquals(19.99, weighted.first { it.category == "Salud" }.amount, 1e-6)

    val accounts = sampleAccounts()
    val movements = sampleMovements()
    val metrics = FinancialEngine.computeMetrics(
      accounts = accounts,
      movements = movements,
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      referenceDateIso = "2026-11-26"
    )
    val html = HtmlReportGenerator.generateExecutiveHtmlReport(
      userName = "Ana",
      periodLabel = "Oct - Nov",
      initialStartDate = "2026-10-01",
      initialEndDate = "2026-11-30",
      selectedAccountName = "Todas las cuentas",
      accounts = accounts,
      movements = movements,
      metrics = metrics,
      advice = emptyList(),
      referenceDateIso = "2026-11-26"
    )
    assertTrue(html.contains("function computePercentTenths(entries)"))
    assertTrue(html.contains("function drawDonutChart(catMap)"))
    assertTrue(html.contains("pctLabel + \" • \" + fmtMoney(val)"))
  }

  @Test
  fun r6_03_expenseCategoryLineSeriesTracksExactPointsAndHtmlHasBottomLegendAndTooltip() {
    val movements = sampleMovements()
    val lineData = HtmlReportGenerator.buildExpenseCategoryLineSeries(
      movements = movements,
      startDate = "2026-10-01",
      endDate = "2026-11-30",
      selectedCategories = setOf("Comida", "Transporte", "Servicios")
    )

    assertEquals(listOf("2026-10", "2026-11"), lineData.buckets)
    assertEquals(listOf("Comida", "Transporte", "Servicios"), lineData.categories)

    val comidaPoints = lineData.seriesByCategory.getValue("Comida")
    assertEquals(2, comidaPoints.size)
    assertEquals("2026-10", comidaPoints[0].bucketKey)
    assertEquals(4_200.0, comidaPoints[0].amount, 1e-6)
    assertEquals("2026-11", comidaPoints[1].bucketKey)
    assertEquals(5_100.0, comidaPoints[1].amount, 1e-6)

    val serviciosPoints = lineData.seriesByCategory.getValue("Servicios")
    assertEquals(0.0, serviciosPoints.first { it.bucketKey == "2026-10" }.amount, 1e-6)
    assertEquals(1_500.0, serviciosPoints.first { it.bucketKey == "2026-11" }.amount, 1e-6)

    val accounts = sampleAccounts()
    val metrics = FinancialEngine.computeMetrics(
      accounts = accounts,
      movements = movements,
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      referenceDateIso = "2026-11-26"
    )
    val html = HtmlReportGenerator.generateExecutiveHtmlReport(
      userName = "Ana",
      periodLabel = "Oct - Nov",
      initialStartDate = "2026-10-01",
      initialEndDate = "2026-11-30",
      selectedAccountName = "Todas las cuentas",
      accounts = accounts,
      movements = movements,
      metrics = metrics,
      advice = emptyList(),
      referenceDateIso = "2026-11-26"
    )

    assertTrue(html.contains("id=\"lineLegend\""))
    assertTrue(html.contains("id=\"lineTooltip\""))
    assertTrue(html.contains("function drawLineChart(keys, buckets, expenseCategories, highlightedPoint)"))
    assertTrue(html.contains("function handleLinePointer(ev)"))
    assertTrue(html.contains("\"Fecha: \" + nearest.dateKey + \" • Categoría: \" + nearest.category + \" • Cantidad: \" + fmtMoney(nearest.amount)"))
  }

  @Test
  fun r6_04_projectionsInclude1_2_5Years_customHorizon_andSubtractOnlyUnpaidHorizonObligations() {
    val metrics = FinancialMetrics(
      liquid = 20_000.0,
      incM = 15_000.0,
      expM = 10_000.0
    )
    // Flujo mensual neto = +5,000
    val refDate = "2026-12-12"
    val obligations = listOf(
      // Pagada en este periodo: NO debe restar nada
      ObligationEntity(
        id = "ob_paid",
        title = "Renta pagada",
        type = "EXPENSE",
        category = "Vivienda",
        amount = 4_000.0,
        frequency = "MONTHLY",
        dayOfMonth = 11,
        lastPaidKey = "M-2026-12",
        done = false
      ),
      // Pendiente de pago dentro de los primeros 3 meses: SÍ resta $1,200 en 3, 6, 12, 18, 24, 60 meses
      ObligationEntity(
        id = "ob_pending_near",
        title = "Internet pendiente",
        type = "EXPENSE",
        category = "Servicios",
        amount = 1_200.0,
        frequency = "ONCE",
        dueDate = "2026-12-20",
        done = false
      ),
      // Pendiente lejana (2028-06-01 = a 17.6 meses de 2026-12-12):
      // NO entra en 3, 6, 12 meses, SÍ entra en 18, 24 y 60 meses ($3,000 adicionales => $4,200 total pendiente)
      ObligationEntity(
        id = "ob_pending_far",
        title = "Seguro anual futuro",
        type = "EXPENSE",
        category = "Seguros",
        amount = 3_000.0,
        frequency = "ONCE",
        dueDate = "2028-06-01",
        done = false
      ),
      // Aviso de corte e ingreso futuro no se restan
      ObligationEntity(
        id = "ob_cutoff",
        title = "Corte TDC",
        type = "EXPENSE",
        category = "Deuda",
        amount = 5_000.0,
        frequency = "MONTHLY",
        dayOfMonth = 15,
        isCutoffNotice = true
      ),
      ObligationEntity(
        id = "ob_income",
        title = "Bono",
        type = "INCOME",
        category = "Ingresos",
        amount = 2_000.0,
        frequency = "ONCE",
        dueDate = "2027-01-15"
      )
    )

    val rows = HtmlReportGenerator.buildLiquidityProjections(
      metrics = metrics,
      obligations = obligations,
      accounts = sampleAccounts(),
      customHorizonMonths = 18,
      referenceDateIso = refDate
    )

    assertEquals(listOf(3, 6, 12, 24, 60, 18), rows.map { it.months })

    val r12 = rows.first { it.months == 12 }
    assertEquals("Proyección a 12 Meses (1 año)", r12.label)
    assertEquals(HtmlReportGenerator.PROJECTION_CALCULATION_BASIS, r12.calculationBasis)
    assertEquals(20_000.0 + (5_000.0 * 12), r12.baseLiquidity, 1e-6)
    assertEquals(1_200.0, r12.pendingObligationsDeduction, 1e-6)
    assertEquals(78_800.0, r12.estimatedLiquidity, 1e-6)

    val r18 = rows.first { it.months == 18 }
    assertEquals("Proyección a 18 Meses (Personalizado)", r18.label)
    assertEquals(4_200.0, r18.pendingObligationsDeduction, 1e-6)
    assertEquals((20_000.0 + 5_000.0 * 18) - 4_200.0, r18.estimatedLiquidity, 1e-6)

    val r24 = rows.first { it.months == 24 }
    assertEquals("Proyección a 24 Meses (2 años)", r24.label)
    assertEquals((20_000.0 + 5_000.0 * 24) - 4_200.0, r24.estimatedLiquidity, 1e-6)

    val r60 = rows.first { it.months == 60 }
    assertEquals("Proyección a 60 Meses (5 años)", r60.label)
    assertEquals((20_000.0 + 5_000.0 * 60) - 4_200.0, r60.estimatedLiquidity, 1e-6)

    val html = HtmlReportGenerator.generateExecutiveHtmlReport(
      userName = "Ana",
      periodLabel = "Dic 2026",
      initialStartDate = "2026-12-01",
      initialEndDate = "2026-12-31",
      selectedAccountName = "Todas las cuentas",
      accounts = sampleAccounts(),
      movements = sampleMovements(),
      metrics = metrics,
      advice = emptyList(),
      obligations = obligations,
      customHorizonMonths = 18,
      referenceDateIso = refDate
    )
    assertTrue(html.contains("Proyección a 12 Meses (1 año)"))
    assertTrue(html.contains("Proyección a 24 Meses (2 años)"))
    assertTrue(html.contains("Proyección a 60 Meses (5 años)"))
    assertTrue(html.contains("Proyección a 18 Meses (Personalizado)"))
    assertTrue(html.contains(HtmlReportGenerator.PROJECTION_CALCULATION_BASIS))
  }

  @Test
  fun r6_05_categoryFilterRecalculatesTotals_tableFootPresent_exportDialogAcceptsHorizon_andVersion23Db8() {
    val movements = sampleMovements()
    val onlyComida = HtmlReportGenerator.filterMovementsForReport(
      movements = movements,
      startDate = "2026-10-01",
      endDate = "2026-11-30",
      selectedCategories = setOf("Comida")
    )
    assertEquals(2, onlyComida.size)
    assertTrue(onlyComida.all { it.category == "Comida" })
    assertEquals(9_300.0, onlyComida.sumOf { it.amount }, 1e-6)

    val accounts = sampleAccounts()
    val metrics = FinancialEngine.computeMetrics(
      accounts = accounts,
      movements = movements,
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      referenceDateIso = "2026-11-26"
    )
    val html = HtmlReportGenerator.generateExecutiveHtmlReport(
      userName = "Ana",
      periodLabel = "Oct - Nov",
      initialStartDate = "2026-10-01",
      initialEndDate = "2026-11-30",
      selectedAccountName = "Todas las cuentas",
      accounts = accounts,
      movements = movements,
      metrics = metrics,
      advice = emptyList(),
      referenceDateIso = "2026-11-26"
    )
    assertTrue(html.contains("id=\"categoryFilterList\""))
    assertTrue(html.contains("id=\"catTableFoot\""))
    assertTrue(html.contains("\"Total (\" + activeCats.length + \" categorías)\""))

    var capturedHorizon: Int? = -1
    val state = FlujoUiState(
      accounts = accounts,
      movements = movements,
      metrics = metrics
    )
    composeRule.setContent {
      MaterialTheme {
        ChartsScreen(
          state = state,
          onExportHtmlReport = { _, _, _, _ -> },
          onExportCsvReport = {},
          onExportHtmlWithHorizon = { _, _, _, _, horizon ->
            capturedHorizon = horizon
          }
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("export_html_report_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("html_export_dialog").assertIsDisplayed()
    composeRule.onNodeWithTag("html_export_custom_horizon_input").performTextInput("18")
    composeRule.onNodeWithTag("confirm_export_html_button").performClick()
    composeRule.waitForIdle()

    assertEquals(18, capturedHorizon)
    assertEquals(23, BuildConfig.VERSION_CODE)
    assertEquals("6.2.13", BuildConfig.VERSION_NAME)
    assertEquals(8, FlujoControlDatabase.CURRENT_VERSION)
  }
}
