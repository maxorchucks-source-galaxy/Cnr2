package com.example

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.FinancialEngine
import com.example.domain.FinancialMetrics
import com.example.domain.HomePrivacyAndSummaryFormatter
import com.example.domain.InteractiveChartHelper
import com.example.domain.Money
import com.example.domain.MonthBarData
import com.example.ui.screens.ChartsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.ExchangeRatesState
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import com.example.widget.FlujoCompactWidgetProvider
import com.example.widget.FlujoInsightsWidgetProvider
import com.example.widget.FlujoQuickWidgetProvider
import com.example.widget.FlujoSummaryWidgetProvider
import com.example.widget.WidgetChartBitmapRenderer
import com.example.widget.WidgetCustomThemeColors
import com.example.widget.WidgetPreferences
import com.example.widget.WidgetSkin
import com.example.widget.WidgetThemePart
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Ronda 6.2.31 (code 41, BD v11 sin migración):
 * 1. Gráficas principales interactivas (etiqueta, monto exacto con centavos, conteo, cierre y limpieza al cambiar periodo).
 * 2. Cabecera con centavos exactos sin pasar por Double, montos largos/negativos, igual alto y saldos ocultos.
 * 3. Drilldown del ranking de categorías: suma exacta, filtros de periodo/flujo/cuenta y máscara de privacidad.
 * 4. hideAmountsOnHome = true enmascara todos los widgets (incluyendo bitmap de gráfica); false los muestra.
 * 5. Tema personalizado de widgets por partes (11 partes): persiste, hex inválido cae a DARK, preset conserva custom.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PhasePanelWidgets631Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
  }

  @After
  fun tearDown() {
    context.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
  }

  @Test
  fun t01_dashboardMainChartsSelection_showsExactCentsCountAndClearsOnPeriodChange() {
    assertTrue("VERSION_CODE debe ser >= 41", BuildConfig.VERSION_CODE >= 41)
    assertTrue("CURRENT_VERSION debe ser >= 11", FlujoControlDatabase.CURRENT_VERSION >= 11)

    // Helpers puros: gráfica vacía y en cero no truenan ni inventan montos
    assertNull(InteractiveChartHelper.hitTestBarColumn(10f, 300f, 0))
    assertNull(InteractiveChartHelper.buildDashboardBarSelection(emptyList(), 0))
    assertNull(InteractiveChartHelper.hitTestDonutSlice(50f, 50f, 100f, 100f, 20f, emptyList()))

    val months = listOf(
      MonthBarData("2026-07", "Jul", 10_000.50, 4_250.25, incCents = 1_000_050L, expCents = 425_025L, movementCount = 3),
      MonthBarData("2026-08", "Ago", 0.0, 0.0, incCents = 0L, expCents = 0L, movementCount = 0),
      MonthBarData("2026-09", "Sep", 12_000.00, 6_000.00, incCents = 1_200_000L, expCents = 600_000L, movementCount = 5)
    )
    val barDetail = InteractiveChartHelper.buildDashboardBarSelection(months, 0)
    assertNotNull(barDetail)
    assertEquals("Jul 2026", barDetail!!.fullLabel)
    assertEquals(1_000_050L, barDetail.incomeCents)
    assertEquals(425_025L, barDetail.expenseCents)
    assertEquals(575_025L, barDetail.netCents)
    assertEquals(3, barDetail.movementCount)

    // Mes en cero devuelve ceros exactos sin excepción
    val zeroDetail = InteractiveChartHelper.buildDashboardBarSelection(months, 1)!!
    assertEquals(0L, zeroDetail.incomeCents)
    assertEquals(0L, zeroDetail.expenseCents)
    assertEquals(0, zeroDetail.movementCount)

    // Hit-test en dona: centro (hoyo) devuelve null, parte superior derecha devuelve primera rebanada
    val metricsWithCats = FinancialMetrics(
      byCat = listOf("Alimentación" to 750.50, "Transporte" to 249.50),
      byCatCents = listOf("Alimentación" to 75_050L, "Transporte" to 24_950L),
      byCatCounts = mapOf("Alimentación" to 4, "Transporte" to 2),
      months6 = months
    )
    val slices = InteractiveChartHelper.buildDashboardDonutSlices(metricsWithCats)
    assertEquals(2, slices.size)
    assertNull(InteractiveChartHelper.hitTestDonutSlice(58f, 58f, 116f, 116f, 24f, slices))
    assertEquals(0, InteractiveChartHelper.hitTestDonutSlice(85f, 20f, 116f, 116f, 24f, slices))
    val donutDetail = InteractiveChartHelper.buildDashboardDonutSelection(slices, 0)!!
    assertEquals("Alimentación", donutDetail.label)
    assertEquals(75_050L, donutDetail.amountCents)
    assertEquals(4, donutDetail.movementCount)

    // UI Compose: seleccionar mes en barras, verificar detalle exacto con centavos y limpiar al cambiar periodo
    var currentState by mutableStateOf(FlujoUiState(isDbLoading = false, metrics = metricsWithCats))
    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        DashboardScreen(
          state = currentState,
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
    composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("dashboard_bar_month_btn_0"))
    composeRule.onNodeWithTag("dashboard_bar_month_btn_0").performClick()
    composeRule.waitForIdle()
    composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag("dashboard_bar_selection_panel"))
    composeRule.onNodeWithTag("dashboard_bar_selection_panel").assertIsDisplayed()
    composeRule.onNodeWithText("Jul 2026").assertIsDisplayed()
    composeRule.onNodeWithText("$10,000.50").assertIsDisplayed()
    composeRule.onNodeWithText("$4,250.25").assertIsDisplayed()

    // Cambiar datos/periodo limpia la selección automáticamente
    val nextMonths = months.mapIndexed { idx, m ->
      if (idx == 0) m.copy(ym = "2026-10", label = "Oct") else m
    }
    composeRule.runOnIdle {
      currentState = currentState.copy(metrics = currentState.metrics.copy(months6 = nextMonths))
    }
    composeRule.waitForIdle()
    composeRule.onAllNodes(hasTestTag("dashboard_bar_selection_panel")).fetchSemanticsNodes().let {
      assertTrue("Cambiar periodo debe limpiar la selección de la gráfica", it.isEmpty())
    }
  }

  @Test
  fun t02_topBarHeader_showsExactCentsWithoutDouble_longAmountsNegativeAndHidden() {
    // Formato directo desde Cents (Long) sin pasar por Double ni redondear
    val exactLiquid = HomePrivacyAndSummaryFormatter.buildSummaryPillContent("DISPONIBLE HOY", 2_009_537L, hideAmounts = false)
    val longDebt = HomePrivacyAndSummaryFormatter.buildSummaryPillContent("DEUDAS", 123_456_789L, hideAmounts = false)
    val negLiquid = HomePrivacyAndSummaryFormatter.buildSummaryPillContent("DISPONIBLE HOY", -999_999_999L, hideAmounts = false)
    val maskedDebt = HomePrivacyAndSummaryFormatter.buildSummaryPillContent("DEUDAS", 123_456_789L, hideAmounts = true)

    assertEquals("$20,095.37", exactLiquid.amountText)
    assertEquals("$1,234,567.89", longDebt.amountText)
    assertEquals("-$9,999,999.99", negLiquid.amountText)
    assertEquals(HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT, maskedDebt.amountText)
    assertFalse(longDebt.amountText.contains("..."))
    assertFalse(negLiquid.amountText.contains("..."))

    // FinancialEngine.computeMetrics expone liquidCents y debtCents exactos
    val metrics = FinancialEngine.computeMetrics(
      accounts = listOf(
        AccountEntity(id = "a1", name = "Débito", type = "DEBIT", balanceCents = 2_009_537L),
        AccountEntity(id = "a2", name = "TDC", type = "CREDIT", balanceCents = 123_456_789L)
      ),
      movements = emptyList(),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList()
    )
    assertEquals(2_009_537L, metrics.liquidCents)
    assertEquals(123_456_789L, metrics.debtCents)

    // Auto-reducción de fuente en montos largos sin bajar del mínimo legible
    val shortSp = HomePrivacyAndSummaryFormatter.resolvePillAmountFontSizeSp("$100.00", 160f)
    val longSp = HomePrivacyAndSummaryFormatter.resolvePillAmountFontSizeSp("-$9,999,999.99", 160f)
    assertTrue("Monto largo debe reducir fuente ($longSp < $shortSp)", longSp < shortSp)
    assertTrue("Fuente mínima debe mantenerse legible (>= 10sp)", longSp >= 10.0f)

    // Render Compose a 360dp verificando centavos, igual alto y cero desborde
    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        Box(modifier = Modifier.width(360.dp)) {
          NativeTopBar(
            liquid = 20_095.37,
            debt = -1_234_567.89,
            liquidCents = 2_009_537L,
            debtCents = -123_456_789L,
            hideAmounts = false,
            isDarkTheme = true,
            showTelemetryBar = false,
            showCurrencyBar = false,
            exchangeRates = ExchangeRatesState(),
            onRefreshRates = {},
            onOpenCurrencyHistory = {},
            onOpenDrawer = {},
            onOpenCopilot = {},
            onToggleTheme = {},
            onNewMovement = {}
          )
        }
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("topbar_pill_liquid_amount").assertIsDisplayed().assertTextEquals("$20,095.37")
    composeRule.onNodeWithTag("topbar_pill_debt_amount").assertIsDisplayed().assertTextEquals("-$1,234,567.89")

    val liquidPillBounds = composeRule.onNodeWithTag("topbar_pill_liquid").getUnclippedBoundsInRoot()
    val debtPillBounds = composeRule.onNodeWithTag("topbar_pill_debt").getUnclippedBoundsInRoot()
    val liquidHeight = liquidPillBounds.bottom - liquidPillBounds.top
    val debtHeight = debtPillBounds.bottom - debtPillBounds.top
    assertEquals(liquidHeight.value, debtHeight.value, 1.0f)
    assertTrue("Píldora de deuda no debe salirse de 360dp", debtPillBounds.right <= 360.dp + 1.dp)
  }

  @Test
  fun t03_categoryRankingDrilldown_matchesCardTotalExactly_respectsPeriodFlowAccountAndMask() {
    val today = LocalDate.now()
    val ym = today.format(DateTimeFormatter.ofPattern("yyyy-MM"))
    val d1 = "$ym-01"
    val d2 = today.format(DateTimeFormatter.ISO_LOCAL_DATE)
    val prevMonthDate = today.minusMonths(1).withDayOfMonth(15).format(DateTimeFormatter.ISO_LOCAL_DATE)
    val startDate = "$ym-01"
    val endDate = d2

    val accCash = AccountEntity(id = "acc_cash", name = "Efectivo", type = "CASH", balanceCents = 1_000_000L)
    val accCard = AccountEntity(id = "acc_card", name = "BBVA Débito", type = "DEBIT", balanceCents = 2_000_000L)
    val accountsById = mapOf(accCash.id to accCash, accCard.id to accCard)

    val m1 = MovementEntity(id = "m1", date = d1, type = "EXPENSE", amountCents = 12_345L, accountId = "acc_cash", title = "Tacos", category = "Alimentación")
    val m2 = MovementEntity(id = "m2", date = d2, type = "EXPENSE", amountCents = 34_567L, accountId = "acc_card", title = "Súper", category = "  alimentacion  ")
    val mIncome = MovementEntity(id = "m3", date = d2, type = "INCOME", amountCents = 99_999L, accountId = "acc_card", title = "Reembolso", category = "Alimentación")
    val mOld = MovementEntity(id = "m4", date = prevMonthDate, type = "EXPENSE", amountCents = 50_000L, accountId = "acc_cash", title = "Cena mes pasado", category = "Alimentación")
    val mOtherCat = MovementEntity(id = "m5", date = d2, type = "EXPENSE", amountCents = 8_000L, accountId = "acc_cash", title = "Uber", category = "Transporte")
    val allMovs = listOf(m1, m2, mIncome, mOld, mOtherCat)

    val normKey = FinancialEngine.normalizeCategoryKey("Alimentación")
    val allAccResult = InteractiveChartHelper.resolveCategoryDrilldownMovements(
      allMovements = allMovs,
      accountsById = accountsById,
      startDate = startDate,
      endDate = endDate,
      selectedAccountId = "ALL",
      selectedCategoryFlow = "EXPENSE",
      normalizedCategoryKey = normKey,
      categoryDisplayName = "Alimentación",
      periodLabel = "Mensual",
      dominantFlow = "EXPENSE"
    )
    assertEquals(2, allAccResult.movementCount)
    assertEquals(46_912L, allAccResult.totalCents)
    assertEquals(listOf("m2", "m1"), allAccResult.movements.map { it.id }) // más reciente primero

    // Filtro por cuenta específica
    val cashOnlyResult = InteractiveChartHelper.resolveCategoryDrilldownMovements(
      allMovements = allMovs,
      accountsById = accountsById,
      startDate = startDate,
      endDate = endDate,
      selectedAccountId = "acc_cash",
      selectedCategoryFlow = "EXPENSE",
      normalizedCategoryKey = normKey,
      categoryDisplayName = "Alimentación",
      periodLabel = "Mensual",
      dominantFlow = "EXPENSE"
    )
    assertEquals(1, cashOnlyResult.movementCount)
    assertEquals(12_345L, cashOnlyResult.totalCents)
    assertEquals("m1", cashOnlyResult.movements.first().id)

    // UI Compose: tocar tarjeta Alimentación abre drilldown y tocar fila dispara onEditMovement
    var editedId: String? = null
    val state = FlujoUiState(
      isDbLoading = false,
      accounts = listOf(accCash, accCard),
      movements = allMovs,
      hideAmountsOnHome = false
    )
    composeRule.setContent {
      MyApplicationTheme(darkTheme = true) {
        ChartsScreen(
          state = state,
          onExportHtmlReport = { _, _, _, _ -> },
          onExportCsvReport = {},
          onEditMovement = { editedId = it.id }
        )
      }
    }
    composeRule.waitForIdle()
    val cardTag = "ranking_category_card_$normKey"
    composeRule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasTestTag(cardTag))
    composeRule.onNodeWithTag(cardTag).performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("drilldown_total_amount").assertIsDisplayed().assertTextEquals(Money.formatCents2(46_912L))
    composeRule.onNodeWithTag("drilldown_movement_row_m2").assertIsDisplayed().performClick()
    assertEquals("m2", editedId)
    composeRule.onNodeWithTag("drilldown_close_btn").performClick()
  }

  @Test
  fun t04_hideAmountsOnHome_masksAllWidgetsAndChartBitmap_andUnmasksWhenFalse(): Unit = runBlocking {
    val db = FlujoControlDatabase.getDatabase(context)
    val dao = db.dao()
    val todayIso = FinancialEngine.todayISO()
    dao.upsertAccount(AccountEntity(id = "a_priv", name = "Nómina", type = "DEBIT", balanceCents = 1_234_567L))
    dao.upsertMovement(
      MovementEntity(
        id = "m_priv",
        date = todayIso,
        type = "EXPENSE",
        amountCents = 45_600L,
        accountId = "a_priv",
        title = "Despensa",
        category = "Alimentación"
      )
    )
    dao.upsertGoal(
      GoalEntity(id = "g_priv", name = "Viaje", targetCents = 2_000_000L, savedCents = 500_000L, deadline = "2027-12-31")
    )
    dao.upsertObligation(
      ObligationEntity(
        id = "o_priv",
        title = "Renta Depto",
        type = "EXPENSE",
        category = "Vivienda",
        amountCents = 850_000L,
        frequency = "MONTHLY",
        dayOfMonth = 5
      )
    )

    val root = FrameLayout(context)
    val prefs = context.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)

    // 1. Con hideAmountsOnHome = true -> ningún monto visible en los 4 widgets ni en el bitmap
    prefs.edit().putBoolean(MainViewModel.PREF_HIDE_AMOUNTS_ON_HOME, true).commit()

    val compactHidden = FlujoCompactWidgetProvider.buildRemoteViews(context).apply(context, root)
    val quickHidden = FlujoQuickWidgetProvider.buildRemoteViews(context).apply(context, root)
    val summaryHidden = FlujoSummaryWidgetProvider.buildRemoteViews(context).apply(context, root)
    val insightsHidden = FlujoInsightsWidgetProvider.buildRemoteViews(context).apply(context, root)

    val compactBalHidden = compactHidden.findViewById<TextView>(R.id.widget_compact_balance).text.toString()
    assertEquals(HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT, compactBalHidden)

    val quickBalHidden = quickHidden.findViewById<TextView>(R.id.widget_liquid_balance).text.toString()
    assertTrue("Quick widget debe enmascarar saldo: $quickBalHidden", quickBalHidden.contains(HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT))
    assertFalse("Quick widget no debe filtrar dígitos del saldo: $quickBalHidden", quickBalHidden.contains("12,345"))
    assertNotNull(quickHidden.findViewById<View>(R.id.btn_widget_income))
    assertNotNull(quickHidden.findViewById<View>(R.id.btn_widget_expense))
    assertNotNull(quickHidden.findViewById<View>(R.id.btn_widget_transfer))

    val summaryGoalHidden = summaryHidden.findViewById<TextView>(R.id.widget_summary_goal_text).text.toString()
    val summaryAdvisorHidden = summaryHidden.findViewById<TextView>(R.id.widget_summary_advisor_body).text.toString()
    assertTrue("Meta debe enmascararse: $summaryGoalHidden", summaryGoalHidden.contains(HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT))
    assertFalse("Meta no debe mostrar monto real: $summaryGoalHidden", summaryGoalHidden.contains("5,000"))
    assertFalse("Asesor no debe filtrar monto real: $summaryAdvisorHidden", summaryAdvisorHidden.contains("8,500"))

    // Tasas de cambio siguen visibles en Insights
    val ratesHidden = insightsHidden.findViewById<TextView>(R.id.widget_insights_rates_title).text.toString()
    assertTrue("Las divisas deben seguir visibles: $ratesHidden", ratesHidden.contains("USD") && ratesHidden.contains("HK$"))

    // Bitmap de gráfica enmascarado vs visible
    val movs = dao.getAllMovementsList()
    val accs = dao.getAllAccountsList()
    assertEquals("Gastos 7d: ${HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT}", WidgetChartBitmapRenderer.formatExpenseChartHeader(7, 45_600L, hideAmounts = true))
    assertEquals("Gastos 7d: $456", WidgetChartBitmapRenderer.formatExpenseChartHeader(7, 45_600L, hideAmounts = false))
    val hiddenBmp: Bitmap = WidgetChartBitmapRenderer.renderRecentExpenseBarsBitmap(movs, WidgetSkin.DARK, accounts = accs, hideAmounts = true)
    val visibleBmp: Bitmap = WidgetChartBitmapRenderer.renderRecentExpenseBarsBitmap(movs, WidgetSkin.DARK, accounts = accs, hideAmounts = false)
    assertFalse("El bitmap enmascarado no debe ser idéntico al visible", hiddenBmp.sameAs(visibleBmp))

    // 2. Con hideAmountsOnHome = false -> montos visibles nuevamente
    prefs.edit().putBoolean(MainViewModel.PREF_HIDE_AMOUNTS_ON_HOME, false).commit()
    val compactVisible = FlujoCompactWidgetProvider.buildRemoteViews(context).apply(context, root)
    val quickVisible = FlujoQuickWidgetProvider.buildRemoteViews(context).apply(context, root)
    val summaryVisible = FlujoSummaryWidgetProvider.buildRemoteViews(context).apply(context, root)

    assertTrue(compactVisible.findViewById<TextView>(R.id.widget_compact_balance).text.toString().contains("12,345"))
    assertTrue(quickVisible.findViewById<TextView>(R.id.widget_liquid_balance).text.toString().contains("12,345"))
    assertTrue(summaryVisible.findViewById<TextView>(R.id.widget_summary_goal_text).text.toString().contains("5,000"))
    Unit
  }

  @Test
  fun t05_customWidgetTheme_persistsAllParts_invalidHexFallsBackToDark_andPresetPreservesCustom(): Unit = runBlocking {
    val customPalette = WidgetCustomThemeColors(
      backgroundHex = "#111827",
      cardSurfaceHex = "#1F2937",
      primaryTextHex = "#F9FAFB",
      secondaryTextHex = "#D1D5DB",
      positiveTextHex = "#10B981",
      negativeTextHex = "#FB7185",
      accentTextHex = "#38BDF8",
      buttonBackgroundHex = "#7C3AED",
      buttonContentHex = "#FEF08A",
      borderHex = "#6366F1",
      chartBarHex = "#2DD4BF"
    )
    assertTrue(WidgetPreferences.saveCustomThemeColors(context, customPalette, activateCustom = true))
    assertEquals(WidgetSkin.CUSTOM, WidgetPreferences.getSkin(context))
    assertEquals(customPalette, WidgetPreferences.getCustomThemeColors(context))

    val resolved = WidgetPreferences.resolveTheme(context)
    assertTrue(resolved.isCustom)
    assertEquals(android.graphics.Color.parseColor("#111827"), resolved.backgroundColor)
    assertEquals(android.graphics.Color.parseColor("#FEF08A"), resolved.buttonContentColor)
    assertEquals(android.graphics.Color.parseColor("#2DD4BF"), resolved.chartBarColor)

    // Aplicar en los 4 providers y verificar colores + bitmap de fondo redondeado
    val root = FrameLayout(context)
    val quickView = FlujoQuickWidgetProvider.buildRemoteViews(context).apply(context, root)
    val compactView = FlujoCompactWidgetProvider.buildRemoteViews(context).apply(context, root)
    val summaryView = FlujoSummaryWidgetProvider.buildRemoteViews(context).apply(context, root)
    val insightsView = FlujoInsightsWidgetProvider.buildRemoteViews(context).apply(context, root)

    assertEquals(View.VISIBLE, quickView.findViewById<ImageView>(R.id.widget_bg_image).visibility)
    assertNotNull(quickView.findViewById<ImageView>(R.id.widget_bg_image).drawable)
    assertEquals(
      android.graphics.Color.parseColor("#FEF08A"),
      quickView.findViewById<TextView>(R.id.btn_widget_income_label).currentTextColor
    )
    assertEquals(View.VISIBLE, compactView.findViewById<ImageView>(R.id.widget_bg_image).visibility)
    assertEquals(View.VISIBLE, summaryView.findViewById<ImageView>(R.id.widget_bg_image).visibility)
    assertEquals(View.VISIBLE, insightsView.findViewById<ImageView>(R.id.widget_bg_image).visibility)

    // Cambiar a preset LIGHT NO borra los colores personalizados guardados
    WidgetPreferences.setSkin(context, WidgetSkin.LIGHT)
    assertEquals(WidgetSkin.LIGHT, WidgetPreferences.getSkin(context))
    assertFalse(WidgetPreferences.resolveTheme(context).isCustom)
    assertEquals(customPalette, WidgetPreferences.getCustomThemeColors(context))

    // Volver a CUSTOM recupera todo intacto
    WidgetPreferences.setSkin(context, WidgetSkin.CUSTOM)
    assertEquals(
      android.graphics.Color.parseColor("#7C3AED"),
      WidgetPreferences.resolveTheme(context).buttonBackgroundColor
    )

    // Hex inválido en prefs cae a skin por defecto (DARK) sin tronar
    context.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)
      .edit()
      .putString(WidgetPreferences.customPartPrefKey(WidgetThemePart.BACKGROUND), "INVALID_HEX")
      .commit()
    val fallbackTheme = WidgetPreferences.resolveTheme(context)
    assertEquals(WidgetSkin.DARK, fallbackTheme.skin)
    assertFalse(fallbackTheme.isCustom)
    assertNotEquals(android.graphics.Color.parseColor("#111827"), fallbackTheme.backgroundColor)

    // Contraste bajo detectado sin bloquear guardado
    val lowContrast = customPalette.copy(backgroundHex = "#1A1A1A", primaryTextHex = "#222222")
    val warnings = WidgetPreferences.evaluateLowContrastWarnings(lowContrast)
    assertTrue("Debe advertir contraste bajo en texto principal/fondo", warnings.any { it.pairLabel.contains("Texto principal") })
    Unit
  }
}
