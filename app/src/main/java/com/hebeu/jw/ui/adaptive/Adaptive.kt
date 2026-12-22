package com.hebeu.jw.ui.adaptive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hebeu.jw.ui.kit.CampusDefaults

/**
 * 窗口宽度分级，断点与 Material 3 WindowSizeClass 一致：
 * - Compact（< 600dp）：手机竖屏，底部标签栏 + 单列内容；
 * - Medium（600–840dp）：折叠屏展开、手机横屏、小平板，左侧导航栏 + 限宽内容；
 * - Expanded（≥ 840dp）：平板横屏、桌面窗口（DeX / 自由窗口 / Chromebook），左侧导航栏 + 更宽内容区。
 */
enum class JwWindowClass { Compact, Medium, Expanded }

/** 纯函数，便于单测：按可用宽度（dp）分级。 */
fun jwWindowClass(widthDp: Float): JwWindowClass = when {
    widthDp < 600f -> JwWindowClass.Compact
    widthDp < 840f -> JwWindowClass.Medium
    else -> JwWindowClass.Expanded
}

/** 当前窗口的布局决策：导航形态、内容最大宽度、课表可用宽度都由这里统一给出。 */
data class JwLayout(
    val windowClass: JwWindowClass,
    val widthDp: Float,
    val heightDp: Float,
) {
    /** 宽屏改用左侧导航栏，不再占用底部空间。 */
    val useRail: Boolean get() = windowClass != JwWindowClass.Compact
    val isExpanded: Boolean get() = windowClass == JwWindowClass.Expanded

    /** 列表 / 表单页最大内容宽度：手机上铺满，宽屏上居中收窄，避免单行拉得过长。 */
    val contentMaxWidth: Dp get() = when (windowClass) {
        JwWindowClass.Compact -> Dp.Infinity
        JwWindowClass.Medium -> 680.dp
        JwWindowClass.Expanded -> 760.dp
    }

    /** 课表七列需要更宽的空间来完整展示课程名与教室。 */
    val timetableMaxWidth: Dp get() = when (windowClass) {
        JwWindowClass.Compact -> Dp.Infinity
        JwWindowClass.Medium -> 880.dp
        JwWindowClass.Expanded -> 1120.dp
    }

    /** 登录 / 启动等单卡片页面的最大宽度。 */
    val formMaxWidth: Dp get() = when (windowClass) {
        JwWindowClass.Compact -> Dp.Infinity
        JwWindowClass.Medium -> 480.dp
        JwWindowClass.Expanded -> 520.dp
    }

    val railWidth: Dp get() = if (windowClass == JwWindowClass.Expanded) 104.dp else 88.dp
}

val LocalJwLayout = compositionLocalOf { JwLayout(JwWindowClass.Compact, 360f, 800f) }

/**
 * 底部内容需要额外预留的高度：
 * 手机底部标签栏模式 = 底栏上沿高度（由 CampusTabScaffoldDefaults.contentBottomPadding 提供）；
 * 宽屏导航栏模式 = 系统手势区 + 16dp。
 */
val LocalJwBottomInset = compositionLocalOf { 0.dp }

@Composable
fun rememberJwLayout(): JwLayout {
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val size = windowInfo.containerSize
    val widthDp = size.width / density.density
    val heightDp = size.height / density.density
    return remember(widthDp, heightDp) { JwLayout(jwWindowClass(widthDp), widthDp, heightDp) }
}

/** 系统手势区 / 导航栏的底部高度。 */
@Composable
fun jwSystemBottomInset(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/**
 * 页面内容限宽容器：宽屏居中收窄，窄屏铺满；同时避让横屏时的刘海 / 挖孔。
 * 背景色与分组列表页面一致，避免限宽后两侧出现断层。
 */
@Composable
fun JwPageFrame(
    maxWidth: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier.fillMaxSize().background(CampusDefaults.groupedBackground()),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = maxWidth)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            content()
        }
    }
}

/**
 * 可滚动内容末尾的留白：保证最后一行能完整滚出底栏 / 手势区之上。
 * 手机标签栏模式使用 [LocalJwBottomInset]（含底栏高度），宽屏与二级页退化为系统手势区。
 */
@Composable
fun JwBottomSpacer(extra: Dp = 8.dp) {
    val provided = LocalJwBottomInset.current
    val system = jwSystemBottomInset()
    Spacer(Modifier.height(maxOf(provided, system) + extra))
}
