package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.example.R
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AppLogger
import com.example.domain.AppScreen
import com.example.domain.FinancialEngine
import com.example.domain.HomePrivacyAndSummaryFormatter
import com.example.domain.formatMxn0
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Widget Resumen Integral (4×2):
 * Reutiliza `FinancialEngine.computeMetrics`, `computeHealthScoreBreakdown` y `buildAdvice`
 * con privacidad unificada `hideAmountsOnHome` y tema personalizable por partes.
 */
class FlujoSummaryWidgetProvider : AppWidgetProvider() {

  override fun onUpdate(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetIds: IntArray
  ) {
    val pendingResult = goAsync()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    scope.launch {
      try {
        val views = buildRemoteViews(context.applicationContext)
        for (id in appWidgetIds) {
          appWidgetManager.updateAppWidget(id, views)
        }
      } catch (e: Exception) {
        AppLogger.w("SummaryWidget", "Error al actualizar widget resumen", e)
      } finally {
        pendingResult?.finish()
        scope.cancel()
      }
    }
  }

  data class SummaryWidgetData(
    val score: Int,
    val pillarsLabel: String,
    val noticesLabel: String,
    val goalTitle: String,
    val goalSubtitle: String,
    val goalProgressPct: Int,
    val advisorTitle: String,
    val advisorBody: String
  )

  companion object {
    suspend fun loadSummaryData(context: Context): SummaryWidgetData {
      val appContext = context.applicationContext
      val dao = FlujoControlDatabase.getDatabase(appContext).dao()
      val accounts = dao.getAllAccountsList()
      val movements = dao.getAllMovementsList()
      val obligations = dao.getAllObligationsList()
      val budgets = dao.getAllBudgetsList()
      val goals = dao.getAllGoalsList()

      val metrics = FinancialEngine.computeMetrics(accounts, movements, obligations, budgets, goals)
      val breakdown = FinancialEngine.computeHealthScoreBreakdown(metrics, budgets, goals)
      val advice = FinancialEngine.buildAdvice(accounts, budgets, goals, metrics).firstOrNull()
      val hideAmounts = WidgetPreferences.shouldMaskWidgetAmounts(appContext)

      val pillarsText = "Ahorro ${breakdown.pillarSavings} • Liq ${breakdown.pillarLiquidity}\n" +
        "Uso ${breakdown.pillarUtilization} • Punt ${breakdown.pillarPunctuality} • Ppto ${breakdown.pillarBudget}"

      val nextNotices = metrics.next14.take(2)
      val noticesText = if (nextNotices.isEmpty()) {
        "Sin pagos próximos en 14 días"
      } else {
        nextNotices.joinToString("\n") { item ->
          val tag = if (item.obligation.isCutoffNotice) "Corte" else "Pago"
          "$tag: ${item.obligation.title} (${item.due.takeLast(5)})"
        }
      }

      val primaryGoal = goals.firstOrNull { it.saved < it.target } ?: goals.firstOrNull()
      val goalTitle: String
      val goalSub: String
      val goalPct: Int
      if (primaryGoal != null) {
        val ratio = if (primaryGoal.target > 0.0) (primaryGoal.saved / primaryGoal.target).coerceIn(0.0, 1.0) else 0.0
        goalPct = (ratio * 100.0).roundToInt().coerceIn(0, 100)
        goalTitle = "${primaryGoal.name} ($goalPct%)"
        goalSub = if (hideAmounts) {
          "${HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT} ($goalPct%)"
        } else {
          "${primaryGoal.savedCents.formatMxn0()} / ${primaryGoal.targetCents.formatMxn0()}"
        }
      } else {
        goalPct = 0
        goalTitle = "Metas de ahorro"
        goalSub = "Crea una meta para ahorrar"
      }

      val rawAdvisorTitle = advice?.title ?: "Asesor financiero"
      val rawAdvisorBody = advice?.body ?: "Revisa tus métricas agregadas sin enviar datos fuera del equipo."
      val advisorTitle = if (hideAmounts) WidgetPreferences.maskAmountsInFreeText(rawAdvisorTitle) else rawAdvisorTitle
      val advisorBody = if (hideAmounts) WidgetPreferences.maskAmountsInFreeText(rawAdvisorBody) else rawAdvisorBody

      return SummaryWidgetData(
        score = breakdown.totalScore,
        pillarsLabel = pillarsText,
        noticesLabel = noticesText,
        goalTitle = goalTitle,
        goalSubtitle = goalSub,
        goalProgressPct = goalPct,
        advisorTitle = advisorTitle,
        advisorBody = advisorBody
      )
    }

    suspend fun buildRemoteViews(
      context: Context,
      skin: WidgetSkin = WidgetPreferences.getSkin(context)
    ): RemoteViews {
      val appContext = context.applicationContext
      val resolvedTheme = WidgetPreferences.resolveTheme(appContext, skinOverride = skin)
      val data = try {
        loadSummaryData(appContext)
      } catch (_: Exception) {
        SummaryWidgetData(
          score = 50,
          pillarsLabel = "Ahorro 10 • Liq 10\nUso 10 • Punt 10 • Ppto 10",
          noticesLabel = "Sin avisos próximos",
          goalTitle = "Metas de ahorro",
          goalSubtitle = "Sin metas registradas",
          goalProgressPct = 0,
          advisorTitle = "Asesor financiero",
          advisorBody = "Abre FlujoControl para ver tu diagnóstico."
        )
      }

      val views = RemoteViews(appContext.packageName, R.layout.flujo_summary_widget)
      views.setTextViewText(R.id.widget_summary_health_score, "Salud: ${data.score}/100")
      views.setTextViewText(R.id.widget_summary_pillars, data.pillarsLabel)
      views.setTextViewText(R.id.widget_summary_notices_text, data.noticesLabel)
      views.setTextViewText(R.id.widget_summary_goal_label, data.goalTitle)
      views.setTextViewText(R.id.widget_summary_goal_text, data.goalSubtitle)
      views.setProgressBar(R.id.widget_summary_goal_progress, 100, data.goalProgressPct, false)
      views.setTextViewText(R.id.widget_summary_advisor_title, data.advisorTitle)
      views.setTextViewText(R.id.widget_summary_advisor_body, data.advisorBody)

      val useNegativeScore = resolvedTheme.isCustom && data.score < 50
      WidgetPreferences.applySkinContainerAndText(
        views = views,
        skin = resolvedTheme.skin,
        rootId = R.id.widget_root_container,
        primaryTextIds = listOf(
          R.id.widget_summary_notices_text,
          R.id.widget_summary_goal_text
        ),
        secondaryTextIds = listOf(
          R.id.widget_summary_title,
          R.id.widget_summary_pillars,
          R.id.widget_summary_advisor_body
        ),
        positiveTextIds = if (useNegativeScore) {
          listOf(R.id.widget_summary_goal_label)
        } else {
          listOf(R.id.widget_summary_health_score, R.id.widget_summary_goal_label)
        },
        negativeTextIds = if (useNegativeScore) {
          listOf(R.id.widget_summary_health_score)
        } else {
          emptyList()
        },
        accentTextIds = listOf(
          R.id.widget_summary_notices_label,
          R.id.widget_summary_advisor_title
        ),
        resolvedTheme = resolvedTheme,
        bgImageId = R.id.widget_bg_image,
        surfaceBgImageIds = listOf(
          R.id.widget_summary_obligations_bg,
          R.id.widget_summary_goal_bg,
          R.id.widget_summary_advisor_bg
        ),
        bgWidthPx = 640,
        bgHeightPx = 300
      )

      views.setOnClickPendingIntent(
        R.id.widget_summary_health_area,
        FlujoQuickWidgetProvider.createOpenScreenPendingIntent(appContext, AppScreen.COACH.route, 301)
      )
      views.setOnClickPendingIntent(
        R.id.widget_summary_obligations_area,
        FlujoQuickWidgetProvider.createOpenScreenPendingIntent(appContext, AppScreen.OBLIGATIONS.route, 302)
      )
      views.setOnClickPendingIntent(
        R.id.widget_summary_goal_area,
        FlujoQuickWidgetProvider.createOpenScreenPendingIntent(appContext, AppScreen.GOALS.route, 303)
      )
      views.setOnClickPendingIntent(
        R.id.widget_summary_advisor_area,
        FlujoQuickWidgetProvider.createOpenScreenPendingIntent(appContext, AppScreen.AICOPILOT.route, 304)
      )
      return views
    }
  }
}
