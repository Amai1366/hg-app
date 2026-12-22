package com.hebeu.jw.ui

import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import android.content.ClipData
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.model.NoticeItem
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.EmptyOrFailedView
import com.hebeu.jw.ui.components.EmptyView
import com.hebeu.jw.ui.components.ErrorView
import com.hebeu.jw.ui.components.LoadingView
import com.hebeu.jw.ui.components.formatUpdated
import kotlinx.coroutines.launch
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListCard
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

/** 全部通知公告（原生列表）。 */
@Composable
fun NoticeListScreen(vm: MainViewModel, onBack: () -> Unit, onOpenNotice: (NoticeItem) -> Unit) {
    val state by vm.notices.collectAsStateWithLifecycle()
    VisibleRefresh { vm.loadNotices(it) }

    CampusCompactTitleScaffold(
        title = "通知公告",
        subtitle = formatUpdated(state.updatedAt, state.fromCache).ifEmpty { null },
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            IconButton(onClick = { vm.loadNotices(true) }) {
                CampusIcon("rotate-cw", contentDescription = "刷新")
            }
        },
        onRefresh = { vm.loadNotices(true) },
    ) {
        state.warning?.let { Banner(it, BannerKind.WARNING) }
        when {
            state.loading && state.data.isEmpty() -> LoadingView("正在加载通知…")
            state.error != null && state.data.isEmpty() -> ErrorView(state.error ?: "加载失败", onRetry = { vm.loadNotices(true) })
            state.data.isEmpty() -> EmptyOrFailedView("暂无通知", onRetry = { vm.loadNotices(true) })
            else -> {
                CampusListSection(
                    header = "最近通知 · ${state.data.size} 条",
                    footer = "来自教务平台通知栏，点开直接阅读全文",
                ) {
                    state.data.forEach { n ->
                        CampusListRow(
                            title = n.title,
                            subtitle = n.date.take(16).ifEmpty { null },
                            chevron = true,
                            onClick = { onOpenNotice(n) },
                        )
                    }
                }
            }
        }
        JwBottomSpacer()
    }
}

/** 通知详情：直接展示教务通知正文（xxnr），可长按选择或一键复制。 */
@Composable
fun NoticeDetailScreen(vm: MainViewModel, onBack: () -> Unit, onOpenWeb: (String, String) -> Unit) {
    val noticeId by vm.pendingNotice.collectAsStateWithLifecycle()
    val notices by vm.notices.collectAsStateWithLifecycle()
    VisibleRefresh { vm.loadNotices(it) }
    val cs = CampusTheme.colorScheme
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val n = notices.data.firstOrNull { it.id == noticeId }

    CampusCompactTitleScaffold(
        title = "通知详情",
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            if (n != null) {
                IconButton(onClick = {
                    val text = buildString {
                        appendLine(n.title)
                        if (n.date.isNotBlank()) appendLine(n.date)
                        appendLine()
                        append(n.content.ifBlank { n.summary })
                    }
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("通知内容", text.trimEnd())))
                        Toast.makeText(context, "已复制通知内容", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    CampusIcon("copy", contentDescription = "复制")
                }
            }
        },
    ) {
        if (n == null) {
            EmptyView("这条通知已不在近期列表中")
            return@CampusCompactTitleScaffold
        }
        CampusListCard {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(n.title, style = CampusTheme.textStyles.navTitle, color = cs.onSurface)
                if (n.date.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(n.date, style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                val body = n.content.ifBlank { n.summary }
                if (body.isNotBlank()) {
                    SelectionContainer {
                        Text(body, style = CampusTheme.textStyles.body, color = cs.onSurface)
                    }
                } else {
                    Text(
                        "这条通知没有可显示的正文内容，可前往教务平台查看原文。",
                        style = CampusTheme.textStyles.subhead,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
        if (n.truncated) Banner("当前仅显示可预览的正文，请查看校方原文。", BannerKind.WARNING)
        if (n.url.isNotBlank()) {
            CampusListSection(footer = "如正文不完整，可打开教务平台原文") {
                CampusListRow(
                    title = "查看原文",
                    subtitle = n.url.take(64),
                    chevron = true,
                    onClick = { onOpenWeb(n.url, "通知详情") },
                )
            }
        }
        JwBottomSpacer()
    }
}
