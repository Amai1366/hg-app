// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw

import com.hebeu.jw.ui.components.glassLightFraction
import com.hebeu.jw.ui.components.glassParallaxShiftDp
import com.hebeu.jw.ui.components.glassTabShiftPx
import org.junit.Assert.assertEquals
import org.junit.Test

class CampusGlassMotionTest {
    @Test
    fun scrollMovesTheLensWithinFiniteBoundsAndHonorsReducedMotion() {
        assertEquals(-16.8f, glassParallaxShiftDp(-6f, false), .001f)
        assertEquals(-67.2f, glassParallaxShiftDp(-500f, false), .001f)
        assertEquals(0f, glassParallaxShiftDp(-6f, true), 0f)
        assertEquals(0f, glassParallaxShiftDp(Float.NaN, false), 0f)
    }

    @Test
    fun floatingHighlightClampsAndUsesStaticFallback() {
        assertEquals(.7f, glassLightFraction(.7f, false), 0f)
        assertEquals(1f, glassLightFraction(9f, false), 0f)
        assertEquals(.5f, glassLightFraction(.2f, true), 0f)
        assertEquals(.5f, glassLightFraction(Float.POSITIVE_INFINITY, false), 0f)
    }

    @Test
    fun navigationCapsuleTracksFractionalPositionsAndRtl() {
        assertEquals(90f, glassTabShiftPx(1.5f, 5, 60f, false), 0f)
        assertEquals(-90f, glassTabShiftPx(1.5f, 5, 60f, true), 0f)
        assertEquals(240f, glassTabShiftPx(7f, 5, 60f, false), 0f)
        assertEquals(0f, glassTabShiftPx(1f, 0, 60f, false), 0f)
        assertEquals(0f, glassTabShiftPx(1f, 5, Float.NaN, false), 0f)
    }
}
