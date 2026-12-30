package com.example.widget

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import androidx.compose.runtime.Immutable
import com.example.R
import com.example.ReminderNotificationWorker
import com.example.domain.HomePrivacyAndSummaryFormatter
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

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
  ),
  CUSTOM(
    key = "CUSTOM",
    displayName = "Personalizado",
    backgroundDrawableRes = R.drawable.widget_bg_dark,
    cardSurfaceHex = Color.parseColor("#1E293B"),
    primaryTextHex = Color.parseColor("#F8FAFC"),
    secondaryTextHex = Color.parseColor("#CBD5E1"),
    positiveTextHex = Color.parseColor("#34D399"),
    accentTextHex = Color.parseColor("#60A5FA"),
    chartBarHex = Color.parseColor("#38BDF8"),
    warningHex = Color.parseColor("#FBBF24")
  );

  companion object {
    fun fromKey(raw: String?): WidgetSkin {
      return entries.firstOrNull { it.key.equals(raw?.trim(), ignoreCase = true) } ?: DARK
    }
  }
}

enum class WidgetThemePart(
  val key: String,
  val displayName: String,
  val description: String
) {
  BACKGROUND("background", "Fondo principal", "Fondo base del widget"),
  CARD_SURFACE("card_surface", "Superficie / tarjetas internas", "Tarjetas interiores, gráfica y calendario"),
  PRIMARY_TEXT("primary_text", "Texto principal", "Valores y textos principales"),
  SECONDARY_TEXT("secondary_text", "Texto secundario", "Subtítulos, etiquetas y fechas"),
  POSITIVE_TEXT("positive_text", "Monto positivo (ingreso)", "Disponible, ingresos y metas"),
  NEGATIVE_TEXT("negative_text", "Monto negativo (gasto / deuda)", "Gastos, deudas y alertas"),
  ACCENT_TEXT("accent_text", "Acento / títulos", "Encabezados destacados y accesos"),
  BUTTON_BACKGROUND("button_background", "Fondo de botones", "Botones rápidos y Actualizar"),
  BUTTON_CONTENT("button_content", "Texto e ícono de botones", "Etiquetas sobre los botones"),
  BORDER("border", "Borde", "Contorno redondeado del widget"),
  CHART_BAR("chart_bar", "Barras de la gráfica", "Barras de gastos recientes")
}

@Immutable
data class WidgetCustomThemeColors(
  val backgroundHex: String = "#0F172A",
  val cardSurfaceHex: String = "#1E293B",
  val primaryTextHex: String = "#F8FAFC",
  val secondaryTextHex: String = "#CBD5E1",
  val positiveTextHex: String = "#34D399",
  val negativeTextHex: String = "#F87171",
  val accentTextHex: String = "#60A5FA",
  val buttonBackgroundHex: String = "#2563EB",
  val buttonContentHex: String = "#FFFFFF",
  val borderHex: String = "#334155",
  val chartBarHex: String = "#38BDF8"
) {
  fun hexFor(part: WidgetThemePart): String = when (part) {
    WidgetThemePart.BACKGROUND -> backgroundHex
    WidgetThemePart.CARD_SURFACE -> cardSurfaceHex
    WidgetThemePart.PRIMARY_TEXT -> primaryTextHex
    WidgetThemePart.SECONDARY_TEXT -> secondaryTextHex
    WidgetThemePart.POSITIVE_TEXT -> positiveTextHex
    WidgetThemePart.NEGATIVE_TEXT -> negativeTextHex
    WidgetThemePart.ACCENT_TEXT -> accentTextHex
    WidgetThemePart.BUTTON_BACKGROUND -> buttonBackgroundHex
    WidgetThemePart.BUTTON_CONTENT -> buttonContentHex
    WidgetThemePart.BORDER -> borderHex
    WidgetThemePart.CHART_BAR -> chartBarHex
  }

  fun withPart(part: WidgetThemePart, hex: String): WidgetCustomThemeColors = when (part) {
    WidgetThemePart.BACKGROUND -> copy(backgroundHex = hex)
    WidgetThemePart.CARD_SURFACE -> copy(cardSurfaceHex = hex)
    WidgetThemePart.PRIMARY_TEXT -> copy(primaryTextHex = hex)
    WidgetThemePart.SECONDARY_TEXT -> copy(secondaryTextHex = hex)
    WidgetThemePart.POSITIVE_TEXT -> copy(positiveTextHex = hex)
    WidgetThemePart.NEGATIVE_TEXT -> copy(negativeTextHex = hex)
    WidgetThemePart.ACCENT_TEXT -> copy(accentTextHex = hex)
    WidgetThemePart.BUTTON_BACKGROUND -> copy(buttonBackgroundHex = hex)
    WidgetThemePart.BUTTON_CONTENT -> copy(buttonContentHex = hex)
    WidgetThemePart.BORDER -> copy(borderHex = hex)
    WidgetThemePart.CHART_BAR -> copy(chartBarHex = hex)
  }

  fun toHexMap(): Map<WidgetThemePart, String> = WidgetThemePart.entries.associateWith { hexFor(it) }
}

data class WidgetResolvedTheme(
  val skin: WidgetSkin,
  val isCustom: Boolean,
  val backgroundColor: Int,
  val cardSurfaceColor: Int,
  val primaryTextColor: Int,
  val secondaryTextColor: Int,
  val positiveTextColor: Int,
  val negativeTextColor: Int,
  val accentTextColor: Int,
  val buttonBackgroundColor: Int,
  val buttonContentColor: Int,
  val borderColor: Int,
  val chartBarColor: Int,
  val warningColor: Int
)

data class WidgetContrastWarning(
  val pairLabel: String,
  val ratio: Double
)

data class WidgetButtonStyleTarget(
  val containerId: Int,
  val bgImageId: Int,
  val labelId: Int,
  val presetDrawableRes: Int
)

object WidgetPreferences {
  private const val PREFS_NAME = "flujocontrol_native_prefs"
  const val PREF_WIDGET_SKIN = "pref_widget_skin"
  const val PREF_HIDE_AMOUNTS_ON_HOME = "hideAmountsOnHome"
  private const val PREF_CUSTOM_PREFIX = "pref_widget_custom_"
  private const val PREF_CUSTOM_THEME_INITIALIZED = "pref_widget_custom_initialized"

  private val HEX_6_REGEX = Regex("^#[0-9A-F]{6}$")
  private val FREE_TEXT_MONEY_REGEX = Regex("""-?(?:HK\$|US\$|MX\$|\$)\s?\d[\d,]*(?:\.\d{1,2})?""")

  fun customPartPrefKey(part: WidgetThemePart): String = "$PREF_CUSTOM_PREFIX${part.key}"

  fun hasCustomThemeSaved(context: Context): Boolean {
    val prefs = try {
      context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    } catch (_: Throwable) {
      return false
    }
    return hasCustomThemeSaved(prefs)
  }

  private fun hasCustomThemeSaved(prefs: android.content.SharedPreferences): Boolean {
    return prefs.getBoolean(PREF_CUSTOM_THEME_INITIALIZED, false) ||
      WidgetThemePart.entries.any { prefs.contains(customPartPrefKey(it)) }
  }

  fun sanitizeHexOrNull(raw: String?): String? {
    val clean = raw?.trim()?.uppercase()?.removePrefix("#") ?: return null
    val normalized = "#$clean"
    return if (HEX_6_REGEX.matches(normalized)) normalized else null
  }

  fun parseHexIntOrNull(raw: String?): Int? {
    val clean = sanitizeHexOrNull(raw) ?: return null
    return try {
      Color.parseColor(clean)
    } catch (_: IllegalArgumentException) {
      null
    }
  }

  fun isHideAmountsOnHomeEnabled(context: Context): Boolean {
    return try {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(PREF_HIDE_AMOUNTS_ON_HOME, false)
    } catch (_: Throwable) {
      false
    }
  }

  /**
   * Misma preferencia `hideAmountsOnHome` que el ojo en Inicio y el switch en Ajustes,
   * respetando también el ocultamiento de importes en notificaciones si está activo.
   */
  fun shouldMaskWidgetAmounts(context: Context): Boolean {
    val appContext = context.applicationContext
    return isHideAmountsOnHomeEnabled(appContext) ||
      ReminderNotificationWorker.isHideNotificationAmountsEnabled(appContext)
  }

  fun maskAmountsInFreeText(text: String): String {
    if (text.isBlank()) return text
    return FREE_TEXT_MONEY_REGEX.replace(text) { HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT }
  }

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

  /**
   * Cambia la skin activa sin borrar jamás los colores personalizados guardados.
   */
  fun setSkin(context: Context, skin: WidgetSkin) {
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString(PREF_WIDGET_SKIN, skin.key)
      .apply()
  }

  fun getCustomThemeColors(context: Context): WidgetCustomThemeColors {
    val defaults = WidgetCustomThemeColors()
    val prefs = try {
      context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    } catch (_: Throwable) {
      return defaults
    }
    var result = defaults
    for (part in WidgetThemePart.entries) {
      val key = customPartPrefKey(part)
      if (prefs.contains(key)) {
        val raw = prefs.getString(key, null)
        val valid = sanitizeHexOrNull(raw) ?: return defaults
        result = result.withPart(part, valid)
      }
    }
    return result
  }

  fun setCustomPartColor(context: Context, part: WidgetThemePart, rawHex: String): Boolean {
    val clean = sanitizeHexOrNull(rawHex) ?: return false
    val appContext = context.applicationContext
    val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val currentSkin = getSkin(appContext)
    val editor = prefs.edit()
    if (!hasCustomThemeSaved(prefs) && currentSkin != WidgetSkin.CUSTOM) {
      val seeded = presetToCustomColors(currentSkin)
      WidgetThemePart.entries.forEach { entry ->
        editor.putString(customPartPrefKey(entry), seeded.hexFor(entry))
      }
    }
    editor
      .putString(customPartPrefKey(part), clean)
      .putBoolean(PREF_CUSTOM_THEME_INITIALIZED, true)
      .putString(PREF_WIDGET_SKIN, WidgetSkin.CUSTOM.key)
      .apply()
    return true
  }

  fun saveCustomThemeColors(
    context: Context,
    colors: WidgetCustomThemeColors,
    activateCustom: Boolean = true
  ): Boolean {
    val sanitized = WidgetThemePart.entries.associateWith { part ->
      sanitizeHexOrNull(colors.hexFor(part)) ?: return false
    }
    val editor = context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
    sanitized.forEach { (part, hex) ->
      editor.putString(customPartPrefKey(part), hex)
    }
    editor.putBoolean(PREF_CUSTOM_THEME_INITIALIZED, true)
    if (activateCustom) {
      editor.putString(PREF_WIDGET_SKIN, WidgetSkin.CUSTOM.key)
    }
    editor.apply()
    return true
  }

  fun resetCustomThemeColors(context: Context): WidgetCustomThemeColors {
    val defaults = WidgetCustomThemeColors()
    val editor = context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
    WidgetThemePart.entries.forEach { part ->
      editor.putString(customPartPrefKey(part), defaults.hexFor(part))
    }
    editor.putBoolean(PREF_CUSTOM_THEME_INITIALIZED, true)
    editor.apply()
    return defaults
  }

  fun resolvePresetTheme(skin: WidgetSkin): WidgetResolvedTheme = when (skin) {
    WidgetSkin.LIGHT -> WidgetResolvedTheme(
      skin = WidgetSkin.LIGHT,
      isCustom = false,
      backgroundColor = Color.parseColor("#FFFFFF"),
      cardSurfaceColor = WidgetSkin.LIGHT.cardSurfaceHex,
      primaryTextColor = WidgetSkin.LIGHT.primaryTextHex,
      secondaryTextColor = WidgetSkin.LIGHT.secondaryTextHex,
      positiveTextColor = WidgetSkin.LIGHT.positiveTextHex,
      negativeTextColor = Color.parseColor("#B91C1C"),
      accentTextColor = WidgetSkin.LIGHT.accentTextHex,
      buttonBackgroundColor = Color.parseColor("#1D4ED8"),
      buttonContentColor = Color.parseColor("#FFFFFF"),
      borderColor = Color.parseColor("#CBD5E1"),
      chartBarColor = WidgetSkin.LIGHT.chartBarHex,
      warningColor = WidgetSkin.LIGHT.warningHex
    )
    WidgetSkin.ACCENT -> WidgetResolvedTheme(
      skin = WidgetSkin.ACCENT,
      isCustom = false,
      backgroundColor = Color.parseColor("#1E3A8A"),
      cardSurfaceColor = WidgetSkin.ACCENT.cardSurfaceHex,
      primaryTextColor = WidgetSkin.ACCENT.primaryTextHex,
      secondaryTextColor = WidgetSkin.ACCENT.secondaryTextHex,
      positiveTextColor = WidgetSkin.ACCENT.positiveTextHex,
      negativeTextColor = Color.parseColor("#FCA5A5"),
      accentTextColor = WidgetSkin.ACCENT.accentTextHex,
      buttonBackgroundColor = Color.parseColor("#2563EB"),
      buttonContentColor = Color.parseColor("#FFFFFF"),
      borderColor = Color.parseColor("#60A5FA"),
      chartBarColor = WidgetSkin.ACCENT.chartBarHex,
      warningColor = WidgetSkin.ACCENT.warningHex
    )
    WidgetSkin.DARK, WidgetSkin.CUSTOM -> WidgetResolvedTheme(
      skin = WidgetSkin.DARK,
      isCustom = false,
      backgroundColor = Color.parseColor("#0F172A"),
      cardSurfaceColor = WidgetSkin.DARK.cardSurfaceHex,
      primaryTextColor = WidgetSkin.DARK.primaryTextHex,
      secondaryTextColor = WidgetSkin.DARK.secondaryTextHex,
      positiveTextColor = WidgetSkin.DARK.positiveTextHex,
      negativeTextColor = Color.parseColor("#F87171"),
      accentTextColor = WidgetSkin.DARK.accentTextHex,
      buttonBackgroundColor = Color.parseColor("#2563EB"),
      buttonContentColor = Color.parseColor("#FFFFFF"),
      borderColor = Color.parseColor("#334155"),
      chartBarColor = WidgetSkin.DARK.chartBarHex,
      warningColor = WidgetSkin.DARK.warningHex
    )
  }

  /**
   * Resuelve el tema efectivo desde un mapa de hex crudos; si `skin == CUSTOM` y alguna entrada
   * presente tiene un hex inválido, cae de forma segura a la skin por defecto (`DARK`).
   */
  fun resolveThemeFromRaw(
    skin: WidgetSkin,
    rawPartHexes: Map<WidgetThemePart, String?>
  ): WidgetResolvedTheme {
    if (skin != WidgetSkin.CUSTOM) return resolvePresetTheme(skin)
    val defaults = WidgetCustomThemeColors()
    val resolvedInts = mutableMapOf<WidgetThemePart, Int>()
    for (part in WidgetThemePart.entries) {
      val hasKey = rawPartHexes.containsKey(part)
      val hexToParse = if (hasKey) rawPartHexes[part] else defaults.hexFor(part)
      val parsed = parseHexIntOrNull(hexToParse) ?: return resolvePresetTheme(WidgetSkin.DARK)
      resolvedInts[part] = parsed
    }
    return WidgetResolvedTheme(
      skin = WidgetSkin.CUSTOM,
      isCustom = true,
      backgroundColor = resolvedInts[WidgetThemePart.BACKGROUND]!!,
      cardSurfaceColor = resolvedInts[WidgetThemePart.CARD_SURFACE]!!,
      primaryTextColor = resolvedInts[WidgetThemePart.PRIMARY_TEXT]!!,
      secondaryTextColor = resolvedInts[WidgetThemePart.SECONDARY_TEXT]!!,
      positiveTextColor = resolvedInts[WidgetThemePart.POSITIVE_TEXT]!!,
      negativeTextColor = resolvedInts[WidgetThemePart.NEGATIVE_TEXT]!!,
      accentTextColor = resolvedInts[WidgetThemePart.ACCENT_TEXT]!!,
      buttonBackgroundColor = resolvedInts[WidgetThemePart.BUTTON_BACKGROUND]!!,
      buttonContentColor = resolvedInts[WidgetThemePart.BUTTON_CONTENT]!!,
      borderColor = resolvedInts[WidgetThemePart.BORDER]!!,
      chartBarColor = resolvedInts[WidgetThemePart.CHART_BAR]!!,
      warningColor = resolvedInts[WidgetThemePart.NEGATIVE_TEXT]!!
    )
  }

  fun resolveTheme(context: Context, skinOverride: WidgetSkin? = null): WidgetResolvedTheme {
    val skin = skinOverride ?: getSkin(context)
    if (skin != WidgetSkin.CUSTOM) return resolvePresetTheme(skin)
    val prefs = try {
      context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    } catch (_: Throwable) {
      return resolvePresetTheme(WidgetSkin.DARK)
    }
    val rawMap = mutableMapOf<WidgetThemePart, String?>()
    for (part in WidgetThemePart.entries) {
      val key = customPartPrefKey(part)
      if (prefs.contains(key)) {
        rawMap[part] = prefs.getString(key, null)
      }
    }
    return resolveThemeFromRaw(WidgetSkin.CUSTOM, rawMap)
  }

  fun presetToCustomColors(skin: WidgetSkin): WidgetCustomThemeColors = when (skin) {
    WidgetSkin.LIGHT -> WidgetCustomThemeColors(
      backgroundHex = "#FFFFFF",
      cardSurfaceHex = "#F1F5F9",
      primaryTextHex = "#0F172A",
      secondaryTextHex = "#334155",
      positiveTextHex = "#047857",
      negativeTextHex = "#B91C1C",
      accentTextHex = "#1D4ED8",
      buttonBackgroundHex = "#1D4ED8",
      buttonContentHex = "#FFFFFF",
      borderHex = "#CBD5E1",
      chartBarHex = "#0284C7"
    )
    WidgetSkin.ACCENT -> WidgetCustomThemeColors(
      backgroundHex = "#1E3A8A",
      cardSurfaceHex = "#172554",
      primaryTextHex = "#FFFFFF",
      secondaryTextHex = "#DBEAFE",
      positiveTextHex = "#6EE7B7",
      negativeTextHex = "#FCA5A5",
      accentTextHex = "#FDE047",
      buttonBackgroundHex = "#2563EB",
      buttonContentHex = "#FFFFFF",
      borderHex = "#60A5FA",
      chartBarHex = "#93C5FD"
    )
    WidgetSkin.DARK, WidgetSkin.CUSTOM -> WidgetCustomThemeColors()
  }

  fun evaluateLowContrastWarnings(
    colors: WidgetCustomThemeColors,
    minRatio: Double = 3.0
  ): List<WidgetContrastWarning> {
    val pairs = listOf(
      "Texto principal / Fondo" to (colors.primaryTextHex to colors.backgroundHex),
      "Texto secundario / Fondo" to (colors.secondaryTextHex to colors.backgroundHex),
      "Texto principal / Superficie" to (colors.primaryTextHex to colors.cardSurfaceHex),
      "Monto positivo / Fondo" to (colors.positiveTextHex to colors.backgroundHex),
      "Monto negativo / Fondo" to (colors.negativeTextHex to colors.backgroundHex),
      "Acento / Fondo" to (colors.accentTextHex to colors.backgroundHex),
      "Texto botón / Fondo botón" to (colors.buttonContentHex to colors.buttonBackgroundHex)
    )
    return pairs.mapNotNull { (label, pair) ->
      val ratio = contrastRatioHex(pair.first, pair.second) ?: return@mapNotNull null
      if (ratio < minRatio) WidgetContrastWarning(label, ratio) else null
    }
  }

  fun contrastRatioHex(fgHex: String, bgHex: String): Double? {
    val fg = sanitizeHexOrNull(fgHex) ?: return null
    val bg = sanitizeHexOrNull(bgHex) ?: return null
    val l1 = relativeLuminanceHex(fg)
    val l2 = relativeLuminanceHex(bg)
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return (lighter + 0.05) / (darker + 0.05)
  }

  private fun relativeLuminanceHex(hex6: String): Double {
    val r = srgbToLinear(hex6.substring(1, 3).toInt(16) / 255.0)
    val g = srgbToLinear(hex6.substring(3, 5).toInt(16) / 255.0)
    val b = srgbToLinear(hex6.substring(5, 7).toInt(16) / 255.0)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
  }

  private fun srgbToLinear(channel: Double): Double {
    val v = channel.coerceIn(0.0, 1.0)
    return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
  }

  fun applySkinContainerAndText(
    views: RemoteViews,
    skin: WidgetSkin,
    rootId: Int,
    primaryTextIds: List<Int> = emptyList(),
    secondaryTextIds: List<Int> = emptyList(),
    positiveTextIds: List<Int> = emptyList(),
    accentTextIds: List<Int> = emptyList(),
    negativeTextIds: List<Int> = emptyList(),
    resolvedTheme: WidgetResolvedTheme? = null,
    bgImageId: Int? = null,
    surfaceBgImageIds: List<Int> = emptyList(),
    buttonConfigs: List<WidgetButtonStyleTarget> = emptyList(),
    bgWidthPx: Int = 640,
    bgHeightPx: Int = 260
  ) {
    val theme = resolvedTheme ?: resolvePresetTheme(skin)

    if (theme.isCustom && bgImageId != null) {
      views.setInt(rootId, "setBackgroundResource", 0)
      views.setViewVisibility(bgImageId, View.VISIBLE)
      views.setImageViewBitmap(
        bgImageId,
        WidgetChartBitmapRenderer.renderRoundedPanelBitmap(
          fillColor = theme.backgroundColor,
          borderColor = theme.borderColor,
          widthPx = bgWidthPx,
          heightPx = bgHeightPx,
          cornerRadiusPx = 36f,
          strokeWidthPx = 3f
        )
      )
      surfaceBgImageIds.forEach { surfaceId ->
        views.setViewVisibility(surfaceId, View.VISIBLE)
        views.setImageViewBitmap(
          surfaceId,
          WidgetChartBitmapRenderer.renderRoundedPanelBitmap(
            fillColor = theme.cardSurfaceColor,
            borderColor = theme.borderColor,
            widthPx = 320,
            heightPx = 120,
            cornerRadiusPx = 22f,
            strokeWidthPx = 2f
          )
        )
      }
      buttonConfigs.forEach { btn ->
        views.setInt(btn.containerId, "setBackgroundResource", 0)
        views.setViewVisibility(btn.bgImageId, View.VISIBLE)
        views.setImageViewBitmap(
          btn.bgImageId,
          WidgetChartBitmapRenderer.renderRoundedPanelBitmap(
            fillColor = theme.buttonBackgroundColor,
            borderColor = theme.borderColor,
            widthPx = 220,
            heightPx = 96,
            cornerRadiusPx = 24f,
            strokeWidthPx = 2f
          )
        )
        views.setTextColor(btn.labelId, theme.buttonContentColor)
      }
    } else {
      bgImageId?.let { views.setViewVisibility(it, View.GONE) }
      views.setInt(rootId, "setBackgroundResource", theme.skin.backgroundDrawableRes)
      surfaceBgImageIds.forEach { surfaceId ->
        views.setViewVisibility(surfaceId, View.GONE)
      }
      buttonConfigs.forEach { btn ->
        views.setViewVisibility(btn.bgImageId, View.GONE)
        views.setInt(btn.containerId, "setBackgroundResource", btn.presetDrawableRes)
        views.setTextColor(btn.labelId, Color.WHITE)
      }
    }

    primaryTextIds.forEach { views.setTextColor(it, theme.primaryTextColor) }
    secondaryTextIds.forEach { views.setTextColor(it, theme.secondaryTextColor) }
    positiveTextIds.forEach { views.setTextColor(it, theme.positiveTextColor) }
    negativeTextIds.forEach { views.setTextColor(it, theme.negativeTextColor) }
    accentTextIds.forEach { views.setTextColor(it, theme.accentTextColor) }
  }
}
