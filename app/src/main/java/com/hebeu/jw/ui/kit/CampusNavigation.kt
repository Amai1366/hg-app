// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.kit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
    val translucent = LocalCampusTranslucent.current
    Box(Modifier.fillMaxSize()) {
        content(state.selectedIndex)
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 8.dp)
                .widthIn(max = 500.dp).fillMaxWidth(),
            shape = CampusCorners.extraLarge,
            color = cs.surface.copy(alpha = if (translucent) .96f else 1f),
            shadowElevation = if (translucent) 4.dp else 0.dp,
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).selectableGroup().padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically) {
                items.forEachIndexed { index, tab ->
                    val active = index == state.selectedIndex
                    val tint = if (active) cs.primary else cs.onSurfaceVariant
                    Column(
                        modifier = Modifier.weight(1f).clip(CampusCorners.medium)
                            .selectable(active, role = Role.Tab, onClick = { onSelect(index) })
                            .padding(vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.size(width = 48.dp, height = 30.dp).clip(CampusCorners.full)
                            .background(if (active) cs.primaryContainer else Color.Transparent), contentAlignment = Alignment.Center) {
                            (if (active) tab.selectedIcon ?: tab.icon else tab.icon)(tint)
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
