package com.example

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.IconMapper
import com.example.ui.theme.*
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.*
import org.junit.Test

class Phase4AccessibilityAndVisualTest {

    private fun srgbChannelToLinear(c: Float): Double {
        val v = c.toDouble().coerceIn(0.0, 1.0)
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun relativeLuminance(color: Color): Double {
        val r = srgbChannelToLinear(color.red)
        val g = srgbChannelToLinear(color.green)
        val b = srgbChannelToLinear(color.blue)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun wcagContrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    @Test
    fun section6_1_allPalettesAndModes_passWcagAaNormalTextContrast() {
        val modes = listOf("light", "dark", "m3dark")
        for (seed in M3ThemePalettes.ALL_THEMES) {
            for (mode in modes) {
                val scheme = buildFlujoM3ColorScheme(themeColorKey = seed.key, themeMode = mode)
                val pairs = listOf(
                    "onPrimary/primary" to (scheme.onPrimary to scheme.primary),
                    "onPrimaryContainer/primaryContainer" to (scheme.onPrimaryContainer to scheme.primaryContainer),
                    "onSecondary/secondary" to (scheme.onSecondary to scheme.secondary),
                    "onTertiary/tertiary" to (scheme.onTertiary to scheme.tertiary),
                    "onError/error" to (scheme.onError to scheme.error),
                    "onBackground/background" to (scheme.onBackground to scheme.background),
                    "onSurface/surface" to (scheme.onSurface to scheme.surface),
                    "onSurfaceVariant/surfaceVariant" to (scheme.onSurfaceVariant to scheme.surfaceVariant)
                )

                for ((pairName, colors) in pairs) {
                    val ratio = wcagContrastRatio(colors.first, colors.second)
                    assertTrue(
                        "WCAG AA failed for palette=${seed.key}, mode=$mode, pair=$pairName: ratio=${"%.2f".format(ratio)} < 4.5",
                        ratio >= 4.5
                    )
                }
            }
        }
    }

    @Test
    fun section6_2_typographyAndTokens_respectMinimumSizes() {
        assertTrue(Typography.labelSmall.fontSize >= 11.sp)
        assertTrue(Typography.labelMedium.fontSize >= 11.sp)
        assertTrue(Typography.bodySmall.fontSize >= 11.sp)
        assertEquals(48.dp, FlujoTokens.MinTouchTarget)
        assertEquals(11.sp, FlujoTokens.MinSecondaryFontSize)
        assertEquals(12.sp, FlujoTokens.MinDataFontSize)
        assertEquals(14.sp, FlujoTokens.MinMoneyFontSize)
    }

    @Test
    fun section6_3_iconMapper_providesSemanticContentDescriptions() {
        assertEquals("Ingreso", IconMapper.movementTypeContentDescription("INCOME"))
        assertEquals("Gasto", IconMapper.movementTypeContentDescription("EXPENSE"))
        assertEquals("Transferencia", IconMapper.movementTypeContentDescription("TRANSFER"))
        assertEquals("Abono a deuda o tarjeta", IconMapper.movementTypeContentDescription("CREDIT_PAYMENT"))
        assertEquals("Categoría Alimentación", IconMapper.categoryContentDescription("Alimentación"))
    }
}
