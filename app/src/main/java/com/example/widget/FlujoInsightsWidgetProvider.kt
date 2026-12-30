package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.NotificationActionReceiver
import com.example.R
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AppLogger
import com.example.domain.AppScreen
import com.example.domain.ExchangeRateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Widget Gráficos, Calendario y Divisas (4×2):
 * - Gráfica de gastos de los últimos 7 días (Bitmap Canvas, respeta `hideAmountsOnHome`) -> abre `CHARTS`
 * - Mini calendario del mes actual con cortes y vencimientos marcados -> abre `CALENDAR`
 * - Divisas USD / EUR / JPY / HK$ en MXN + botón manual "Actualizar" -> abre `CURRENCY_HISTORY`
 */
class FlujoInsightsWidgetProvider : AppWidgetProvider() {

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
        AppLogger.w("InsightsWidget", "Error al actualizar widget de gráficos/divisas", e)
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
      val views = RemoteViews(appContext.packageName, R.layout.flujo_insights_widget)
      val hideAmounts = WidgetPreferences.shouldMaskWidgetAmounts(appContext)
      val resolvedTheme = WidgetPreferences.resolveTheme(appContext, skinOverride = skin)

      val (accounts, movements, obligations) = try {
        val dao = FlujoControlDatabase.getDatabase(appContext).dao()
        Triple(
          dao.getAllAccountsList(),
          dao.getAllMovementsList(),
          dao.getAllObligationsList()
        )
      } catch (_: Exception) {
        Triple(emptyList(), emptyList(), emptyList())
      }

      val chartBmp = WidgetChartBitmapRenderer.renderRecentExpenseBarsBitmap(
        movements = movements,
        skin = resolvedTheme.skin,
        daysCount = 7,
        accounts = accounts,
        hideAmounts = hideAmounts,
        theme = resolvedTheme
      )
      val calendarBmp = WidgetChartBitmapRenderer.renderMiniCalendarBitmap(
        accounts = accounts,
        obligations = obligations,
        skin = resolvedTheme.skin,
        theme = resolvedTheme
      )

      views.setImageViewBitmap(R.id.widget_insights_chart_img, chartBmp)
      views.setImageViewBitmap(R.id.widget_insights_calendar_img, calendarBmp)

      val rates = ExchangeRateRepository.readCachedRates(appContext)
      val ratesTitle = String.format(
        Locale.US,
        "USD $%.2f • EUR $%.2f • JPY $%.3f • HK\$ $%.2f",
        rates.usdToMxn,
        rates.eurToMxn,
        rates.jpyToMxn,
        rates.hkdToMxn
      )
      views.setTextViewText(R.id.widget_insights_rates_title, ratesTitle)
      views.setTextViewText(R.id.widget_insights_rates_updated, rates.label)

      WidgetPreferences.applySkinContainerAndText(
        views = views,
        skin = resolvedTheme.skin,
        rootId = R.id.widget_root_container,
        primaryTextIds = listOf(R.id.widget_insights_rates_title),
        secondaryTextIds = listOf(R.id.widget_insights_rates_updated),
        resolvedTheme = resolvedTheme,
        bgImageId = R.id.widget_bg_image,
        buttonConfigs = listOf(
          WidgetButtonStyleTarget(
            containerId = R.id.btn_widget_refresh_rates,
            bgImageId = R.id.btn_widget_refresh_rates_bg,
            labelId = R.id.btn_widget_refresh_rates_label,
            presetDrawableRes = R.drawable.widget_btn_transfer
          )
        ),
        bgWidthPx = 640,
        bgHeightPx = 300
      )

      views.setOnClickPendingIntent(
        R.id.widget_insights_chart_img,
        FlujoQuickWidgetProvider.createOpenScreenPendingIntent(appContext, AppScreen.CHARTS.route, 401)
      )
      views.setOnClickPendingIntent(
        R.id.widget_insights_calendar_img,
        FlujoQuickWidgetProvider.createOpenScreenPendingIntent(appContext, AppScreen.CALENDAR.route, 402)
      )
      views.setOnClickPendingIntent(
        R.id.widget_insights_currency_area,
        FlujoQuickWidgetProvider.createOpenScreenPendingIntent(appContext, AppScreen.CURRENCY_HISTORY.route, 403)
      )

      val refreshRatesIntent = Intent(appContext, NotificationActionReceiver::class.java).apply {
        action = NotificationActionReceiver.ACTION_REFRESH_CURRENCY_WIDGET
      }
      val refreshRatesPi = PendingIntent.getBroadcast(
        appContext,
        404,
        refreshRatesIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
      )
      views.setOnClickPendingIntent(R.id.btn_widget_refresh_rates, refreshRatesPi)

      return views
    }
  }
}
