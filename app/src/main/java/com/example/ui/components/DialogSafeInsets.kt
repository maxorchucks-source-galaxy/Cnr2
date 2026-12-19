package com.example.ui.components

import android.content.Context
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

const val MIN_FOOTER_EXTRA_PADDING_DP = 12
const val DEFAULT_FALLBACK_NAV_BAR_HEIGHT_DP = 48

@Immutable
data class ImporterSafeInsets(
  val start: Dp,
  val top: Dp,
  val end: Dp,
  val measuredBottom: Dp,
  val fallbackBottom: Dp,
  val effectiveSystemBottom: Dp,
  val footerBottomPadding: Dp,
  val source: String
)

/**
 * Lee la altura real de la barra de navegación desde el recurso del sistema Android
 * (`navigation_bar_height`) como respaldo cuando el teléfono reporta inset inferior = 0 dp.
 * Garantiza un valor estrictamente positivo (> 0 dp) incluso si el recurso no está definido.
 */
fun readSystemNavigationBarHeightFallbackDp(context: Context): Dp {
  val density = context.resources.displayMetrics.density.takeIf { it > 0f } ?: 1f
  val resId = context.resources.getIdentifier("navigation_bar_height", "dimen", "android")
  if (resId > 0) {
    val px = runCatching { context.resources.getDimensionPixelSize(resId) }.getOrDefault(0)
    if (px > 0) {
      return (px / density).dp
    }
  }
  return DEFAULT_FALLBACK_NAV_BAR_HEIGHT_DP.dp
}

/**
 * Resuelve los insets efectivos para el overlay de importación en la composición de la Activity
 * (Vía A — sin ventana `Dialog`), garantizando siempre:
 * - Si `measuredBottomDp > 0.dp`: `measuredBottomDp + 12.dp`
 * - Si `measuredBottomDp <= 0.dp`: `fallbackNavBarHeightDp + 12.dp` (nunca cero)
 */
fun resolveImporterSafeInsets(
  measuredBottomDp: Dp,
  fallbackNavBarHeightDp: Dp,
  topDp: Dp = 0.dp,
  startDp: Dp = 0.dp,
  endDp: Dp = 0.dp,
  isImeVisible: Boolean = false,
  viaLabel: String = "A_ACTIVITY_OVERLAY"
): ImporterSafeInsets {
  val safeFallback = if (fallbackNavBarHeightDp > 0.dp) {
    fallbackNavBarHeightDp
  } else {
    DEFAULT_FALLBACK_NAV_BAR_HEIGHT_DP.dp
  }
  val safeMeasured = if (measuredBottomDp > 0.dp) measuredBottomDp else 0.dp
  val (effectiveBottom, source) = if (safeMeasured > 0.dp) {
    val kind = if (isImeVisible) "ime" else "insets"
    safeMeasured to "${viaLabel}_${kind}"
  } else {
    safeFallback to "${viaLabel}_res_fallback"
  }
  return ImporterSafeInsets(
    start = if (startDp > 0.dp) startDp else 0.dp,
    top = if (topDp > 0.dp) topDp else 0.dp,
    end = if (endDp > 0.dp) endDp else 0.dp,
    measuredBottom = safeMeasured,
    fallbackBottom = safeFallback,
    effectiveSystemBottom = effectiveBottom,
    footerBottomPadding = effectiveBottom + MIN_FOOTER_EXTRA_PADDING_DP.dp,
    source = source
  )
}

/**
 * Obtiene los insets reales directamente de la composición de la Activity (sin `Dialog` ni
 * `CompositionLocal` cruzando ventanas). Si el llamador pasa `explicitBottomSystemInset`
 * (ej. desde `MainActivity` o desde una prueba de bounds), se respeta ese valor y si llega en 0 dp
 * se activa automáticamente el respaldo `navigation_bar_height + 12 dp`.
 */
@Composable
fun rememberActivityImporterSafeInsets(
  explicitBottomSystemInset: Dp? = null,
  explicitTopSystemInset: Dp? = null,
  explicitStartSystemInset: Dp? = null,
  explicitEndSystemInset: Dp? = null,
  viaLabel: String = "A_ACTIVITY_OVERLAY"
): ImporterSafeInsets {
  val context = LocalContext.current
  val layoutDirection = LocalLayoutDirection.current
  val fallbackBottom = remember(context) { readSystemNavigationBarHeightFallbackDp(context) }

  val safeDrawing = WindowInsets.safeDrawing.asPaddingValues()
  val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
  val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()

  val measuredBottom = explicitBottomSystemInset ?: maxOf(navBarsBottom, imeBottom)
  val top = explicitTopSystemInset ?: safeDrawing.calculateTopPadding()
  val start = explicitStartSystemInset ?: safeDrawing.calculateStartPadding(layoutDirection)
  val end = explicitEndSystemInset ?: safeDrawing.calculateEndPadding(layoutDirection)
  val isImeVisible = explicitBottomSystemInset == null && imeBottom > navBarsBottom && imeBottom > 0.dp

  return remember(measuredBottom, fallbackBottom, top, start, end, isImeVisible, viaLabel) {
    resolveImporterSafeInsets(
      measuredBottomDp = measuredBottom,
      fallbackNavBarHeightDp = fallbackBottom,
      topDp = top,
      startDp = start,
      endDp = end,
      isImeVisible = isImeVisible,
      viaLabel = viaLabel
    )
  }
}
