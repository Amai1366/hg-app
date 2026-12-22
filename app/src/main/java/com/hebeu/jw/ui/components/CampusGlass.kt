package com.hebeu.jw.ui.components

import com.hebeu.jw.ui.kit.isDark
import androidx.compose.foundation.background
import com.hebeu.jw.ui.kit.LocalCampusTranslucent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.hebeu.jw.ui.kit.CampusTheme

/**
 * 半透明材质 Hero 卡：三层材质里的第 3 层，只给 Hero 主卡、浮层与核心按钮用。
 *
 * 光学构成：
 * - 底：左下纯色 → 右上折光边色的线性柔光；
 * - 右侧同心折光弧面（两道白环 + 一圈辉光）；
 * - 顶部 1px 内高光描边，模拟玻璃厚度与环境顶光；
 * - 极轻弥散投影（Y 偏移 6dp / 模糊 24dp / 透明度 6–10%）。
 *
 * @param parallax 滚动联动微视差（dp）。由调用方把滚动进度映射到 ±6dp，光斑随之位移并轻微衰减。
 */
@Composable
fun CampusGlass(
    modifier: Modifier = Modifier,
    parallax: Float = 0f,
    content: @Composable BoxScope.() -> Unit,
) {
    if (!LocalCampusTranslucent.current) {
        Box(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(CampusTheme.colorScheme.surface), content = content)
        return
    }
    val dark = CampusTheme.colorScheme.isDark
    val base = if (dark) Color(0xFF142338) else Color.White
    val edge = if (dark) Color(0xFF164894) else Color(0xFFBADBFF)
    val glow = if (dark) Color(0xFF378DE7) else Color(0xFF67ADFF)
    val shadowColor = if (dark) Color.Black.copy(alpha = 0.34f) else Color(0xFF155BD0).copy(alpha = 0.10f)
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier
            .fillMaxWidth()
            .shadow(elevation = 12.dp, shape = shape, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(shape)
            .drawWithCache {
                val w = size.width
                val h = size.height
                val shift = parallax.dp.toPx()
                val background = Brush.linearGradient(listOf(base, base, edge), Offset.Zero, Offset(w, h * .55f))
                val center = Offset(w + h * .22f + shift, h * 1.18f - shift * .5f)
                val radius = minOf(w * .58f, h * 1.24f)
                val reflection = if (dark) .24f else .52f
                val fade = 1f - (kotlin.math.abs(parallax) / 12f).coerceIn(0f, 1f) * .35f
                val lens = Brush.radialGradient(
                    0f to glow.copy(alpha = .65f * fade), .68f to glow.copy(alpha = .06f),
                    .93f to Color.White.copy(alpha = .05f), 1f to Color.White.copy(alpha = reflection * fade),
                    center = center, radius = radius,
                )
                val rim = Stroke(1.dp.toPx())
                val highlight = if (dark) Color.White.copy(alpha = .16f) else Color.White.copy(alpha = .70f)
                // 顶部内高光：两端向圆角内收，避免描边在圆角处露头
                val topLine = Brush.horizontalGradient(
                    0f to Color.Transparent,
                    .08f to highlight,
                    .92f to highlight,
                    1f to Color.Transparent,
                    startX = 0f,
                    endX = w,
                )
                onDrawBehind {
                    drawRect(background)
                    drawCircle(lens, radius, center)
                    drawCircle(Color.White.copy(alpha = reflection), radius, center, style = rim)
                    drawCircle(glow.copy(alpha = .20f * fade), radius * .76f, center)
                    drawCircle(Color.White.copy(alpha = reflection), radius * .76f, center, style = rim)
                    drawLine(topLine, Offset(0f, 1.dp.toPx() * .5f), Offset(w, 1.dp.toPx() * .5f), 1.dp.toPx())
                }
            },
        content = content,
    )
}
