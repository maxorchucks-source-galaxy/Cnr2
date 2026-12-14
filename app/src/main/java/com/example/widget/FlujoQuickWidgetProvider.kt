package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.QuickAddNotificationManager
import com.example.R
import com.example.ReminderNotificationWorker
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AppLogger
import com.example.domain.FinancialEngine
import com.example.domain.formatMxn0
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Widget 4×1 Rápido con soporte de skins WCAG AA y refresco centralizado para todas las variantes
 * de widgets + notificación silenciosa de acceso rápido.
 */
class FlujoQuickWidgetProvider : AppWidgetProvider() {

  override fun onEnabled(context: Context) {
    super.onEnabled(context)
    refreshAllWidgets(context)
  }

  override fun onReceive(context: Context, intent: Intent) {
    super.onReceive(context, intent)
    if (intent.action == ACTION_REFRESH_WIDGET) {
      refreshAllWidgets(context)
    }
  }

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
        for (appWidgetId in appWidgetIds) {
          appWidgetManager.updateAppWidget(appWidgetId, views)
        }
      } catch (e: Exception) {
        AppLogger.w("QuickWidget", "Error al actualizar FlujoQuickWidget", e)
        val fallback = buildRemoteViewsFromSummary(
          context = context.applicationContext,
          summary = WidgetSummary("Disponible: $0", "Sin pagos próximos"),
          skin = WidgetPreferences.getSkin(context.applicationContext)
        )
        for (appWidgetId in appWidgetIds) {
          appWidgetManager.updateAppWidget(appWidgetId, fallback)
        }
      } finally {
        pendingResult?.finish()
        scope.cancel()
      }
    }
  }

  data class WidgetSummary(
    val liquidLabel: String,
    val nextDueLabel: String
  )

  companion object {
    const val EXTRA_MOVEMENT_TYPE = "extra_movement_type"
    const val ACTION_REFRESH_WIDGET = "com.aistudio.flujocontrol.pro.ACTION_REFRESH_WIDGET"

    suspend fun loadWidgetSummary(context: Context): WidgetSummary {
      val db = FlujoControlDatabase.getDatabase(context.applicationContext)
      val dao = db.dao()
      val accounts = dao.getAllAccountsList()
      if (accounts.isEmpty()) {
        return WidgetSummary(
          liquidLabel = "Crea primero una cuenta",
          nextDueLabel = "Toca Abrir App ›"
        )
      }
      val hideAmounts = ReminderNotificationWorker.isHideNotificationAmountsEnabled(context)
      val liquidCents = dao.getLiquidBalanceSumCents()
      val liquidText = if (hideAmounts) {
        "Disponible: ••••"
      } else {
        "Disp: ${liquidCents.formatMxn0()}"
      }

      val accountsById = accounts.associateBy { it.id }
      val obligations = dao.getAllObligationsList()
      val upcoming = obligations
        .filter { !it.done && !FinancialEngine.isObligationPaidThisPeriod(it, linkedAccount = it.linkedAccountId?.let { id -> accountsById[id] }) }
        .map { ob ->
          val linkedAcc = ob.linkedAccountId?.let { id -> accountsById[id] }
          val due = FinancialEngine.nextUnpaidDueDateIso(ob, cardAccount = linkedAcc)
          Triple(ob, due, FinancialEngine.daysUntil(due))
        }
        .sortedBy { it.third }
        .firstOrNull()

      val nextDueText = if (upcoming != null) {
        val isCreditMsi = upcoming.first.linkedAccountId?.let { accountsById[it]?.type == "CREDIT" } == true &&
          upcoming.first.totalInstallments != null
        val prefix = when {
          upcoming.first.isCutoffNotice -> "Corte:"
          !isCreditMsi && upcoming.third < 0 -> "Vencido:"
          else -> "Próx:"
        }
        "$prefix ${upcoming.first.title} (${upcoming.second.takeLast(5)})"
      } else {
        "Sin pagos próximos"
      }

      return WidgetSummary(
        liquidLabel = liquidText,
        nextDueLabel = nextDueText
      )
    }

    suspend fun buildRemoteViews(
      context: Context,
      skin: WidgetSkin = WidgetPreferences.getSkin(context)
    ): RemoteViews {
      val summary = loadWidgetSummary(context)
      return buildRemoteViewsFromSummary(context, summary, skin)
    }

    fun buildRemoteViewsFromSummary(
      context: Context,
      summary: WidgetSummary,
      skin: WidgetSkin = WidgetPreferences.getSkin(context)
    ): RemoteViews {
      val views = RemoteViews(context.packageName, R.layout.flujo_quick_widget)
      views.setTextViewText(R.id.widget_liquid_balance, summary.liquidLabel)
      views.setTextViewText(R.id.widget_next_due, summary.nextDueLabel)

      WidgetPreferences.applySkinContainerAndText(
        views = views,
        skin = skin,
        rootId = R.id.widget_root_container,
        primaryTextIds = listOf(R.id.widget_title),
        secondaryTextIds = listOf(R.id.widget_next_due),
        positiveTextIds = listOf(R.id.widget_liquid_balance),
        accentTextIds = listOf(R.id.widget_open_app)
      )

      views.setOnClickPendingIntent(
        R.id.btn_widget_income,
        createQuickMovementPendingIntent(context, "INCOME", 101)
      )
      views.setOnClickPendingIntent(
        R.id.btn_widget_expense,
        createQuickMovementPendingIntent(context, "EXPENSE", 102)
      )
      views.setOnClickPendingIntent(
        R.id.btn_widget_transfer,
        createQuickMovementPendingIntent(context, "TRANSFER", 103)
      )

      val openAppIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
      val openAppPendingIntent = PendingIntent.getActivity(
        context,
        100,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
      )
      views.setOnClickPendingIntent(R.id.widget_open_app, openAppPendingIntent)
      views.setOnClickPendingIntent(R.id.widget_title, openAppPendingIntent)
      views.setOnClickPendingIntent(R.id.widget_summary_row, openAppPendingIntent)
      return views
    }

    fun refreshAllWidgets(context: Context, refreshNotification: Boolean = true) {
      val appContext = context.applicationContext
      if (refreshNotification) {
        QuickAddNotificationManager.refreshIfEnabled(appContext, allowStartService = false)
      }
      val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
      scope.launch {
        try {
          val manager = AppWidgetManager.getInstance(appContext)
          val skin = WidgetPreferences.getSkin(appContext)

          val quickIds = manager.getAppWidgetIds(ComponentName(appContext, FlujoQuickWidgetProvider::class.java))
          if (quickIds != null && quickIds.isNotEmpty()) {
            val v = buildRemoteViews(appContext, skin)
            quickIds.forEach { manager.updateAppWidget(it, v) }
          }

          val compactIds = manager.getAppWidgetIds(ComponentName(appContext, FlujoCompactWidgetProvider::class.java))
          if (compactIds != null && compactIds.isNotEmpty()) {
            val v = FlujoCompactWidgetProvider.buildRemoteViews(appContext, skin)
            compactIds.forEach { manager.updateAppWidget(it, v) }
          }

          val summaryIds = manager.getAppWidgetIds(ComponentName(appContext, FlujoSummaryWidgetProvider::class.java))
          if (summaryIds != null && summaryIds.isNotEmpty()) {
            val v = FlujoSummaryWidgetProvider.buildRemoteViews(appContext, skin)
            summaryIds.forEach { manager.updateAppWidget(it, v) }
          }

          val insightsIds = manager.getAppWidgetIds(ComponentName(appContext, FlujoInsightsWidgetProvider::class.java))
          if (insightsIds != null && insightsIds.isNotEmpty()) {
            val v = FlujoInsightsWidgetProvider.buildRemoteViews(appContext, skin)
            insightsIds.forEach { manager.updateAppWidget(it, v) }
          }
        } catch (e: Exception) {
          AppLogger.w("WidgetRefresh", "Error al refrescar widgets", e)
        } finally {
          scope.cancel()
        }
      }
    }

    fun updateAppWidget(
      context: Context,
      appWidgetManager: AppWidgetManager,
      appWidgetId: Int
    ) {
      val views = buildRemoteViewsFromSummary(
        context,
        WidgetSummary("Disponible: $0", "Sin pagos próximos"),
        WidgetPreferences.getSkin(context)
      )
      appWidgetManager.updateAppWidget(appWidgetId, views)
      refreshAllWidgets(context)
    }

    internal fun createQuickMovementPendingIntent(
      context: Context,
      movementType: String,
      requestCode: Int
    ): PendingIntent {
      val intent = Intent(context, QuickMovementWidgetActivity::class.java).apply {
        putExtra(EXTRA_MOVEMENT_TYPE, movementType)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
      }
      return PendingIntent.getActivity(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
      )
    }

    internal fun createOpenScreenPendingIntent(
      context: Context,
      screenRoute: String,
      requestCode: Int
    ): PendingIntent {
      val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(ReminderNotificationWorker.EXTRA_OPEN_SCREEN, screenRoute)
      }
      return PendingIntent.getActivity(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
      )
    }
  }
}
