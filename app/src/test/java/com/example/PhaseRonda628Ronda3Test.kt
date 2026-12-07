package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.domain.ChartScaleFormatter
import com.example.domain.FinancialEngine
import com.example.domain.MonthBarData
import com.example.ui.screens.ChartsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.ui.theme.VioletAccent
import com.example.viewmodel.FlujoUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Ronda 3 (v6.2.7 / code 17 / BD v8):
 * 1. Eje Y con cantidades y pasos redondos en gráfica de barras de Inicio.
 * 2. Vista expandida responsiva en vertical y horizontal.
 * 3. Tendencias: leyenda completa debajo de la gráfica sin tapar líneas ni puntos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp-xhdpi")
class PhaseRonda628Ronda3Test {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun r3_01_niceYAxisSteps_roundIncreasingAndCoverMaximum() {
    val maxInputs = listOf(0.0, 75.0, 480.0, 1_400.0, 12_000.0, 13_200.0, 18_500.0, 95_000.0, 1_200_000.0)

    maxInputs.forEach { maxVal ->
      val scale = ChartScaleFormatter.computeNiceYAxisScale(maxVal)
      val ticks = scale.ticksAscending

      assertEquals("El eje Y debe iniciar en 0.0 para max=$maxVal", 0.0, ticks.first(), 0.0001)
      assertTrue(
        "Debe generar entre 4 y 5 etiquetas (3-4 intervalos) para max=$maxVal; obtuvo ${ticks.size}",
        ticks.size in 4..5
      )
      assertTrue(
        "El tope ${scale.maxAxisValue} debe cubrir el máximo $maxVal",
        scale.maxAxisValue + 1e-6 >= maxVal
      )

      // Pasos estrictamente crecientes y equidistantes
      val expectedStep = scale.step
      assertTrue("El paso debe ser positivo: $expectedStep", expectedStep > 0.0)
      for (i in 1 until ticks.size) {
        val diff = ticks[i] - ticks[i - 1]
        assertTrue("Los ticks deben ser crecientes para max=$maxVal", ticks[i] > ticks[i - 1])
        assertEquals("Los pasos deben ser constantes para max=$maxVal", expectedStep, diff, 1e-4)
      }
    }

    // Caso ejemplo del prompt: max 13,200 -> 0, 5 mil, 10 mil, 15 mil
    val sample = ChartScaleFormatter.computeNiceYAxisScale(13_200.0)
    assertEquals(listOf("$15 mil", "$10 mil", "$5 mil", "$0"), sample.formattedLabelsDescending())
  }

  @Test
  fun r3_02_compactCurrencyFormatting_exactLabels() {
    assertEquals("$0", ChartScaleFormatter.formatCompactCurrency(0.0))
    assertEquals("$500", ChartScaleFormatter.formatCompactCurrency(500.0))
    assertEquals("$1.5 mil", ChartScaleFormatter.formatCompactCurrency(1_500.0))
    assertEquals("$5 mil", ChartScaleFormatter.formatCompactCurrency(5_000.0))
    assertEquals("$12 mil", ChartScaleFormatter.formatCompactCurrency(12_000.0))
    assertEquals("$15 mil", ChartScaleFormatter.formatCompactCurrency(15_000.0))
    assertEquals("$1.2 M", ChartScaleFormatter.formatCompactCurrency(1_200_000.0))
    assertEquals("$2 M", ChartScaleFormatter.formatCompactCurrency(2_000_000.0))
  }

  @Test
  fun r3_03_trendLegendEntries_preservesColorsAndFullCategoryNames() {
    val selected = listOf(
      "Supermercado y Despensa Mensual",
      "Transporte y Gasolina",
      "Servicios del Hogar",
      "Restaurantes y Café",
      "Salud y Farmacia",
      "Entretenimiento y Streaming",
      "Educación y Cursos Técnicos"
    )
    val palette = listOf(BluePrimaryDark, RoseAccent, EmeraldAccent, AmberAccent, VioletAccent, CyanAccent)

    val entries = ChartScaleFormatter.buildTrendLegendItems(selected, palette)
    assertEquals("No debe recortar categorías seleccionadas", selected.size, entries.size)
    selected.forEachIndexed { idx, expectedName ->
      assertEquals("El nombre completo debe conservarse sin recortes", expectedName, entries[idx].category)
      assertEquals(palette[idx % palette.size], entries[idx].color)
    }
  }

  private fun buildSampleUiState(): Pair<FlujoUiState, List<String>> {
    val acc = AccountEntity(id = "acc_1", name = "BBVA Débito", type = "DEBIT", balance = 25_000.0)
    val today = FinancialEngine.todayISO()
    val categories = listOf(
      "Supermercado y Despensa",
      "Transporte y Gasolina",
      "Servicios del Hogar",
      "Restaurantes y Café",
      "Salud y Farmacia",
      "Entretenimiento Digital",
      "Compras Departamentales"
    )
    val movements = categories.mapIndexed { idx, cat ->
      MovementEntity(
        id = "mov_$idx",
        date = today,
        type = "EXPENSE",
        amount = 1_200.0 + idx * 350.0,
        accountId = "acc_1",
        title = "Gasto $cat",
        category = cat
      )
    } + MovementEntity(
      id = "mov_inc",
      date = today,
      type = "INCOME",
      amount = 13_000.0,
      accountId = "acc_1",
      title = "Nómina",
      category = "Salario"
    )

    val months6 = listOf(
      MonthBarData(ym = "2026-07", label = "Jul", inc = 9_000.0, exp = 5_000.0),
      MonthBarData(ym = "2026-08", label = "Ago", inc = 10_000.0, exp = 6_200.0),
      MonthBarData(ym = "2026-09", label = "Sep", inc = 11_000.0, exp = 7_500.0),
      MonthBarData(ym = "2026-10", label = "Oct", inc = 12_000.0, exp = 8_000.0),
      MonthBarData(ym = "2026-11", label = "Nov", inc = 13_200.0, exp = 9_100.0),
      MonthBarData(ym = "2026-12", label = "Dic", inc = 13_000.0, exp = 11_000.0)
    )

    val baseMetrics = FinancialEngine.computeMetrics(
      accounts = listOf(acc),
      movements = movements,
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList()
    ).copy(months6 = months6)

    val uiState = FlujoUiState(
      isDbLoading = false,
      accounts = listOf(acc),
      movements = movements,
      metrics = baseMetrics
    )
    return uiState to categories
  }

  @Test
  fun r3_04_dashboardBarChart_displaysNiceCompactYAxisScale() {
    assertEquals(17, BuildConfig.VERSION_CODE)
    assertEquals("6.2.7", BuildConfig.VERSION_NAME)
    assertEquals(8, FlujoControlDatabase.CURRENT_VERSION)

    val (uiState, _) = buildSampleUiState()
    composeRule.setContent {
      MaterialTheme {
        DashboardScreen(
          state = uiState,
          onNavigate = {},
          onOpenNewAccount = {},
          onOpenNewMovement = {},
          onLoadDemo = {},
          onConfirmObligation = {},
          onPayDebtAccount = {}
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("dashboard_bar_y_axis"))
    composeRule.onNodeWithTag("dashboard_bar_y_axis").assertIsDisplayed()
    composeRule.onNodeWithTag("dashboard_bar_y_label_0").assertTextEquals("$15 mil")
    composeRule.onNodeWithTag("dashboard_bar_y_label_1").assertTextEquals("$10 mil")
    composeRule.onNodeWithTag("dashboard_bar_y_label_2").assertTextEquals("$5 mil")
    composeRule.onNodeWithTag("dashboard_bar_y_label_3").assertTextEquals("$0")
  }

  @Test
  fun r3_05_chartsScreen_trendsBottomLegendAndExpandedResponsiveView() {
    val (uiState, categories) = buildSampleUiState()
    composeRule.setContent {
      MaterialTheme {
        ChartsScreen(
          state = uiState,
          onExportHtmlReport = { _, _, _, _ -> },
          onExportCsvReport = {}
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Tendencias en categorías").performClick()
    composeRule.waitForIdle()

    composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("trends_legend_container"))
    composeRule.onNodeWithTag("trends_line_chart_canvas").assertIsDisplayed()
    composeRule.onNodeWithTag("trends_legend_container").assertIsDisplayed()
    assertTrue(
      "No debe truncar con '+N más' dentro de la leyenda de tendencias",
      composeRule.onAllNodesWithText("más", substring = true).fetchSemanticsNodes().isEmpty()
    )
    // Por defecto Tendencias preselecciona las 5 categorías principales sin ocultar ninguna bajo "+N más"
    val topFiveSelected = categories.reversed().take(5)
    topFiveSelected.forEachIndexed { idx, expectedCategory ->
      composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("trends_legend_item_$idx"))
      composeRule.onNodeWithTag("trends_legend_item_$idx").assertIsDisplayed()
      composeRule.onNodeWithText(expectedCategory).assertExists()
    }

    // Expandir gráfica y verificar contenedor completo, cambio de pestaña y botón salir
    composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("expand_trends_chart_button"))
    composeRule.onNodeWithTag("expand_trends_chart_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("fullscreen_chart_container").assertIsDisplayed()
    composeRule.onAllNodes(hasTestTag("trends_line_chart_canvas")).assertCountEquals(2)
    composeRule.onAllNodes(hasTestTag("trends_line_chart_canvas")).onLast().assertIsDisplayed()
    composeRule.onNodeWithTag("fullscreen_chart_mode_DATE_BARS").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("exit_fullscreen_chart_button").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
  }
}
