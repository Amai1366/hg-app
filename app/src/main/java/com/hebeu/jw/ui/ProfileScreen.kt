package com.hebeu.jw.ui

import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.EmptyOrFailedView
import com.hebeu.jw.ui.components.ErrorView
import com.hebeu.jw.ui.components.LoadingView
import com.hebeu.jw.ui.components.formatUpdated
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

@Composable
fun ProfileScreen(vm: MainViewModel, onBack: () -> Unit) {
    val state by vm.profile.collectAsStateWithLifecycle()
    VisibleRefresh { vm.loadProfile(it) }

    CampusCompactTitleScaffold(
        title = "学籍信息",
        subtitle = formatUpdated(state.updatedAt, state.fromCache).ifEmpty { null },
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            IconButton(onClick = { vm.loadProfile(true) }) {
                CampusIcon("rotate-cw", contentDescription = "刷新学籍信息")
            }
        },
        onRefresh = { vm.loadProfile(true) },
    ) {
        state.warning?.let { Banner(it, BannerKind.WARNING) }
        when {
            state.loading && state.data.isEmpty() -> LoadingView("正在加载学籍信息…")
            state.error != null && state.data.isEmpty() -> ErrorView(state.error ?: "加载失败", onRetry = { vm.loadProfile(true) })
            state.data.isEmpty() -> EmptyOrFailedView("未显示学籍信息", onRetry = { vm.loadProfile(true) })
            else -> CampusListSection(
                header = "基本信息 · ${state.data.size} 项",
                footer = "数据来自教务平台学籍信息页",
            ) {
                state.data.forEach { f ->
                    CampusListRow(title = f.label, value = f.value)
                }
            }
        }
        JwBottomSpacer()
    }
}
