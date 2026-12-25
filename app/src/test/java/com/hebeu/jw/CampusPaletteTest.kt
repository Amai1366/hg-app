// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.hebeu.jw.ui.kit.isDark
import com.hebeu.jw.ui.theme.campusColors
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The softer campus palette must not trade away reading or control contrast. */
class CampusPaletteTest {
    @Test
    fun lightTextRemainsLegibleOnAllCampusSurfaces() {
        val light = lightColorScheme().campusColors()
        assertFalse(light.isDark)
        assertPaletteContrast(light)
    }

    @Test
    fun darkTextRemainsLegibleOnAllCampusSurfaces() {
        val dark = darkColorScheme().campusColors()
        assertTrue(dark.isDark)
        assertPaletteContrast(dark)
    }

    private fun assertPaletteContrast(cs: ColorScheme) {
        val surfaces = listOf(
            cs.background, cs.surface, cs.surfaceVariant, cs.surfaceContainerLowest,
            cs.surfaceContainerLow, cs.surfaceContainer, cs.surfaceContainerHigh,
            cs.surfaceContainerHighest, cs.surfaceBright, cs.surfaceDim,
        )
        for (surface in surfaces) {
            assertContrast(cs.onSurface, surface, 4.5)
            assertContrast(cs.onSurfaceVariant, surface, 4.5)
            // Text actions, links and selected labels use the accent directly.
            assertContrast(cs.primary, surface, 4.5)
            // Text field boundaries and other meaningful non-text controls.
            assertContrast(cs.outline, surface, 3.0)
        }
        assertContrast(cs.onBackground, cs.background, 4.5)
        assertContrast(cs.onPrimary, cs.primary, 4.5)
        assertContrast(cs.onPrimaryContainer, cs.primaryContainer, 4.5)
        assertContrast(cs.onSecondary, cs.secondary, 4.5)
        assertContrast(cs.onSecondaryContainer, cs.secondaryContainer, 4.5)
        assertContrast(cs.onTertiary, cs.tertiary, 4.5)
        assertContrast(cs.onTertiaryContainer, cs.tertiaryContainer, 4.5)
        assertContrast(cs.inverseOnSurface, cs.inverseSurface, 4.5)
        assertContrast(cs.inversePrimary, cs.inverseSurface, 4.5)
    }

    private fun assertContrast(foreground: Color, background: Color, minimum: Double) {
        val first = foreground.luminance().toDouble()
        val second = background.luminance().toDouble()
        val contrast = (maxOf(first, second) + .05) / (minOf(first, second) + .05)
        assertTrue(
            "$foreground on $background should be at least $minimum:1, was $contrast:1",
            contrast >= minimum,
        )
    }
}
