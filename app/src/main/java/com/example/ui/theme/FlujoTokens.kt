package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Fase 4 (Sección 6.1.2): Archivo único de tokens de diseño `FlujoTokens.kt`
 * (colores semánticos, radios, espaciados, elevaciones y tamaños mínimos táctiles/tipográficos).
 * Prohibido usar `Color(0xFF...)` fuera de `Color.kt` y `FlujoTokens.kt`.
 */
object FlujoTokens {
  // Espaciados base Material 3 (rejilla de 4/8 dp)
  val SpaceXxs: Dp = 4.dp
  val SpaceXs: Dp = 8.dp
  val SpaceSm: Dp = 12.dp
  val SpaceMd: Dp = 16.dp
  val SpaceLg: Dp = 20.dp
  val SpaceXl: Dp = 24.dp

  // Radios de esquina
  val RadiusXs: Dp = 8.dp
  val RadiusSm: Dp = 12.dp
  val RadiusMd: Dp = 18.dp
  val RadiusLg: Dp = 24.dp
  val RadiusXl: Dp = 28.dp

  // Elevaciones
  val ElevationNone: Dp = 0.dp
  val ElevationCard: Dp = 2.dp
  val ElevationModal: Dp = 6.dp

  // Objetivo táctil mínimo Material 3 (Sección 6.2.2)
  val MinTouchTarget: Dp = 48.dp

  // Tamaños tipográficos mínimos (Sección 6.2.2)
  val MinSecondaryFontSize: TextUnit = 11.sp
  val MinDataFontSize: TextUnit = 12.sp
  val MinMoneyFontSize: TextUnit = 14.sp

  // Tokens semánticos reutilizables
  val PositiveColor: Color = EmeraldAccent
  val OnPositiveColor: Color = OnEmeraldAccent
  val WarningColor: Color = AmberAccent
  val OnWarningColor: Color = OnAmberAccent
  val NegativeColor: Color = RoseAccent
  val OnNegativeColor: Color = OnRoseAccent
  val InfoColor: Color = BluePrimaryDark
}
