package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp

val FlujoM3Shapes = Shapes(
  extraSmall = RoundedCornerShape(FlujoTokens.RadiusXs),
  small = RoundedCornerShape(FlujoTokens.RadiusSm),
  medium = RoundedCornerShape(FlujoTokens.RadiusMd),
  large = RoundedCornerShape(FlujoTokens.RadiusLg),
  extraLarge = RoundedCornerShape(FlujoTokens.RadiusXl)
)

fun buildFlujoM3ColorScheme(
  themeColorKey: String,
  themeMode: String,
  systemInDarkTheme: Boolean = true,
  customThemeColorHex: String? = null
): ColorScheme {
  val seed = M3ThemePalettes.resolveSeed(themeColorKey, customThemeColorHex)
  val isMono = seed.key == M3ThemePalettes.DEFAULT_THEME_COLOR_KEY
  val resolvedMode = when (themeMode.lowercase()) {
    "system" -> if (systemInDarkTheme) "m3dark" else "light"
    else -> themeMode.lowercase()
  }

  return when (resolvedMode) {
    "light" -> {
      // Soft non-glare Light M3 ("Blanco con gris no tan quemado")
      val bg = if (isMono) LightBackgroundMono else lerp(LightBackgroundBase, seed.primaryContainerLight, 0.14f)
      val surf = if (isMono) LightSurface else lerp(LightSurfaceBase, seed.primaryContainerLight, 0.08f)
      val surfVar = if (isMono) LightSurfaceElevated else lerp(LightSurfaceElevated, seed.primaryContainerLight, 0.22f)
      val border = if (isMono) LightBorder else lerp(LightBorder, seed.primaryLight, 0.18f)

      lightColorScheme(
        primary = seed.primaryLight,
        onPrimary = seed.onPrimaryLight,
        primaryContainer = seed.primaryContainerLight,
        onPrimaryContainer = seed.onPrimaryContainerLight,
        secondary = EmeraldAccent,
        onSecondary = OnEmeraldAccent,
        secondaryContainer = seed.secondaryContainerLight,
        onSecondaryContainer = seed.onPrimaryContainerLight,
        tertiary = AmberAccent,
        onTertiary = OnAmberAccent,
        error = RoseErrorLight,
        onError = Color.White,
        background = bg,
        onBackground = LightTextPrimary,
        surface = surf,
        onSurface = LightTextPrimary,
        surfaceVariant = surfVar,
        onSurfaceVariant = LightTextSecondary,
        surfaceContainerLowest = LightSurfaceLowest,
        surfaceContainerLow = surf,
        surfaceContainer = surf,
        surfaceContainerHigh = surfVar,
        surfaceContainerHighest = surfVar,
        outline = border,
        outlineVariant = border.copy(alpha = 0.65f)
      )
    }

    "dark" -> {
      // Pure Black AMOLED (#000000) with cards #0A0A0C and subtle M3 border tint
      val surf = SlateSurface
      val surfVar = if (isMono) SlateSurfaceMonoVariant else lerp(SlateSurfaceElevated, seed.primaryContainerDark, 0.16f)
      val border = if (isMono) SlateBorderMono else lerp(SlateBorder, seed.primaryDark, 0.22f)

      darkColorScheme(
        primary = seed.primaryDark,
        onPrimary = seed.onPrimaryDark,
        primaryContainer = seed.primaryContainerDark,
        onPrimaryContainer = seed.onPrimaryContainerDark,
        secondary = EmeraldAccent,
        onSecondary = OnEmeraldAccent,
        secondaryContainer = seed.secondaryContainerDark,
        onSecondaryContainer = seed.onPrimaryContainerDark,
        tertiary = AmberAccent,
        onTertiary = OnAmberAccent,
        error = RoseAccent,
        onError = OnRoseAccent,
        background = SlateBackground,
        onBackground = SlateTextPrimary,
        surface = surf,
        onSurface = SlateTextPrimary,
        surfaceVariant = surfVar,
        onSurfaceVariant = SlateTextSecondary,
        surfaceContainerLowest = SlateBackground,
        surfaceContainerLow = surf,
        surfaceContainer = surf,
        surfaceContainerHigh = surfVar,
        surfaceContainerHighest = surfVar,
        outline = border,
        outlineVariant = border.copy(alpha = 0.7f)
      )
    }

    else -> {
      // Default "m3dark": Soft Tonal Slate-Gray ("Gris no tan quemado")
      val bg = if (isMono) M3TonalDarkBackground else lerp(M3TonalDarkBackground, seed.primaryContainerDark, 0.10f)
      val surf = if (isMono) M3TonalDarkSurface else lerp(M3TonalDarkSurface, seed.primaryContainerDark, 0.14f)
      val surfHigh = if (isMono) M3TonalDarkSurfaceHigh else lerp(M3TonalDarkSurfaceHigh, seed.primaryContainerDark, 0.22f)
      val border = if (isMono) M3TonalDarkBorder else lerp(M3TonalDarkBorder, seed.primaryDark, 0.24f)

      darkColorScheme(
        primary = seed.primaryDark,
        onPrimary = seed.onPrimaryDark,
        primaryContainer = seed.primaryContainerDark,
        onPrimaryContainer = seed.onPrimaryContainerDark,
        secondary = EmeraldAccent,
        onSecondary = OnEmeraldAccent,
        secondaryContainer = seed.secondaryContainerDark,
        onSecondaryContainer = seed.onPrimaryContainerDark,
        tertiary = AmberAccent,
        onTertiary = OnAmberAccent,
        error = RoseAccent,
        onError = OnRoseAccent,
        background = bg,
        onBackground = SlateTextPrimary,
        surface = surf,
        onSurface = SlateTextPrimary,
        surfaceVariant = surfHigh,
        onSurfaceVariant = M3TonalTextVariant,
        surfaceContainerLowest = bg,
        surfaceContainerLow = surf,
        surfaceContainer = surf,
        surfaceContainerHigh = surfHigh,
        surfaceContainerHighest = surfHigh,
        outline = border,
        outlineVariant = border.copy(alpha = 0.75f)
      )
    }
  }
}

@Composable
fun MyApplicationTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  themeColor: String = "PURE_WHITE_MONO",
  themeMode: String = "system",
  customThemeColorHex: String? = null,
  content: @Composable () -> Unit,
) {
  val sysDark = isSystemInDarkTheme()
  val colorScheme = remember(themeColor, themeMode, customThemeColorHex, darkTheme, sysDark) {
    buildFlujoM3ColorScheme(
      themeColorKey = themeColor,
      themeMode = themeMode,
      systemInDarkTheme = sysDark,
      customThemeColorHex = customThemeColorHex
    )
  }

  MaterialTheme(
    colorScheme = colorScheme,
    typography = Typography,
    shapes = FlujoM3Shapes,
    content = content
  )
}
