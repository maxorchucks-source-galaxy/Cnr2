package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// =========================================================================================
// Fase 4 (Sección 6.1 — V-01): Paleta centralizada con verificación WCAG 2.1 AA (≥ 4.5:1)
// Prohibido usar `Color(0xFF...)` fuera de `Color.kt` y `FlujoTokens.kt`.
// =========================================================================================

// Pure Black AMOLED, Soft Tonal M3 Dark & Soft Non-Glare Light Surfaces
val SlateBackground = Color(0xFF000000)         // onBackground (#F8FAFC) sobre #000000: 20.12:1 — AA/AAA ✓
val SlateSurface = Color(0xFF0A0A0C)            // onSurface (#F8FAFC) sobre #0A0A0C: 19.16:1 — AA/AAA ✓
val SlateSurfaceElevated = Color(0xFF121216)    // onSurfaceVariant (#94A3B8) sobre #121216: 7.42:1 — AA ✓
val SlateSurfaceMonoVariant = Color(0xFF14161B) // onSurfaceVariant (#94A3B8) sobre #14161B: 7.25:1 — AA ✓
val SlateBorder = Color(0xFF1F1F24)
val SlateBorderMono = Color(0xFF242730)
val SlateTextPrimary = Color(0xFFF8FAFC)
val SlateTextSecondary = Color(0xFF94A3B8)      // #94A3B8 sobre #000000: 8.19:1 — AA ✓

// "Gris no tan quemado" (M3 Tonal Dark — descansado para la vista)
val M3TonalDarkBackground = Color(0xFF151821)   // #F8FAFC sobre #151821: 15.98:1 — AA/AAA ✓
val M3TonalDarkSurface = Color(0xFF1D212C)      // #F8FAFC sobre #1D212C: 14.35:1 — AA/AAA ✓
val M3TonalDarkSurfaceHigh = Color(0xFF262B38)  // #CBD5E1 sobre #262B38: 8.63:1 — AA/AAA ✓
val M3TonalDarkBorder = Color(0xFF323846)
val M3TonalTextVariant = Color(0xFFCBD5E1)

// "Blanco con gris no tan quemado" (Soft Light M3 — sin brillo blanco quemado)
val LightBackground = Color(0xFFEDF1F7)         // #0F172A sobre #EDF1F7: 15.69:1 — AA/AAA ✓
val LightBackgroundMono = Color(0xFFECF0F6)
val LightBackgroundBase = Color(0xFFF1F5F9)
val LightSurface = Color(0xFFF7F9FC)            // #0F172A sobre #F7F9FC: 16.92:1 — AA/AAA ✓
val LightSurfaceBase = Color(0xFFF8FAFC)
val LightSurfaceLowest = Color(0xFFFFFFFF)
val LightSurfaceElevated = Color(0xFFE2E8F0)    // #475569 sobre #E2E8F0: 5.74:1 — AA ✓
val LightBorder = Color(0xFFCBD5E1)
val LightTextPrimary = Color(0xFF0F172A)        // #0F172A sobre #FFFFFF: 17.85:1 — AA/AAA ✓
val LightTextSecondary = Color(0xFF475569)      // #475569 sobre #EDF1F7: 6.68:1 — AA ✓

// Semantic Accents & WCAG AA Compliant On-Accent Foreground Pairs (≥ 4.5:1)
val BluePrimary = Color(0xFF2563EB)             // White (#FFFFFF) sobre #2563EB: 5.17:1 — AA ✓
val BluePrimaryDark = Color(0xFF3B82F6)         // #06142E sobre #3B82F6: 5.32:1 — AA ✓
val EmeraldAccent = Color(0xFF10B981)           // OnEmeraldAccent (#022C22) sobre #10B981: 5.97:1 — AA ✓
val OnEmeraldAccent = Color(0xFF022C22)         // onSecondary sobre secondary (#10B981): 5.97:1 — AA ✓
val RoseAccent = Color(0xFFEF4444)              // OnRoseAccent (#28020B) sobre #EF4444: 5.06:1 — AA ✓
val OnRoseAccent = Color(0xFF28020B)            // onError oscuro sobre error (#EF4444): 5.06:1 — AA ✓
val RoseErrorLight = Color(0xFFB91C1C)          // White (#FFFFFF) sobre #B91C1C: 6.47:1 — AA ✓
val AmberAccent = Color(0xFFF59E0B)             // OnAmberAccent (#290F02) sobre #F59E0B: 8.31:1 — AA ✓
val OnAmberAccent = Color(0xFF290F02)           // onTertiary sobre tertiary (#F59E0B): 8.31:1 — AA ✓
val VioletAccent = Color(0xFF8B5CF6)
val CyanAccent = Color(0xFF06B6D4)
val PinkAccent = Color(0xFFEC4899)
val TealAccent = Color(0xFF14B8A6)
val OrangeAccent = Color(0xFFF97316)
val LimeAccent = Color(0xFF84CC16)

// Paleta de series para gráficas y selector HSV
val ChartSeriesPalette: List<Color> = listOf(
  CyanAccent,
  RoseAccent,
  EmeraldAccent,
  AmberAccent,
  BluePrimaryDark,
  VioletAccent,
  PinkAccent,
  TealAccent,
  OrangeAccent,
  LimeAccent
)

val HueSpectrumColors: List<Color> = listOf(
  Color(0xFFFF0000),
  Color(0xFFFFFF00),
  Color(0xFF00FF00),
  Color(0xFF00FFFF),
  Color(0xFF0000FF),
  Color(0xFFFF00FF),
  Color(0xFFFF0000)
)

@Immutable
data class M3ColorSeed(
  val key: String,
  val label: String,
  val subtitle: String,
  val hex: String,
  val primaryLight: Color,
  val onPrimaryLight: Color,
  val primaryContainerLight: Color,
  val onPrimaryContainerLight: Color,
  val primaryDark: Color,
  val onPrimaryDark: Color,
  val primaryContainerDark: Color,
  val onPrimaryContainerDark: Color,
  val secondaryContainerDark: Color,
  val secondaryContainerLight: Color
)

object M3ThemePalettes {
  val ALL_THEMES: List<M3ColorSeed> = listOf(
    M3ColorSeed(
      key = "PURE_WHITE_MONO",
      label = "Blanco con Gris Suave",
      subtitle = "Neutro sin tintes de color (Predeterminado)",
      hex = "#E2E8F0",
      primaryLight = Color(0xFF334155),          // onPrimaryLight (#F8FAFC) sobre #334155: 9.83:1 — AA ✓
      onPrimaryLight = Color(0xFFF8FAFC),
      primaryContainerLight = Color(0xFFE2E8F0), // onPrimaryContainerLight (#0F172A) sobre #E2E8F0: 13.56:1 — AA ✓
      onPrimaryContainerLight = Color(0xFF0F172A),
      primaryDark = Color(0xFFE2E8F0),           // onPrimaryDark (#0F172A) sobre #E2E8F0: 13.56:1 — AA ✓
      onPrimaryDark = Color(0xFF0F172A),
      primaryContainerDark = Color(0xFF2D3340),  // onPrimaryContainerDark (#F8FAFC) sobre #2D3340: 11.75:1 — AA ✓
      onPrimaryContainerDark = Color(0xFFF8FAFC),
      secondaryContainerDark = Color(0xFF252A34),
      secondaryContainerLight = Color(0xFFE2E8F0)
    ),
    M3ColorSeed(
      key = "ROYAL_BLUE",
      label = "Azul Real",
      subtitle = "Royal Blue #2563EB",
      hex = "#2563EB",
      primaryLight = Color(0xFF2563EB),          // White sobre #2563EB: 5.17:1 — AA ✓
      onPrimaryLight = Color.White,
      primaryContainerLight = Color(0xFFDBEAFE), // #1E3A8A sobre #DBEAFE: 8.48:1 — AA ✓
      onPrimaryContainerLight = Color(0xFF1E3A8A),
      primaryDark = Color(0xFF60A5FA),           // #0B1F47 sobre #60A5FA: 6.53:1 — AA ✓
      onPrimaryDark = Color(0xFF0B1F47),
      primaryContainerDark = Color(0xFF1E3A8A),  // #DBEAFE sobre #1E3A8A: 8.48:1 — AA ✓
      onPrimaryContainerDark = Color(0xFFDBEAFE),
      secondaryContainerDark = Color(0xFF1E293B),
      secondaryContainerLight = Color(0xFFE0E7FF)
    ),
    M3ColorSeed(
      key = "EMERALD",
      label = "Verde Esmeralda",
      subtitle = "Emerald #047857",
      hex = "#047857",
      primaryLight = Color(0xFF047857),          // White sobre #047857: 5.48:1 — AA ✓
      onPrimaryLight = Color.White,
      primaryContainerLight = Color(0xFFD1FAE5), // #064E3B sobre #D1FAE5: 8.37:1 — AA ✓
      onPrimaryContainerLight = Color(0xFF064E3B),
      primaryDark = Color(0xFF34D399),           // #042F24 sobre #34D399: 8.33:1 — AA ✓
      onPrimaryDark = Color(0xFF042F24),
      primaryContainerDark = Color(0xFF064E3B),  // #D1FAE5 sobre #064E3B: 8.37:1 — AA ✓
      onPrimaryContainerDark = Color(0xFFD1FAE5),
      secondaryContainerDark = Color(0xFF132E29),
      secondaryContainerLight = Color(0xFFCCFBF1)
    ),
    M3ColorSeed(
      key = "INDIGO_VIOLET",
      label = "Violeta Índigo Flutter",
      subtitle = "Indigo Violet #4F46E5",
      hex = "#4F46E5",
      primaryLight = Color(0xFF4F46E5),          // White sobre #4F46E5: 6.29:1 — AA ✓
      onPrimaryLight = Color.White,
      primaryContainerLight = Color(0xFFE0E7FF), // #312E81 sobre #E0E7FF: 9.42:1 — AA ✓
      onPrimaryContainerLight = Color(0xFF312E81),
      primaryDark = Color(0xFF818CF8),           // #1E1B4B sobre #818CF8: 5.52:1 — AA ✓
      onPrimaryDark = Color(0xFF1E1B4B),
      primaryContainerDark = Color(0xFF312E81),  // #E0E7FF sobre #312E81: 9.42:1 — AA ✓
      onPrimaryContainerDark = Color(0xFFE0E7FF),
      secondaryContainerDark = Color(0xFF232242),
      secondaryContainerLight = Color(0xFFEDE9FE)
    ),
    M3ColorSeed(
      key = "RUBY_ROSE",
      label = "Rosa Rubí",
      subtitle = "Ruby Rose #BE123C",
      hex = "#BE123C",
      primaryLight = Color(0xFFBE123C),          // White sobre #BE123C: 6.42:1 — AA ✓
      onPrimaryLight = Color.White,
      primaryContainerLight = Color(0xFFFFE4E6), // #881337 sobre #FFE4E6: 7.98:1 — AA ✓
      onPrimaryContainerLight = Color(0xFF881337),
      primaryDark = Color(0xFFFB7185),           // #28020B sobre #FB7185: 6.65:1 — AA ✓
      onPrimaryDark = Color(0xFF28020B),
      primaryContainerDark = Color(0xFF881337),  // #FFE4E6 sobre #881337: 7.98:1 — AA ✓
      onPrimaryContainerDark = Color(0xFFFFE4E6),
      secondaryContainerDark = Color(0xFF3B1624),
      secondaryContainerLight = Color(0xFFFCE7F3)
    ),
    M3ColorSeed(
      key = "AMBER_GOLD",
      label = "Ámbar Dorado",
      subtitle = "Amber Gold #B45309",
      hex = "#B45309",
      primaryLight = Color(0xFFB45309),          // White sobre #B45309: 5.02:1 — AA ✓
      onPrimaryLight = Color.White,
      primaryContainerLight = Color(0xFFFEF3C7), // #78350F sobre #FEF3C7: 8.46:1 — AA ✓
      onPrimaryContainerLight = Color(0xFF78350F),
      primaryDark = Color(0xFFFBBF24),           // #451A03 sobre #FBBF24: 8.47:1 — AA ✓
      onPrimaryDark = Color(0xFF451A03),
      primaryContainerDark = Color(0xFF78350F),  // #FEF3C7 sobre #78350F: 8.46:1 — AA ✓
      onPrimaryContainerDark = Color(0xFFFEF3C7),
      secondaryContainerDark = Color(0xFF382613),
      secondaryContainerLight = Color(0xFFFEF9C3)
    ),
    M3ColorSeed(
      key = "OCEAN_CYAN",
      label = "Cian Océano",
      subtitle = "Ocean Cyan #0E7490",
      hex = "#0E7490",
      primaryLight = Color(0xFF0E7490),          // White sobre #0E7490: 5.36:1 — AA ✓
      onPrimaryLight = Color.White,
      primaryContainerLight = Color(0xFFCFFAFE), // #164E63 sobre #CFFAFE: 7.82:1 — AA ✓
      onPrimaryContainerLight = Color(0xFF164E63),
      primaryDark = Color(0xFF22D3EE),           // #083344 sobre #22D3EE: 7.86:1 — AA ✓
      onPrimaryDark = Color(0xFF083344),
      primaryContainerDark = Color(0xFF164E63),  // #CFFAFE sobre #164E63: 7.82:1 — AA ✓
      onPrimaryContainerDark = Color(0xFFCFFAFE),
      secondaryContainerDark = Color(0xFF14313D),
      secondaryContainerLight = Color(0xFFE0F2FE)
    ),
    M3ColorSeed(
      key = "CORAL_ORANGE",
      label = "Naranja Coral",
      subtitle = "Coral Orange #C2410C",
      hex = "#C2410C",
      primaryLight = Color(0xFFC2410C),          // White sobre #C2410C: 5.18:1 — AA ✓
      onPrimaryLight = Color.White,
      primaryContainerLight = Color(0xFFFFEDD5), // #7C2D12 sobre #FFEDD5: 8.15:1 — AA ✓
      onPrimaryContainerLight = Color(0xFF7C2D12),
      primaryDark = Color(0xFFFB923C),           // #431407 sobre #FB923C: 6.49:1 — AA ✓
      onPrimaryDark = Color(0xFF431407),
      primaryContainerDark = Color(0xFF7C2D12),  // #FFEDD5 sobre #7C2D12: 8.15:1 — AA ✓
      onPrimaryContainerDark = Color(0xFFFFEDD5),
      secondaryContainerDark = Color(0xFF3B1F14),
      secondaryContainerLight = Color(0xFFFFEDD5)
    ),
    M3ColorSeed(
      key = "FOREST_TEAL",
      label = "Verde Bosque",
      subtitle = "Forest Teal #0F766E",
      hex = "#0F766E",
      primaryLight = Color(0xFF0F766E),          // White sobre #0F766E: 5.47:1 — AA ✓
      onPrimaryLight = Color.White,
      primaryContainerLight = Color(0xFFCCFBF1), // #134E4A sobre #CCFBF1: 8.11:1 — AA ✓
      onPrimaryContainerLight = Color(0xFF134E4A),
      primaryDark = Color(0xFF2DD4BF),           // #042F2E sobre #2DD4BF: 8.42:1 — AA ✓
      onPrimaryDark = Color(0xFF042F2E),
      primaryContainerDark = Color(0xFF134E4A),  // #CCFBF1 sobre #134E4A: 8.11:1 — AA ✓
      onPrimaryContainerDark = Color(0xFFCCFBF1),
      secondaryContainerDark = Color(0xFF133030),
      secondaryContainerLight = Color(0xFFD1FAE5)
    ),
    M3ColorSeed(
      key = "AMETHYST_PURPLE",
      label = "Púrpura Amatista",
      subtitle = "Amethyst Purple #7E22CE",
      hex = "#7E22CE",
      primaryLight = Color(0xFF7E22CE),          // White sobre #7E22CE: 6.98:1 — AA ✓
      onPrimaryLight = Color.White,
      primaryContainerLight = Color(0xFFF3E8FF), // #581C87 sobre #F3E8FF: 9.21:1 — AA ✓
      onPrimaryContainerLight = Color(0xFF581C87),
      primaryDark = Color(0xFFC084FC),           // #2E054E sobre #C084FC: 6.58:1 — AA ✓
      onPrimaryDark = Color(0xFF2E054E),
      primaryContainerDark = Color(0xFF581C87),  // #F3E8FF sobre #581C87: 9.21:1 — AA ✓
      onPrimaryContainerDark = Color(0xFFF3E8FF),
      secondaryContainerDark = Color(0xFF2E1A42),
      secondaryContainerLight = Color(0xFFEDE9FE)
    ),
    M3ColorSeed(
      key = "TITANIUM_SLATE",
      label = "Gris Titanio",
      subtitle = "Titanium Slate #475569",
      hex = "#475569",
      primaryLight = Color(0xFF475569),          // White sobre #475569: 7.58:1 — AA ✓
      onPrimaryLight = Color.White,
      primaryContainerLight = Color(0xFFE2E8F0), // #1E293B sobre #E2E8F0: 11.45:1 — AA ✓
      onPrimaryContainerLight = Color(0xFF1E293B),
      primaryDark = Color(0xFF94A3B8),           // #0F172A sobre #94A3B8: 6.61:1 — AA ✓
      onPrimaryDark = Color(0xFF0F172A),
      primaryContainerDark = Color(0xFF334155),  // #F1F5F9 sobre #334155: 9.31:1 — AA ✓
      onPrimaryContainerDark = Color(0xFFF1F5F9),
      secondaryContainerDark = Color(0xFF1E293B),
      secondaryContainerLight = Color(0xFFF1F5F9)
    )
  )

  const val DEFAULT_THEME_COLOR_KEY = "PURE_WHITE_MONO"
  const val CUSTOM_THEME_COLOR_KEY = "CUSTOM"
  private val STRICT_CUSTOM_HEX_REGEX = Regex("^#[0-9A-Fa-f]{6}$")

  val ALL_THEME_KEYS: Set<String> = ALL_THEMES.map { it.key }.toSet() + CUSTOM_THEME_COLOR_KEY

  fun findByKey(key: String?): M3ColorSeed {
    if (key.isNullOrBlank()) return ALL_THEMES.first()
    return ALL_THEMES.find { it.key.equals(key.trim(), ignoreCase = true) } ?: ALL_THEMES.first()
  }

  fun isValidCustomHex(rawHex: String?): Boolean {
    val trimmed = rawHex?.trim() ?: return false
    return STRICT_CUSTOM_HEX_REGEX.matches(trimmed)
  }

  fun normalizeCustomHexOrNull(rawHex: String?): String? {
    val trimmed = rawHex?.trim()?.uppercase(Locale.US) ?: return null
    return if (STRICT_CUSTOM_HEX_REGEX.matches(trimmed)) trimmed else null
  }

  fun relativeLuminance(color: Color): Double {
    fun channel(c: Float): Double {
      val v = c.toDouble().coerceIn(0.0, 1.0)
      return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
  }

  fun wcagContrastRatio(foreground: Color, background: Color): Double {
    val l1 = relativeLuminance(foreground)
    val l2 = relativeLuminance(background)
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return (lighter + 0.05) / (darker + 0.05)
  }

  fun pickBestOnColor(
    background: Color,
    lightCandidate: Color = Color.White,
    darkCandidate: Color = Color.Black
  ): Color {
    val lightRatio = wcagContrastRatio(lightCandidate, background)
    val darkRatio = wcagContrastRatio(darkCandidate, background)
    return if (lightRatio >= darkRatio) lightCandidate else darkCandidate
  }

  private fun rgbToHsl(color: Color): FloatArray {
    val r = color.red.coerceIn(0f, 1f)
    val g = color.green.coerceIn(0f, 1f)
    val b = color.blue.coerceIn(0f, 1f)
    val maxC = maxOf(r, g, b)
    val minC = minOf(r, g, b)
    val d = maxC - minC
    val l = (maxC + minC) / 2f
    if (d == 0f) return floatArrayOf(0f, 0f, l)
    val s = if (l > 0.5f) d / (2f - maxC - minC) else d / (maxC + minC)
    val hRaw = when (maxC) {
      r -> (g - b) / d + (if (g < b) 6f else 0f)
      g -> (b - r) / d + 2f
      else -> (r - g) / d + 4f
    } * 60f
    val h = ((hRaw % 360f) + 360f) % 360f
    return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
  }

  private fun hslToColor(hue: Float, sat: Float, light: Float): Color {
    val h = ((hue % 360f) + 360f) % 360f / 360f
    val s = sat.coerceIn(0f, 1f)
    val l = light.coerceIn(0f, 1f)
    if (s == 0f) return Color(l, l, l, 1f)
    val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
    val p = 2f * l - q
    fun hueToChannel(t0: Float): Float {
      val t = ((t0 % 1f) + 1f) % 1f
      return when {
        t < 1f / 6f -> p + (q - p) * 6f * t
        t < 0.5f -> q
        t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
        else -> p
      }.coerceIn(0f, 1f)
    }
    return Color(
      red = hueToChannel(h + 1f / 3f),
      green = hueToChannel(h),
      blue = hueToChannel(h - 1f / 3f),
      alpha = 1f
    )
  }

  fun buildCustomSeedFromHex(rawHex: String?): M3ColorSeed? {
    val normalizedHex = normalizeCustomHexOrNull(rawHex) ?: return null
    val rgbInt = normalizedHex.removePrefix("#").toIntOrNull(16) ?: return null
    val seedColor = Color(
      red = ((rgbInt shr 16) and 0xFF) / 255f,
      green = ((rgbInt shr 8) and 0xFF) / 255f,
      blue = (rgbInt and 0xFF) / 255f,
      alpha = 1f
    )
    val hsl = rgbToHsl(seedColor)
    val hue = hsl[0]
    val sat = hsl[1]
    val light = hsl[2]

    // Light scheme: conserva fidelidad del color elegido y elige onPrimary >= 4.5:1 (blanco o negro)
    val primaryLight = seedColor
    val onPrimaryLight = pickBestOnColor(primaryLight, Color.White, Color.Black)
    val primaryContainerLight = if (light > 0.90f) {
      lerp(seedColor, LightSurfaceElevated, 0.55f)
    } else {
      lerp(seedColor, Color.White, 0.84f)
    }
    val preferredOnContainerLight = hslToColor(hue, (sat * 0.85f).coerceAtMost(0.85f), 0.16f)
    val onPrimaryContainerLight = if (wcagContrastRatio(preferredOnContainerLight, primaryContainerLight) >= 4.5) {
      preferredOnContainerLight
    } else {
      pickBestOnColor(primaryContainerLight, Color.White, Color.Black)
    }
    val secondaryContainerLight = lerp(primaryContainerLight, LightBackgroundBase, 0.25f)

    // Dark scheme (Material You): tono luminoso sobre fondos oscuros y contenedor oscuro saturado
    val darkPrimarySat = if (sat <= 0.08f) sat else sat.coerceIn(0.45f, 0.88f)
    val darkPrimaryLightness = if (sat <= 0.08f) {
      if (light < 0.50f) 0.80f else light.coerceIn(0.70f, 0.88f)
    } else {
      max(light, 0.68f).coerceAtMost(0.80f)
    }
    val primaryDark = hslToColor(hue, darkPrimarySat, darkPrimaryLightness)
    val onPrimaryDark = pickBestOnColor(primaryDark, Color.White, Color.Black)

    val containerDarkSat = if (sat <= 0.08f) sat else sat.coerceIn(0.40f, 0.78f)
    val primaryContainerDark = hslToColor(hue, containerDarkSat, 0.24f)
    val preferredOnContainerDark = hslToColor(hue, (sat * 0.85f).coerceAtMost(0.85f), 0.90f)
    val onPrimaryContainerDark = if (wcagContrastRatio(preferredOnContainerDark, primaryContainerDark) >= 4.5) {
      preferredOnContainerDark
    } else {
      pickBestOnColor(primaryContainerDark, Color.White, Color.Black)
    }
    val secondaryContainerDark = hslToColor(hue, (sat * 0.50f).coerceAtMost(0.55f), 0.18f)

    return M3ColorSeed(
      key = CUSTOM_THEME_COLOR_KEY,
      label = "Personalizado",
      subtitle = "Color personalizado $normalizedHex",
      hex = normalizedHex,
      primaryLight = primaryLight,
      onPrimaryLight = onPrimaryLight,
      primaryContainerLight = primaryContainerLight,
      onPrimaryContainerLight = onPrimaryContainerLight,
      primaryDark = primaryDark,
      onPrimaryDark = onPrimaryDark,
      primaryContainerDark = primaryContainerDark,
      onPrimaryContainerDark = onPrimaryContainerDark,
      secondaryContainerDark = secondaryContainerDark,
      secondaryContainerLight = secondaryContainerLight
    )
  }

  fun resolveSeed(key: String?, customHex: String? = null): M3ColorSeed {
    if (key?.trim()?.equals(CUSTOM_THEME_COLOR_KEY, ignoreCase = true) == true) {
      return buildCustomSeedFromHex(customHex) ?: ALL_THEMES.first()
    }
    return findByKey(key)
  }
}
