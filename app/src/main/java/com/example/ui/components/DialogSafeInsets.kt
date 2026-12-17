package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Insets reales de sistema (barra de navegación, barra de estado, cutout y teclado IME)
 * medidos en la ventana principal de MainActivity (o simulados en pruebas de UI) para
 * garantizar que los diálogos a pantalla completa jamás queden debajo de la barra de
 * navegación en Android 15/16 ni en capas OEM donde `Dialog` reporta insets en 0.
 */
val LocalDialogSafeSystemInsets = compositionLocalOf<PaddingValues> { PaddingValues(0.dp) }

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findHostActivity()
  else -> null
}

private fun extractSafeCompatInsets(insets: WindowInsetsCompat?): Insets {
  if (insets == null) return Insets.NONE
  return insets.getInsets(
    WindowInsetsCompat.Type.systemBars() or
      WindowInsetsCompat.Type.displayCutout() or
      WindowInsetsCompat.Type.ime()
  )
}

/**
 * Calcula los insets seguros efectivos para un diálogo con `decorFitsSystemWindows = false`
 * y `MATCH_PARENT`, tomando el máximo sin duplicación entre:
 * 1. `WindowInsets.safeDrawing` dentro del propio diálogo,
 * 2. `ViewCompat.getRootWindowInsets` de la vista del diálogo y de la Activity anfitriona,
 * 3. `LocalDialogSafeSystemInsets` provisto desde `MainActivity` (o inyectado en tests).
 */
@Composable
fun rememberDialogSafePadding(): PaddingValues {
  val dialogComposeInsets = WindowInsets.safeDrawing.asPaddingValues()
  val providedInsets = LocalDialogSafeSystemInsets.current
  val layoutDirection = LocalLayoutDirection.current
  val density = LocalDensity.current
  val dialogView = LocalView.current
  val context = LocalContext.current
  val hostActivity = remember(context) { context.findHostActivity() }

  var nativeViewInsets by remember { mutableStateOf(Insets.NONE) }

  DisposableEffect(dialogView, hostActivity) {
    fun refreshNativeInsets() {
      val dlg = extractSafeCompatInsets(runCatching { ViewCompat.getRootWindowInsets(dialogView) }.getOrNull())
      val actDecor = hostActivity?.window?.decorView
      val act = extractSafeCompatInsets(actDecor?.let { runCatching { ViewCompat.getRootWindowInsets(it) }.getOrNull() })
      nativeViewInsets = Insets.of(
        maxOf(dlg.left, act.left),
        maxOf(dlg.top, act.top),
        maxOf(dlg.right, act.right),
        maxOf(dlg.bottom, act.bottom)
      )
    }

    refreshNativeInsets()
    val layoutListener = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
      refreshNativeInsets()
    }
    dialogView.addOnLayoutChangeListener(layoutListener)
    onDispose {
      dialogView.removeOnLayoutChangeListener(layoutListener)
    }
  }

  val nativeLeftDp: Dp
  val nativeTopDp: Dp
  val nativeRightDp: Dp
  val nativeBottomDp: Dp
  with(density) {
    nativeLeftDp = nativeViewInsets.left.toDp()
    nativeTopDp = nativeViewInsets.top.toDp()
    nativeRightDp = nativeViewInsets.right.toDp()
    nativeBottomDp = nativeViewInsets.bottom.toDp()
  }

  val nativeStartDp = if (layoutDirection == LayoutDirection.Ltr) nativeLeftDp else nativeRightDp
  val nativeEndDp = if (layoutDirection == LayoutDirection.Ltr) nativeRightDp else nativeLeftDp

  val start = maxOf(
    dialogComposeInsets.calculateStartPadding(layoutDirection),
    providedInsets.calculateStartPadding(layoutDirection),
    nativeStartDp
  )
  val top = maxOf(
    dialogComposeInsets.calculateTopPadding(),
    providedInsets.calculateTopPadding(),
    nativeTopDp
  )
  val end = maxOf(
    dialogComposeInsets.calculateEndPadding(layoutDirection),
    providedInsets.calculateEndPadding(layoutDirection),
    nativeEndDp
  )
  val bottom = maxOf(
    dialogComposeInsets.calculateBottomPadding(),
    providedInsets.calculateBottomPadding(),
    nativeBottomDp
  )

  return PaddingValues(start = start, top = top, end = end, bottom = bottom)
}
