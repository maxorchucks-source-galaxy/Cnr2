package com.example.widget

import android.content.Context
import android.graphics.Color
import android.widget.RemoteViews
import com.example.R

enum class WidgetSkin(
  val key: String,
  val displayName: String,
  val backgroundDrawableRes: Int,
  val cardSurfaceHex: Int,
  val primaryTextHex: Int,
  val secondaryTextHex: Int,
  val positiveTextHex: Int,
  val accentTextHex: Int,
  val chartBarHex: Int,
  val warningHex: Int
) {
  DARK(
    key = "DARK",
    displayName = "Oscuro AMOLED",
    backgroundDrawableRes = R.drawable.widget_bg_dark,
    cardSurfaceHex = Color.parseColor("#1E293B"),
    primaryTextHex = Color.parseColor("#F8FAFC"),   // contrast vs #0F172A > 15:1
    secondaryTextHex = Color.parseColor("#CBD5E1"), // contrast > 10:1
    positiveTextHex = Color.parseColor("#34D399"),  // contrast > 9:1
    accentTextHex = Color.parseColor("#60A5FA"),    // contrast > 6:1
    chartBarHex = Color.parseColor("#38BDF8"),
    warningHex = Color.parseColor("#FBBF24")
  ),
  LIGHT(
    key = "LIGHT",
    displayName = "Claro M3",
    backgroundDrawableRes = R.drawable.widget_bg_light,
    cardSurfaceHex = Color.parseColor("#F1F5F9"),
    primaryTextHex = Color.parseColor("#0F172A"),   // contrast vs #FFFFFF > 17:1
    secondaryTextHex = Color.parseColor("#334155"), // contrast > 9:1
    positiveTextHex = Color.parseColor("#047857"),  // contrast > 5.4:1 (WCAG AA)
    accentTextHex = Color.parseColor("#1D4ED8"),    // contrast > 6.7:1 (WCAG AA)
    chartBarHex = Color.parseColor("#0284C7"),
    warningHex = Color.parseColor("#B45309")
  ),
  ACCENT(
    key = "ACCENT",
    displayName = "Acento Zafiro",
    backgroundDrawableRes = R.drawable.widget_bg_accent,
    cardSurfaceHex = Color.parseColor("#172554"),
    primaryTextHex = Color.parseColor("#FFFFFF"),   // contrast vs #1E3A8A > 10:1
    secondaryTextHex = Color.parseColor("#DBEAFE"), // contrast > 8:1
    positiveTextHex = Color.parseColor("#6EE7B7"),  // contrast > 7:1
    accentTextHex = Color.parseColor("#FDE047"),    // contrast > 8:1
    chartBarHex = Color.parseColor("#93C5FD"),
    warningHex = Color.parseColor("#FDE68A")
  );

  companion object {
    fun fromKey(raw: String?): WidgetSkin {
      return entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: DARK
    }
  }
}

object WidgetPreferences {
  private const val PREFS_NAME = "flujocontrol_native_prefs"
  const val PREF_WIDGET_SKIN = "pref_widget_skin"

  fun getSkin(context: Context): WidgetSkin {
    val raw = try {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(PREF_WIDGET_SKIN, WidgetSkin.DARK.key)
    } catch (_: Throwable) {
      WidgetSkin.DARK.key
    }
    return WidgetSkin.fromKey(raw)
  }

  fun setSkin(context: Context, skin: WidgetSkin) {
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString(PREF_WIDGET_SKIN, skin.key)
      .apply()
  }

  fun applySkinContainerAndText(
    views: RemoteViews,
    skin: WidgetSkin,
    rootId: Int,
    primaryTextIds: List<Int> = emptyList(),
    secondaryTextIds: List<Int> = emptyList(),
    positiveTextIds: List<Int> = emptyList(),
    accentTextIds: List<Int> = emptyList()
  ) {
    views.setInt(rootId, "setBackgroundResource", skin.backgroundDrawableRes)
    primaryTextIds.forEach { views.setTextColor(it, skin.primaryTextHex) }
    secondaryTextIds.forEach { views.setTextColor(it, skin.secondaryTextHex) }
    positiveTextIds.forEach { views.setTextColor(it, skin.positiveTextHex) }
    accentTextIds.forEach { views.setTextColor(it, skin.accentTextHex) }
  }
}
