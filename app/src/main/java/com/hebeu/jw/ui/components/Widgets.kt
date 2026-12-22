package com.hebeu.jw.ui.components

import com.hebeu.jw.ui.kit.isDark
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hebeu.jw.ui.theme.JwText
import com.hebeu.jw.ui.theme.jwSemanticColors
import com.hebeu.jw.ui.kit.campusReduceMotion
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListCard
import com.hebeu.jw.ui.kit.CampusDefaults
import com.hebeu.jw.ui.kit.CampusTheme

/* ------------------------------------------------------------------ 动效 */

/**
 * 玻璃按压微反馈：短时缩放；系统开启「减弱动态效果」时不缩放。
 * 热区与点击语义和普通 clickable 完全一致。
 */
@Composable
fun Modifier.jwPressable(
    enabled: Boolean = true,
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val reduce = campusReduceMotion()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduce) 0.975f else 1f,
        animationSpec = tween(durationMillis = if (pressed) 75 else 125),
        label = "press-scale",
    )
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(
            interactionSource = interaction,
            indication = LocalIndication.current,
            enabled = enabled,
            role = role,
            onClickLabel = onClickLabel,
            onClick = onClick,
        )
}

/** 轻触觉反馈：勾选待办、翻转余额、点主按钮时给一次微震。 */
@Composable
fun rememberJwTick(): () -> Unit {
    val haptic = LocalHapticFeedback.current
    return remember(haptic) { { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
}

/**
 * 数字垂直翻滚：余额显隐、学期 GPA 切换、电费刷新都走这里。
 * 文本本身用等宽数字，宽度不抖；减弱动态效果时退化为直接替换。
 */
@Composable
fun JwRollingText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = JwText.metric(),
    color: Color = CampusTheme.colorScheme.onSurface,
    maxLines: Int = 1,
) {
    if (campusReduceMotion()) {
        Text(text, modifier, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        return
    }
    AnimatedContent(
        targetState = text,
        modifier = modifier,
        transitionSpec = {
            (slideInVertically(tween(240)) { it / 3 } + fadeIn(tween(180))) togetherWith
                (slideOutVertically(tween(240)) { -it / 3 } + fadeOut(tween(180)))
        },
        label = "rolling-text",
    ) { value ->
        Text(value, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/* ------------------------------------------------------------------ 遮罩 */

/**
 * 底栏渐隐遮罩：滚动内容平滑隐入悬浮玻璃底栏之后，消除「文字穿过胶囊」的脏感。
 *
 * 只画不拦：没有挂任何指针修饰符，点击会穿透到下面的正文。
 */
@Composable
fun JwBottomScrim(modifier: Modifier = Modifier, height: Dp = 88.dp) {
    val canvas = CampusTheme.colorScheme.background
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    .45f to canvas.copy(alpha = .55f),
                    .8f to canvas.copy(alpha = .85f),
                    1f to canvas.copy(alpha = .94f),
                ),
            ),
    )
}

/* ------------------------------------------------------------------ 卡片 */

/**
 * 数据指标微卡：等宽大数字 + 一行标签 + 一行短说明。
 * 不透明信息层（第 2 层），长列表与指标卡一律不用玻璃。
 */
@Composable
fun JwMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    valueColor: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null,
) {
    val cs = CampusTheme.colorScheme
    val base = modifier.fillMaxWidth()
    val clickable = if (onClick != null) base.jwPressable(onClick = onClick) else base
    CampusListCard(modifier = clickable) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label, style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            JwRollingText(
                text = value,
                style = JwText.metric(),
                color = if (valueColor == Color.Unspecified) cs.onSurface else valueColor,
            )
            if (!caption.isNullOrBlank()) {
                Text(caption, style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/**
 * Bento 方卡：不透明容器，供校园页「校园卡 | 宿舍用电」双列并排使用。
 * minHeight 由调用方给同一个值，保证两列等高。
 */
@Composable
fun JwBentoCard(
    modifier: Modifier = Modifier,
    minHeight: Dp = 132.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val base = modifier.fillMaxWidth().heightIn(min = minHeight)
    val clickable = if (onClick != null) base.jwPressable(onClick = onClick) else base
    CampusListCard(modifier = clickable) {
        // fillMaxSize：配合调用方给的固定高度，让内部可以用 weight 把末行压到卡片底部
        Column(Modifier.fillMaxSize().padding(16.dp), content = content)
    }
}

/* ------------------------------------------------------------------ 标签 */

enum class JwTagKind { NEUTRAL, ACCENT, WARNING, DANGER, SUCCESS }

/** 语义小标签：逾期 / 今天 / 明天 / 已核对。颜色只在语义需要时出现。 */
@Composable
fun JwStatusTag(text: String, kind: JwTagKind = JwTagKind.NEUTRAL, modifier: Modifier = Modifier) {
    val cs = CampusTheme.colorScheme
    val semantic = jwSemanticColors()
    val (bg, fg) = when (kind) {
        JwTagKind.NEUTRAL -> CampusDefaults.fill() to cs.onSurfaceVariant
        JwTagKind.ACCENT -> cs.primaryContainer to cs.onPrimaryContainer
        JwTagKind.WARNING -> semantic.warningContainer to semantic.onWarningContainer
        JwTagKind.DANGER -> semantic.dangerContainer to semantic.onDangerContainer
        JwTagKind.SUCCESS -> semantic.successContainer to semantic.onSuccessContainer
    }
    Box(modifier.clip(CampusTheme.shapes.full).background(bg).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(text, style = JwText.meta().copy(fontWeight = FontWeight.Medium), color = fg, maxLines = 1)
    }
}

/* ------------------------------------------------------------------ 按钮 */

/**
 * 品牌蓝胶囊主按钮：整页唯一的实心主色按钮（「出示身份码」）。
 * 高度固定 48dp，热区不小于 48 × 48dp。
 */
@Composable
fun JwPrimaryCapsule(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: String? = null,
    enabled: Boolean = true,
) {
    val cs = CampusTheme.colorScheme
    val tick = rememberJwTick()
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(CampusTheme.shapes.full)
            .background(if (enabled) cs.primary else CampusDefaults.fill())
            .jwPressable(enabled = enabled, onClick = { tick(); onClick() })
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            CampusIcon(
                icon,
                tint = if (enabled) cs.onPrimary else cs.onSurfaceVariant,
                size = 18.dp,
                contentDescription = null,
            )
        }
        Text(
            text,
            style = JwText.body().copy(fontWeight = FontWeight.SemiBold),
            color = if (enabled) cs.onPrimary else cs.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 轻量胶囊按钮：次级动作（「编辑首页布局」「查看全部」）。视觉轻，热区仍 ≥ 48dp。 */
@Composable
fun JwCapsuleAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: String? = null,
    tone: JwTagKind = JwTagKind.NEUTRAL,
) {
    val cs = CampusTheme.colorScheme
    val semantic = jwSemanticColors()
    val (bg, fg) = when (tone) {
        JwTagKind.ACCENT -> cs.primaryContainer to cs.onPrimaryContainer
        JwTagKind.WARNING -> semantic.warningContainer to semantic.onWarningContainer
        JwTagKind.DANGER -> semantic.dangerContainer to semantic.onDangerContainer
        JwTagKind.SUCCESS -> semantic.successContainer to semantic.onSuccessContainer
        JwTagKind.NEUTRAL -> CampusDefaults.fill() to cs.onSurface
    }
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(CampusTheme.shapes.full)
            .background(bg)
            .jwPressable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) CampusIcon(icon, tint = fg, size = 16.dp, contentDescription = null)
        Text(text, style = JwText.bodyStrong(), color = fg, maxLines = 1)
    }
}

/* ------------------------------------------------------------------ 图标底块 */

/**
 * 图标底块双轨制：全应用只有「强调」与「中性」两套底块颜色，
 * 不再按功能各配一种色相，避免设置页出现彩虹。
 */
enum class JwIconTrack { ACCENT, NEUTRAL }

@Composable
fun jwIconTrackColors(track: JwIconTrack): Pair<Color, Color> {
    val cs = CampusTheme.colorScheme
    return when (track) {
        JwIconTrack.ACCENT -> cs.primaryContainer to cs.onPrimaryContainer
        JwIconTrack.NEUTRAL -> CampusDefaults.fill() to cs.onSurfaceVariant
    }
}

@Composable
fun JwIconBlock(
    icon: String,
    track: JwIconTrack = JwIconTrack.NEUTRAL,
    size: Dp = 36.dp,
    iconSize: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    val (bg, fg) = jwIconTrackColors(track)
    Box(
        modifier.size(size).clip(CampusTheme.shapes.medium).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        CampusIcon(icon, tint = fg, size = iconSize, contentDescription = null)
    }
}

/* ------------------------------------------------------------------ 玻璃胶囊 */

/**
 * 悬浮玻璃胶囊容器：只给输入栏、浮动操作条这类浮层用。
 * 1px 内高光描边 + 弥散投影，和 Hero 卡的顶光保持一致。
 */
@Composable
fun JwGlassCapsule(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 6.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val cs = CampusTheme.colorScheme
    val shape = RoundedCornerShape(percent = 50)
    val translucent = com.hebeu.jw.ui.kit.LocalCampusTranslucent.current
    val shadowColor = if (cs.isDark) Color.Black.copy(alpha = 0.4f) else Color(0xFF155BD0).copy(alpha = 0.14f)
    Row(
        modifier
            .shadow(if (translucent) 12.dp else 0.dp, shape, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(shape)
            .background(cs.surface.copy(alpha = if (!translucent) 1f else if (cs.isDark) 0.88f else 0.94f))
            .border(1.dp, Color.White.copy(alpha = if (!translucent) 0f else if (cs.isDark) 0.14f else 0.72f), shape)
            .padding(horizontal = contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 圆形图标主按钮：发送、确认这类只有一个动作的地方。热区固定 44dp。 */
@Composable
fun JwCircleAction(
    icon: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null,
    size: Dp = 44.dp,
) {
    val cs = CampusTheme.colorScheme
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (enabled) cs.primary else CampusDefaults.fill())
            .jwPressable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CampusIcon(
            icon,
            tint = if (enabled) cs.onPrimary else cs.onSurfaceVariant,
            size = 18.dp,
            contentDescription = contentDescription,
        )
    }
}
