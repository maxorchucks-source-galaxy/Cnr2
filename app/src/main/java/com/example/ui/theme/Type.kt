package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

/**
 * Fase 4 (Sección 6.2.1 — V-02): Familia Ubuntu con TTF reales por peso (Light 300, Regular 400,
 * Medium 500, Bold 700). Nota documentada: Google Fonts no publica un peso 800 (ExtraBold) para
 * Ubuntu; por ello `FontWeight.ExtraBold` mapea a `R.font.ubuntu_bold` y se diferencia por escala
 * (`fontSize`) y `letterSpacing`.
 *
 * Fase 4 (Sección 6.2.2 — V-03): Ningún estilo baja de `11.sp`.
 */
val UbuntuFontFamily = FontFamily(
  Font(R.font.ubuntu_light, FontWeight.Light),
  Font(R.font.ubuntu_regular, FontWeight.Normal),
  Font(R.font.ubuntu_medium, FontWeight.Medium),
  Font(R.font.ubuntu_medium, FontWeight.SemiBold),
  Font(R.font.ubuntu_bold, FontWeight.Bold),
  Font(R.font.ubuntu_bold, FontWeight.ExtraBold)
)

val Typography = Typography(
  displayLarge = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.ExtraBold,
    fontSize = 32.sp,
    lineHeight = 38.sp,
    letterSpacing = 0.sp
  ),
  displayMedium = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.ExtraBold,
    fontSize = 28.sp,
    lineHeight = 34.sp,
    letterSpacing = 0.sp
  ),
  displaySmall = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 24.sp,
    lineHeight = 30.sp,
    letterSpacing = 0.sp
  ),
  headlineLarge = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.ExtraBold,
    fontSize = 24.sp,
    lineHeight = 30.sp,
    letterSpacing = 0.2.sp
  ),
  headlineMedium = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.ExtraBold,
    fontSize = 22.sp,
    lineHeight = 28.sp,
    letterSpacing = 0.2.sp
  ),
  headlineSmall = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 20.sp,
    lineHeight = 26.sp,
    letterSpacing = 0.2.sp
  ),
  titleLarge = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 19.sp,
    lineHeight = 25.sp,
    letterSpacing = 0.2.sp
  ),
  titleMedium = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.Bold,
    fontSize = 15.sp,
    lineHeight = 21.sp,
    letterSpacing = 0.25.sp
  ),
  titleSmall = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.SemiBold,
    fontSize = 13.sp,
    lineHeight = 18.sp,
    letterSpacing = 0.25.sp
  ),
  bodyLarge = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 15.sp,
    lineHeight = 22.sp,
    letterSpacing = 0.25.sp
  ),
  bodyMedium = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 13.sp,
    lineHeight = 19.sp,
    letterSpacing = 0.25.sp
  ),
  bodySmall = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.Normal,
    fontSize = 11.sp,
    lineHeight = 16.sp,
    letterSpacing = 0.3.sp
  ),
  labelLarge = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.SemiBold,
    fontSize = 13.sp,
    lineHeight = 18.sp,
    letterSpacing = 0.3.sp
  ),
  labelMedium = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.Medium,
    fontSize = 11.sp,
    lineHeight = 16.sp,
    letterSpacing = 0.35.sp
  ),
  labelSmall = TextStyle(
    fontFamily = UbuntuFontFamily,
    fontWeight = FontWeight.Medium,
    fontSize = 11.sp,
    lineHeight = 15.sp,
    letterSpacing = 0.4.sp
  )
)
