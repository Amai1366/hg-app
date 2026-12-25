// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.kit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import com.hebeu.jw.ui.components.campusGlassCapsule
import com.hebeu.jw.ui.components.glassTabShiftPx

class CampusNavigator internal constructor(initial: List<String>) {
    internal var stack by mutableStateOf(initial)
        private set
    val canPop get() = stack.size > 1
    fun push(route: String) { if (route != stack.last()) stack = stack + route }
    fun pop(): Boolean {
        if (!canPop) return false
        stack = stack.dropLast(1)
        return true
    }
}

@Composable fun rememberCampusNavigator(root: String): CampusNavigator =
    rememberSaveable(root, saver = Saver(save = { ArrayList(it.stack) }, restore = { CampusNavigator(it) })) {
        CampusNavigator(listOf(root))
    }

@Composable fun CampusNavHost(nav: CampusNavigator, content: @Composable (String) -> Unit) {
    val holder = rememberSaveableStateHolder()
    val stack = nav.stack
    val key = "${stack.size}:${stack.last()}"
    var lastStack by remember { mutableStateOf(stack) }
    SideEffect {
        // Drop only the state of destinations actually removed, not the covered parent.
        lastStack.forEachIndexed { index, route ->
            if (stack.getOrNull(index) != route) holder.removeState("${index + 1}:$route")
        }
        lastStack = stack
    }
    BackHandler(enabled = nav.canPop) { nav.pop() }
    val reduce = campusReduceMotion()
    val fade = remember { Animatable(1f) }
    LaunchedEffect(key) {
        if (!reduce) {
            fade.snapTo(.88f)
            fade.animateTo(1f, tween(150))
        }
    }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }) {
        holder.SaveableStateProvider(key) { content(stack.last()) }
    }
}

data class CampusTabItem(
    val label: String,
    val selectedIcon: (@Composable (Color) -> Unit)? = null,
    val icon: @Composable (Color) -> Unit,
)

class CampusTabScaffoldState(initial: Int) {
    var selectedIndex by mutableIntStateOf(initial)
        private set
    fun select(index: Int) { selectedIndex = index }
}

@Composable fun rememberCampusTabScaffoldState(): CampusTabScaffoldState =
    rememberSaveable(saver = Saver(save = { it.selectedIndex }, restore = { CampusTabScaffoldState(it) })) {
        CampusTabScaffoldState(0)
    }

object CampusTabScaffoldDefaults {
    @Composable fun contentBottomPadding() = 72.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
}

@Composable fun CampusTabScaffold(
    items: List<CampusTabItem>,
    state: CampusTabScaffoldState,
    onSelect: (Int) -> Unit,
    content: @Composable (Int) -> Unit,
) {
    val cs = CampusTheme.colorScheme
    val glass = LocalCampusTranslucent.current
    val reduced = campusReduceMotion() || !glass
    val indicator = animateFloatAsState(
        targetValue = state.selectedIndex.toFloat(),
        animationSpec = if (reduced) snap() else spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = Spring.DampingRatioNoBouncy,
        ),
        label = "glass-tab-indicator",
    )
    Box(Modifier.fillMaxSize()) {
        content(state.selectedIndex)
        BoxWithConstraints(
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                .widthIn(max = 500.dp).fillMaxWidth()
                .campusGlassCapsule(corner = 26.dp, lightPosition = {
                    indicator.value / items.lastIndex.coerceAtLeast(1)
                })
                .heightIn(min = 64.dp).padding(horizontal = 4.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            val tabWidth = maxWidth / items.size.coerceAtLeast(1)
            Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                items.forEachIndexed { index, tab ->
                    val active = index == state.selectedIndex
                    val tint = if (active) cs.primary else cs.onSurfaceVariant
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val iconScale = animateFloatAsState(
                        targetValue = if (!reduced && pressed) .86f else 1f,
                        animationSpec = if (reduced) snap() else spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium,
                        ),
                        label = "glass-tab-press",
                    )
                    Column(
                        // The first column anchors the sliding indicator behind all the
                        // tab glyphs. Don't clip its draw to just the first slot.
                        modifier = Modifier.weight(1f)
                            .then(if (index == 0) Modifier else Modifier.clip(CampusCorners.medium))
                            .selectable(
                                selected = active,
                                interactionSource = interaction,
                                indication = LocalIndication.current,
                                role = Role.Tab,
                                onClick = { onSelect(index) },
                            )
                            .padding(vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(width = 48.dp, height = 30.dp)
                                .then(
                                    if (index != 0) Modifier else Modifier.drawWithCache {
                                        // Slots stay equal widths at every phone size. Anchor the
                                        // capsule to the measured icon box (not a hard-coded y).
                                        val slot = tabWidth.toPx()
                                        val rtl = layoutDirection == LayoutDirection.Rtl
                                        val corner = CornerRadius(size.height / 2f)
                                        val glow = Brush.verticalGradient(
                                            listOf(cs.primaryContainer, cs.primaryContainer, cs.primary.copy(alpha = .14f)),
                                            endY = size.height.coerceAtLeast(1f),
                                        )
                                        val rim = Brush.verticalGradient(
                                            listOf(
                                                Color.White.copy(alpha = if (cs.isDark) .32f else .96f),
                                                cs.outline.copy(alpha = .38f),
                                                cs.outlineVariant.copy(alpha = .62f),
                                            ),
                                            endY = size.height.coerceAtLeast(1f),
                                        )
                                        val stroke = Stroke(1.dp.toPx())
                                        onDrawBehind {
                                            val x = glassTabShiftPx(indicator.value, items.size, slot, rtl)
                                            val start = Offset(x, 0f)
                                            if (glass) {
                                                drawRoundRect(glow, topLeft = start, size = size, cornerRadius = corner)
                                                drawRoundRect(rim, topLeft = start, size = size, cornerRadius = corner, style = stroke)
                                            } else {
                                                drawRoundRect(cs.primaryContainer, topLeft = start, size = size, cornerRadius = corner)
                                            }
                                        }
                                    }
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.graphicsLayer {
                                scaleX = iconScale.value
                                scaleY = iconScale.value
                            }) {
                                (if (active) tab.selectedIcon ?: tab.icon else tab.icon)(tint)
                            }
                        }
                        Text(tab.label, color = tint, style = CampusType.footnote,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable fun CampusBackButton(onClick: () -> Unit) {
    IconButton(onClick) { CampusIcon("chevron-left", contentDescription = "返回") }
}

@Composable fun CampusTitleBar(
    title: String,
    subtitle: String? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().background(CampusDefaults.groupedBackground()).statusBarsPadding()
            .heightIn(min = 56.dp).padding(start = if (navigationIcon == null) 16.dp else 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        navigationIcon?.invoke()
        Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
            Text(title, Modifier.semantics { heading() }, style = CampusType.titleLarge, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = CampusType.footnote, color = CampusTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun Refreshable(onRefresh: (() -> Unit)?, content: @Composable () -> Unit) {
    if (onRefresh == null) content()
    else PullToRefreshBox(
        isRefreshing = false,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize().semantics {
            customActions = listOf(CustomAccessibilityAction("刷新") { onRefresh(); true })
        },
    ) { content() }
}

@Composable fun CampusCompactTitleScaffold(
    title: String,
    subtitle: String? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    searchBar: (@Composable () -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    scrollContent: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(CampusDefaults.groupedBackground())) {
        CampusTitleBar(title, subtitle, navigationIcon, actions)
        searchBar?.let { Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) { it() } }
        Refreshable(onRefresh) {
            if (scrollContent) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            } else Column(Modifier.fillMaxSize(), content = content)
        }
    }
}

@Composable fun CampusLazyCompactTitleScaffold(
    title: String,
    subtitle: String? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    onRefresh: (() -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(CampusDefaults.groupedBackground())) {
        CampusTitleBar(title, subtitle, navigationIcon, actions)
        Refreshable(onRefresh) {
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}
