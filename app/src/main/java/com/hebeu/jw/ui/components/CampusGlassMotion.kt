// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.components

/** Bound scroll-derived optics before converting to pixels on different screen densities. */
internal fun glassParallaxShiftDp(parallaxDp: Float, reducedMotion: Boolean): Float =
    if (reducedMotion || !parallaxDp.isFinite()) 0f else parallaxDp.coerceIn(-24f, 24f) * 2.8f

/** A static centred highlight is the reduced-motion fallback. */
internal fun glassLightFraction(progress: Float, reducedMotion: Boolean): Float =
    if (reducedMotion || !progress.isFinite()) .5f else progress.coerceIn(0f, 1f)

/** Shared geometry: the moving capsule is anchored to the measured first tab slot. */
internal fun glassTabShiftPx(index: Float, count: Int, slotWidthPx: Float, rtl: Boolean): Float {
    if (!index.isFinite() || !slotWidthPx.isFinite() || count < 2 || slotWidthPx <= 0f) return 0f
    val distance = index.coerceIn(0f, (count - 1).toFloat()) * slotWidthPx
    return if (rtl) -distance else distance
}
