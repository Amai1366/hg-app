package com.hebeu.jw.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hebeu.jw.ui.kit.CampusTheme
import com.hebeu.jw.ui.kit.LocalCampusTranslucent
import com.hebeu.jw.ui.kit.campusReduceMotion
import com.hebeu.jw.ui.kit.isDark

/**
 * Public Compose glass: cached optical gradients, paired inner rims and moveable light.
 * Text sits on a nearly opaque themed paper surface; highlights are concentrated on the rim.
 * The original theme colours remain intact. No external blur/shader dependency is necessary.
 */
@Composable
fun CampusGlass(
    modifier: Modifier = Modifier,
    parallax: Float = 0f,
    content: @Composable BoxScope.() -> Unit,
) {
    val cs = CampusTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    if (!LocalCampusTranslucent.current) {
        Box(modifier.fillMaxWidth().clip(shape).background(cs.surface)
            .border(1.dp, cs.outlineVariant.copy(alpha = .60f), shape), content = content)
        return
    }
    val dark = cs.isDark
    val reduced = campusReduceMotion()
    val entry = remember { Animatable(1f) }
    LaunchedEffect(reduced) {
        if (reduced) {
            entry.snapTo(1f)
        } else {
            // One short sweep, not a continuous background animation.
            entry.snapTo(0f)
            entry.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
        }
    }
    val base = cs.surface
    val edge = lerp(base, cs.primaryContainer, if (dark) .34f else .74f)
    val shadowColor = if (dark) Color.Black.copy(alpha = .32f) else cs.primary.copy(alpha = .13f)

    Box(
        modifier = modifier.fillMaxWidth()
            .shadow(10.dp, shape, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(shape)
            .border(1.dp, cs.outlineVariant.copy(alpha = .70f), shape)
            .drawWithCache {
                val width = size.width
                val height = size.height
                if (width <= 0f || height <= 0f) {
                    return@drawWithCache onDrawBehind { }
                }
                val radius = minOf(width * .66f, height * 1.40f)
                val shift = glassParallaxShiftDp(parallax, reduced).dp.toPx()
                val background = Brush.linearGradient(
                    0f to base, .48f to base, 1f to edge,
                    start = Offset.Zero, end = Offset(width, height * .62f),
                )
                // Coloured light and double concentric bands suggest thickness without
                // raising the luminance of the whole dark card or washing out course text.
                val lens = Brush.radialGradient(
                    0f to cs.primaryContainer.copy(alpha = if (dark) .20f else .38f),
                    .60f to Color.Transparent,
                    .82f to cs.primary.copy(alpha = if (dark) .06f else .09f),
                    .92f to Color.Transparent,
                    .98f to Color.White.copy(alpha = if (dark) .13f else .64f),
                    1f to Color.Transparent,
                    center = Offset.Zero, radius = radius,
                )
                val rimTint = cs.primary.copy(alpha = if (dark) .22f else .24f)
                val rimLight = Color.White.copy(alpha = if (dark) .19f else .94f)
                val tintedStroke = Stroke(2.8.dp.toPx())
                val lightStroke = Stroke(1.dp.toPx())
                val topRim = Brush.horizontalGradient(
                    .0f to Color.Transparent,
                    .18f to Color.White.copy(alpha = if (dark) .10f else .80f),
                    .65f to Color.White.copy(alpha = if (dark) .30f else 1f),
                    1f to Color.Transparent,
                    startX = 0f, endX = width,
                )
                val lineWidth = 1.5.dp.toPx()

                onDrawBehind {
                    drawRect(background)
                    // Move the lens in response to the actual scroll delta and a brief
                    // entrance sweep; changing the transform does not rebuild its shader.
                    val arrival = if (reduced) 1f else entry.value
                    val center = Offset(
                        width + height * .11f + shift + (1f - arrival) * height * .16f,
                        height * 1.12f - shift * .40f,
                    )
                    translate(center.x, center.y) {
                        drawCircle(lens, radius, Offset.Zero)
                        drawCircle(rimTint, radius, Offset.Zero, style = tintedStroke)
                        drawCircle(rimLight, radius, Offset.Zero, style = lightStroke)
                        drawCircle(rimTint, radius * .73f, Offset.Zero, style = tintedStroke)
                        drawCircle(rimLight, radius * .73f, Offset.Zero, style = lightStroke)
                    }
                    drawLine(topRim, Offset(0f, lineWidth), Offset(width, lineWidth), lineWidth)
                }
            },
        content = content,
    )
}

/**
 * A shallow optical shell for floating navigation and the assistant input.
 * The caller may provide a moving light position between 0 (start) and 1 (end).
 * Animation values are read during drawing, so the content isn't recomposed every frame.
 */
@Composable
internal fun Modifier.campusGlassCapsule(
    corner: Dp,
    lightPosition: () -> Float = { .5f },
    selected: Boolean = false,
): Modifier {
    val cs = CampusTheme.colorScheme
    val shape = RoundedCornerShape(corner)
    val base = if (selected) cs.primaryContainer else cs.surface
    val glass = LocalCampusTranslucent.current
    if (!glass) {
        return clip(shape).background(base)
            .border(1.dp, cs.outlineVariant.copy(alpha = .72f), shape)
    }
    val dark = cs.isDark
    val reduced = campusReduceMotion()
    val tint = lerp(base, cs.primaryContainer, if (selected) 0f else .21f)
    val shadowColor = if (dark) Color.Black.copy(alpha = .38f) else cs.primary.copy(alpha = .14f)
    val materialAlpha = if (selected) 1f else .94f

    return shadow(if (selected) 1.dp else 8.dp, shape, ambientColor = shadowColor, spotColor = shadowColor)
        .clip(shape)
        .drawWithCache {
            val width = size.width
            val height = size.height
            if (width <= 0f || height <= 0f) {
                return@drawWithCache onDrawBehind { }
            }
            val cornerPx = minOf(corner.toPx(), width * .5f, height * .5f)
            val rimWidth = 1.dp.toPx()
            val background = Brush.verticalGradient(
                listOf(base.copy(alpha = materialAlpha), tint.copy(alpha = materialAlpha)),
                endY = height,
            )
            val rim = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (dark) .26f else .96f),
                    cs.outline.copy(alpha = if (dark) .28f else .30f),
                    cs.outlineVariant.copy(alpha = .84f),
                ),
                endY = height,
            )
            val sparkleRadius = maxOf(height * 1.45f, width * .18f)
            val sparkle = Brush.radialGradient(
                0f to Color.White.copy(alpha = if (dark) .10f else .80f),
                .38f to cs.primary.copy(alpha = if (dark) .10f else .14f),
                1f to Color.Transparent,
                center = Offset.Zero, radius = sparkleRadius,
            )

            onDrawBehind {
                drawRect(background)
                val progress = glassLightFraction(lightPosition(), reduced)
                // Moving sheen is confined to the shell's top edge outside label centres.
                translate(width * (.12f + progress * .76f), -height * .87f) {
                    drawCircle(sparkle, sparkleRadius, Offset.Zero)
                }
                drawRoundRect(
                    rim,
                    topLeft = Offset(rimWidth / 2, rimWidth / 2),
                    size = Size((width - rimWidth).coerceAtLeast(0f), (height - rimWidth).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius((cornerPx - rimWidth / 2).coerceAtLeast(0f)),
                    style = Stroke(rimWidth),
                )
            }
        }
}
