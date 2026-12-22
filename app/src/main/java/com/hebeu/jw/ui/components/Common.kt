package com.hebeu.jw.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hebeu.jw.ui.theme.JwText
import com.hebeu.jw.ui.theme.jwSemanticColors
import com.hebeu.jw.ui.kit.CampusIconButton
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListCard
import com.hebeu.jw.ui.kit.CampusDefaults
import com.hebeu.jw.ui.kit.CampusTheme

/**
 * 不透明分组容器：iOS 26 grouped container，26dp G2 连续圆角，无描边。
 * 玻璃只给浮层用，正文卡片一律不透明——这是 Liquid Glass 的铁律。
 */
@Composable
fun JwCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    var base = modifier.fillMaxWidth()
    if (onClick != null) base = base.jwPressable(onClick = onClick)
    CampusListCard(modifier = base) {
        Column(modifier = Modifier.padding(padding), content = content)
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = CampusTheme.textStyles.navTitle, color = CampusTheme.colorScheme.onSurface)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = CampusTheme.textStyles.footnote, color = CampusTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (actionText != null && onAction != null) {
            CampusIconButton(onClick = onAction) { Text(actionText, style = CampusTheme.textStyles.subhead) }
        }
    }
}

enum class BannerKind { WARNING, ERROR, INFO, DEMO }

/** 提示条：语义色只走 [jwSemanticColors]，不额外引入第三套色相。 */
@Composable
fun Banner(text: String, kind: BannerKind, modifier: Modifier = Modifier) {
    val cs = CampusTheme.colorScheme
    val semantic = jwSemanticColors()
    val (bg, fg, iconName) = when (kind) {
        BannerKind.WARNING -> Triple(semantic.warningContainer, semantic.onWarningContainer, "triangle-alert")
        BannerKind.ERROR -> Triple(semantic.dangerContainer, semantic.onDangerContainer, "circle-alert")
        BannerKind.INFO -> Triple(cs.primaryContainer, cs.onPrimaryContainer, "info")
        BannerKind.DEMO -> Triple(CampusDefaults.fill(), cs.onSurfaceVariant, "sparkles")
    }
    Row(
        modifier = modifier.fillMaxWidth().clip(CampusTheme.shapes.small).background(bg).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        CampusIcon(iconName, tint = fg, size = 16.dp, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(text, style = CampusTheme.textStyles.footnote, color = fg, modifier = Modifier.weight(1f))
    }
}

@Composable
fun Pill(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.clip(CampusTheme.shapes.full).background(bg).padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text, style = CampusTheme.textStyles.footnote, color = fg, maxLines = 1)
    }
}

@Composable
fun SkeletonBox(modifier: Modifier = Modifier, radius: Dp = 8.dp) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f, targetValue = 0.8f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "alpha",
    )
    Box(modifier.clip(CampusTheme.shapes.small).background(CampusDefaults.fill().copy(alpha = alpha)))
}

@Composable
fun LoadingView(text: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        androidx.compose.material3.CircularProgressIndicator(Modifier.size(32.dp), color = CampusTheme.colorScheme.primary, strokeWidth = 3.dp)
        Spacer(Modifier.height(12.dp))
        Text(text, style = CampusTheme.textStyles.subhead, color = CampusTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ErrorView(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier, title: String = "加载失败") {
    val cs = CampusTheme.colorScheme
    val semantic = jwSemanticColors()
    Column(
        modifier = modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(52.dp).clip(CampusTheme.shapes.medium).background(semantic.dangerContainer),
            contentAlignment = Alignment.Center,
        ) {
            CampusIcon("circle-alert", tint = semantic.onDangerContainer, size = 28.dp, contentDescription = null)
        }
        Spacer(Modifier.height(12.dp))
        Text(title, style = CampusTheme.textStyles.navTitle, color = cs.onSurface)
        Spacer(Modifier.height(6.dp))
        androidx.compose.material3.Text(message, style = CampusTheme.textStyles.subhead, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        CampusIconButton(onClick = onRetry) { CampusIcon("rotate-cw", contentDescription = "重试") }
    }
}

@Composable
fun EmptyView(text: String, modifier: Modifier = Modifier) {
    val cs = CampusTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(52.dp).clip(CampusTheme.shapes.medium).background(CampusDefaults.fill()),
            contentAlignment = Alignment.Center,
        ) {
            CampusIcon("inbox", tint = cs.onSurfaceVariant, size = 26.dp, contentDescription = null)
        }
        Spacer(Modifier.height(10.dp))
        androidx.compose.material3.Text(text, style = CampusTheme.textStyles.subhead, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/**
 * 功能 key → Lucide 图标名。
 * 目录里登记过的 key 直接用目录里的名字（保证搜索结果、随手办、二级页三处图标一致），
 * 目录外的老 key 走下面的显式映射，其余兜底成 layout-grid。
 */
fun functionIconName(key: String): String = when (key) {
    "calendar" -> "calendar-days"
    "grade" -> "chart-no-axes-column-increasing"
    "exam" -> "calendar-check-2"
    "badge" -> "graduation-cap"
    "plan" -> "network"
    "select" -> "clipboard-check"
    "rate" -> "star"
    "room" -> "door-open"
    "list" -> "list"
    "book" -> "book-open"
    "progress" -> "trending-up"
    "graduate" -> "award"
    "practice" -> "flask-conical"
    "trophy" -> "trophy"
    "notice" -> "bell"
    else -> if (key in com.hebeu.jw.data.ServiceDirectory.iconNames) key else "layout-grid"
}

fun formatDateTime(millis: Long): String {
    if (millis <= 0) return "—"
    return java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date(millis))
}

fun formatUpdated(updatedAt: Long, fromCache: Boolean): String {
    if (updatedAt <= 0) return ""
    val zone = com.hebeu.jw.data.model.SCHOOL_ZONE
    val time = java.time.Instant.ofEpochMilli(updatedAt).atZone(zone)
    val pattern = if (time.toLocalDate() == java.time.LocalDate.now(zone)) "HH:mm" else "M月d日 HH:mm"
    val text = time.format(java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.CHINA))
    return text + " 已核对" + if (fromCache) " · 缓存" else ""
}

@Composable
fun DetailRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, style = CampusTheme.textStyles.subhead, color = CampusTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(76.dp))
        Text(value, style = CampusTheme.textStyles.body, color = CampusTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

/**
 * 空态 + 疑似失败提示（U1）：服务器返回成功但解析出 0 条时，不能只说「暂无数据」误导用户。
 * 给出「可能字段变化」提示与重试入口，把「没取到」和「真的没有」区分开。
 */
@Composable
fun EmptyOrFailedView(
    text: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String = "如果这里本应有数据，可能是教务平台字段发生变化或未解析到内容。可点重试，或在「我的 → 接口诊断」查看原因。",
) {
    val cs = CampusTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(52.dp).clip(CampusTheme.shapes.medium).background(CampusDefaults.fill()),
            contentAlignment = Alignment.Center,
        ) {
            CampusIcon("inbox", tint = cs.onSurfaceVariant, size = 26.dp, contentDescription = null)
        }
        Spacer(Modifier.height(10.dp))
        androidx.compose.material3.Text(text, style = CampusTheme.textStyles.subhead, color = cs.onSurface, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        androidx.compose.material3.Text(hint, style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        CampusIconButton(onClick = onRetry) { CampusIcon("rotate-cw", contentDescription = "重试") }
    }
}

/** 横向筛选/选择胶囊（星期、节次、校区、学期共用）。视觉尺寸保持紧凑，触控热区统一为 48dp 高。 */
@Composable
fun SelectChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = CampusTheme.colorScheme
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(CampusTheme.shapes.full)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = CampusTheme.textStyles.subhead,
            color = if (selected) cs.onPrimary else cs.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier
                .clip(CampusTheme.shapes.full)
                .background(if (selected) cs.primary else CampusDefaults.fill())
                .padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}

/** 文字按钮（刷新 / 回到本周 / 查看记录等）：视觉是紧凑文字，热区不小于 48 × 48dp。 */
@Composable
fun JwTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = CampusTheme.colorScheme.primary,
) {
    val cs = CampusTheme.colorScheme
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(CampusTheme.shapes.full)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = JwText.body(),
            color = if (enabled) color else cs.onSurfaceVariant.copy(alpha = 0.55f),
            maxLines = 1,
        )
    }
}
