package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.example.R
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AppLogger
import com.example.domain.AppScreen
import com.example.domain.HomePrivacyAndSummaryFormatter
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
      val hideAmounts = WidgetPreferences.shouldMaskWidgetAmounts(appContext)
      val resolvedTheme = WidgetPreferences.resolveTheme(appContext, skinOverride = skin)

      var isNegative = false
      val balanceLabel = try {
        val dao = FlujoControlDatabase.getDatabase(appContext).dao()
        val accounts = dao.getAllAccountsList()
        when {
          accounts.isEmpty() -> "Sin cuentas"
          hideAmounts -> HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT
          else -> {
            val liquidCents = dao.getLiquidBalanceSumCents()
            isNegative = liquidCents < 0L
            liquidCents.formatMxn0()
          }
        }
      } catch (_: Exception) {
        if (hideAmounts) HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT else "$0"
      }

      views.setTextViewText(R.id.widget_compact_balance, balanceLabel)
      WidgetPreferences.applySkinContainerAndText(
        views = views,
        skin = resolvedTheme.skin,
        rootId = R.id.widget_root_container,
        secondaryTextIds = listOf(R.id.widget_compact_title),
        positiveTextIds = if (isNegative && !hideAmounts) emptyList() else listOf(R.id.widget_compact_balance),
        negativeTextIds = if (isNegative && !hideAmounts) listOf(R.id.widget_compact_balance) else emptyList(),
        resolvedTheme = resolvedTheme,
        bgImageId = R.id.widget_bg_image,
        buttonConfigs = listOf(
          WidgetButtonStyleTarget(
            containerId = R.id.btn_compact_expense,
            bgImageId = R.id.btn_compact_expense_bg,
            labelId = R.id.btn_compact_expense_label,
            presetDrawableRes = R.drawable.widget_btn_expense
          )
        ),
        bgWidthPx = 420,
        bgHeightPx = 160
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
