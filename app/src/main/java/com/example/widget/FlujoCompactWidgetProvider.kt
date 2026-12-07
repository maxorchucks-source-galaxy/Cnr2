package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.example.R
import com.example.ReminderNotificationWorker
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AppLogger
import com.example.domain.AppScreen
import com.example.domain.formatMxn0
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Widget Compacto (2×1): muestra el saldo líquido disponible y un botón directo de "+ Gasto".
 */
class FlujoCompactWidgetProvider : AppWidgetProvider() {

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
        AppLogger.w("CompactWidget", "Error al actualizar widget compacto", e)
      } finally {
        pendingResult?.finish()
        scope.cancel()
      }
    }
  }

  companion object {
    suspend fun buildRemoteViews(
      context: Context,
      skin: WidgetSkin = WidgetPreferences.getSkin(context)
    ): RemoteViews {
      val appContext = context.applicationContext
      val views = RemoteViews(appContext.packageName, R.layout.flujo_compact_widget)
      val hideAmounts = ReminderNotificationWorker.isHideNotificationAmountsEnabled(appContext)
      val balanceLabel = try {
        val dao = FlujoControlDatabase.getDatabase(appContext).dao()
        val accounts = dao.getAllAccountsList()
        when {
          accounts.isEmpty() -> "Sin cuentas"
          hideAmounts -> "••••"
          else -> dao.getLiquidBalanceSumCents().formatMxn0()
        }
      } catch (_: Exception) {
        "$0"
      }

      views.setTextViewText(R.id.widget_compact_balance, balanceLabel)
      WidgetPreferences.applySkinContainerAndText(
        views = views,
        skin = skin,
        rootId = R.id.widget_root_container,
        secondaryTextIds = listOf(R.id.widget_compact_title),
        positiveTextIds = listOf(R.id.widget_compact_balance)
      )

      views.setOnClickPendingIntent(
        R.id.widget_compact_open,
        FlujoQuickWidgetProvider.createOpenScreenPendingIntent(appContext, AppScreen.DASHBOARD.route, 201)
      )
      views.setOnClickPendingIntent(
        R.id.btn_compact_expense,
        FlujoQuickWidgetProvider.createQuickMovementPendingIntent(appContext, "EXPENSE", 202)
      )
      return views
    }
  }
}
