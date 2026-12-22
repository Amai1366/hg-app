package com.hebeu.jw.ui

import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.model.GenericRow
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.DetailRow
import com.hebeu.jw.ui.components.EmptyOrFailedView
import com.hebeu.jw.ui.components.EmptyView
import com.hebeu.jw.ui.components.ErrorView
import com.hebeu.jw.ui.components.LoadingView
import com.hebeu.jw.ui.components.formatUpdated
import androidx.compose.material3.IconButton
import com.hebeu.jw.ui.kit.CampusSearchBar
import com.hebeu.jw.ui.kit.CampusSheet
import com.hebeu.jw.ui.kit.CampusSheetContent
import com.hebeu.jw.ui.kit.CampusSheetHeader
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

/** 通用 jqGrid 列表页（培养方案 / 教材查询，以及动态菜单里未单独适配的列表型入口）。 */
@Composable
fun GenericListScreen(vm: MainViewModel, onBack: () -> Unit, onOpenWeb: (String, String) -> Unit = { _, _ -> }) {
    val target = remember { vm.pendingList.value }
    val path = target?.path.orEmpty()
    val title = target?.title?.ifBlank { "数据列表" } ?: "数据列表"
    val webPath = target?.webPath.orEmpty()

    VisibleRefresh(path) { vm.ensureGenericLoaded(path, it) }

    val state = vm.generic[path] ?: GenericUiState()
    var query by rememberSaveable { mutableStateOf("") }
    var detail by remember { mutableStateOf<GenericRow?>(null) }

    val rows = remember(state.data, query) {
        val all = state.data?.rows ?: emptyList()
        val q = query.trim()
        if (q.isEmpty()) all else all.filter { r ->
            r.title.contains(q, true) || r.fields.any { it.first.contains(q, true) || it.second.contains(q, true) }
        }
    }

    CampusCompactTitleScaffold(
        title = title,
        subtitle = formatUpdated(state.updatedAt, state.fromCache).ifEmpty { null },
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            IconButton(onClick = { if (path.isNotEmpty()) vm.loadGeneric(path, force = true) }) {
                CampusIcon("rotate-cw", contentDescription = "刷新")
            }
        },
        searchBar = {
            CampusSearchBar(query = query, onQueryChange = { query = it }, placeholder = "在结果中搜索")
        },
        onRefresh = { if (path.isNotEmpty()) vm.loadGeneric(path, true) },
    ) {
        state.warning?.let { Banner(it, BannerKind.WARNING) }
        when {
            state.loading && state.data == null -> LoadingView("正在加载$title…")
            state.error != null && state.data == null -> ErrorView(state.error, onRetry = { vm.loadGeneric(path, true) })
            query.isNotBlank() && rows.isEmpty() -> EmptyView("没有匹配「$query」的条目")
            rows.isEmpty() -> EmptyOrFailedView(
                text = "未显示$title 数据",
                onRetry = { if (path.isNotEmpty()) vm.loadGeneric(path, true) },
                hint = "该模块可能当前没有数据（例如账号未开放此模块），也可能是教务平台字段有调整。可重试，或改用网页版查看。",
            )
            else -> {
                val total = state.data?.total ?: 0
                Text(
                    "共 $total 条" + if (query.isNotBlank()) " · 匹配 ${rows.size} 条" else "",
                    style = CampusTheme.textStyles.footnote,
                    color = CampusTheme.colorScheme.onSurfaceVariant,
                )
                CampusListSection(header = "数据 · ${rows.size} 条") {
                    rows.forEach { r ->
                        CampusListRow(
                            title = r.title,
                            subtitle = r.fields.take(3).joinToString(" · ") { "${it.first} ${it.second}" }.ifEmpty { null },
                            chevron = true,
                            onClick = { detail = r },
                        )
                    }
                }
            }
        }
        if (webPath.isNotEmpty()) {
            CampusListSection(footer = "数据来自教务平台；如原生列表为空或异常，可在网页版查看完整页面") {
                CampusListRow(
                    title = "网页版$title",
                    subtitle = "在教务平台原页面查看",
                    chevron = true,
                    onClick = { onOpenWeb(webPath, title) },
                )
            }
        }
        JwBottomSpacer()
    }

    detail?.let { row ->
        CampusSheet(onDismiss = { detail = null }) {
            CampusSheetHeader(title = row.title)
            CampusSheetContent {
                CampusListSection(header = "全部字段") {
                    row.raw.entries.forEach { (k, v) ->
                        DetailRow(com.hebeu.jw.data.parse.FIELD_LABELS[k] ?: k, v)
                    }
                }
            }
        }
    }
}
