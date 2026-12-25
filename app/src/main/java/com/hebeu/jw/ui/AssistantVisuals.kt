// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hebeu.jw.ui.components.jwPressable
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusTheme
import com.hebeu.jw.ui.kit.campusReduceMotion
import com.hebeu.jw.ui.theme.JwText
import kotlin.math.cos
import kotlin.math.PI

/** Open-source AndroidX Compose Animation, already in the app. No external illustration or SDK. */
@Composable
internal fun AssistantDisclosure(visible: Boolean, content: @Composable () -> Unit) {
    if (campusReduceMotion()) {
        if (visible) content()
        return
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)) + expandVertically(tween(190, easing = FastOutSlowInEasing), expandFrom = Alignment.Top),
        exit = fadeOut(tween(90)) + shrinkVertically(tween(140), shrinkTowards = Alignment.Top),
    ) { content() }
}

/** Tiny open-book line drawing, intentionally decorative. It never overlaps the heading. */
@Composable
internal fun AssistantFolioMark(modifier: Modifier = Modifier) {
    val cs = CampusTheme.colorScheme
    Canvas(modifier) {
        val u = size.minDimension / 64f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        val ink = cs.primary
        val left = Path().apply {
            moveTo(7f*u,19f*u); quadraticTo(18f*u,15f*u,31f*u,24f*u)
            lineTo(31f*u,49f*u); quadraticTo(19f*u,42f*u,7f*u,44f*u); close()
        }
        val right = Path().apply {
            moveTo(31f*u,24f*u); quadraticTo(43f*u,16f*u,56f*u,19f*u)
            lineTo(56f*u,44f*u); quadraticTo(44f*u,42f*u,31f*u,49f*u); close()
        }
        drawPath(left, ink.copy(alpha=.09f)); drawPath(right, ink.copy(alpha=.18f))
        drawPath(left, ink.copy(alpha=.68f), style=Stroke(1.8f*u))
        drawPath(right, ink.copy(alpha=.68f), style=Stroke(1.8f*u))
        for (y in listOf(26f,32f)) drawLine(ink.copy(alpha=.4f),p(12f,y),p(25f,y+3),1.5f*u,StrokeCap.Round)
        drawLine(ink.copy(alpha=.55f),p(38f,29f),p(49f,26f),1.5f*u,StrokeCap.Round)
        drawLine(ink,p(48f,8f),p(48f,14f),1.7f*u,StrokeCap.Round)
        drawLine(ink,p(45f,11f),p(51f,11f),1.7f*u,StrokeCap.Round)
    }
}

@Composable
internal fun AssistantSectionLabel(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(Modifier.size(width = 17.dp, height = 2.dp).clip(CampusTheme.shapes.full).background(CampusTheme.colorScheme.primary))
        Text(text, style = JwText.meta().copy(fontWeight = FontWeight.SemiBold),
            color = CampusTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun AssistantShortcut(icon: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    val cs = CampusTheme.colorScheme
    Row(
        Modifier.clip(CampusTheme.shapes.medium)
            .background(cs.surface).border(1.dp, cs.outlineVariant.copy(alpha = .77f), CampusTheme.shapes.medium)
            .jwPressable(enabled = enabled, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        CampusIcon(icon, contentDescription = null, tint = if (enabled) cs.primary else cs.onSurfaceVariant, size = 16.dp)
        Text(label, style = JwText.bodyStrong(), color = if (enabled) cs.onSurface else cs.onSurfaceVariant)
    }
}

/** Reports the actual activity in words; moving bars convey activity, not fabricated completion. */
@Composable
internal fun AssistantSignal() {
    val cs = CampusTheme.colorScheme
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val moving = !campusReduceMotion() && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val phase = if (moving) rememberInfiniteTransition(label = "查询指示").animateFloat(
        0f, 1f, animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing)), label = "波形",
    ) else null
    Canvas(Modifier.size(20.dp)) {
        val unit = size.minDimension / 20f
        val t = phase?.value ?: .16f
        for (i in 0..2) {
            val x = (4f + i * 6f) * unit
            val half = (3.3f + 2.5f * cos((t - .18*i) * 2 * PI).toFloat()) * unit
            drawLine(cs.primary, Offset(x, center.y-half), Offset(x, center.y+half), strokeWidth = 2.5f * unit, cap = StrokeCap.Round)
        }
    }
}
