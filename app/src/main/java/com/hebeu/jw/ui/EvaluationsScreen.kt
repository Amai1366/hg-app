package com.hebeu.jw.ui

import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.model.EvaluationItem
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.DetailRow
import com.hebeu.jw.ui.components.EmptyOrFailedView
import com.hebeu.jw.ui.components.ErrorView
import com.hebeu.jw.ui.components.LoadingView
import com.hebeu.jw.ui.components.formatUpdated
import androidx.compose.material3.IconButton
import com.hebeu.jw.ui.kit.CampusSheet
import com.hebeu.jw.ui.kit.CampusSheetContent
import com.hebeu.jw.ui.kit.CampusSheetHeader
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListButton
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

private const val EVALUATION_WEB_PATH = "/xspjgl/xspj_cxXspjIndex.html?gnmkdm=N401605"

/** 教学评价：原生展示评教任务与完成状态（N401605），评教提交在网页版完成。 */
@Composable
fun EvaluationsScreen(vm: MainViewModel, onBack: () -> Unit, onOpenWeb: (String, String) -> Unit) {
    val state by vm.evaluations.collectAsStateWithLifecycle()
    VisibleRefresh { vm.loadEvaluations(it) }

    var detail by remember { mutableStateOf<EvaluationItem?>(null) }

    val cs = CampusTheme.colorScheme
    val items = state.data
    val done = items.count { it.done }
    val todo = items.size - done

    CampusCompactTitleScaffold(
        title = "教学评价",
        subtitle = formatUpdated(state.updatedAt, state.fromCache).ifEmpty { null },
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            IconButton(onClick = { vm.loadEvaluations(true) }) {
                CampusIcon("rotate-cw", contentDescription = "刷新")
            }
        },
        onRefresh = { vm.loadEvaluations(true) },
    ) {
        state.warning?.let { Banner(it, BannerKind.WARNING) }
        when {
            state.loading && items.isEmpty() -> LoadingView("正在加载教学评价…")
            state.error != null && items.isEmpty() -> ErrorView(state.error ?: "加载失败", onRetry = { vm.loadEvaluations(true) })
            items.isEmpty() -> EmptyOrFailedView("暂无评教任务", onRetry = { vm.loadEvaluations(true) })
            else -> {
                CampusListSection(header = "评教进度") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EvalCountCell("待评", todo, Modifier.weight(1f), if (todo > 0) cs.tertiary else cs.onSurface)
                        EvalCountCell("已评", done, Modifier.weight(1f), cs.primary)
                        EvalCountCell("全部", items.size, Modifier.weight(1f), cs.onSurface)
                    }
                }
                CampusListSection(
                    header = "评教任务 · ${items.size} 门",
                    footer = "数据来自教务平台教学评价；评教提交请在网页版完成",
                ) {
                    items.forEach { e ->
                        val sub = listOfNotNull(
                            e.teacher.takeIf { it.isNotEmpty() }?.let { t -> listOfNotNull(t, e.teacherTitle.takeIf { it.isNotEmpty() }).joinToString(" ") },
                            e.className.takeIf { it.isNotEmpty() },
                            e.college.takeIf { it.isNotEmpty() },
                        ).joinToString(" · ")
                        CampusListRow(
                            title = e.courseName,
                            subtitle = sub.ifEmpty { null },
                            value = e.status.ifEmpty { if (e.done) "已评" else "未评" },
                            chevron = true,
                            onClick = { detail = e },
                        )
                    }
                }
            }
        }

        CampusListSection(footer = "评教结果关系到成绩查询与选课，请按时完成") {
            CampusListRow(
                title = "去评教（网页版）",
                subtitle = "打开教务平台教学评价页面",
                chevron = true,
                onClick = { onOpenWeb(EVALUATION_WEB_PATH, "教学评价") },
            )
        }
        JwBottomSpacer()
    }

    detail?.let { e ->
        CampusSheet(onDismiss = { detail = null }) {
            CampusSheetHeader(title = e.courseName)
            CampusSheetContent {
                CampusListSection {
                    DetailRow("课程名称", e.courseName)
                    if (e.className.isNotEmpty()) DetailRow("教学班", e.className)
                    if (e.teacher.isNotEmpty()) DetailRow("教师", listOfNotNull(e.teacher, e.teacherTitle.takeIf { it.isNotEmpty() }).joinToString(" "))
                    if (e.college.isNotEmpty()) DetailRow("开课学院", e.college)
                    if (e.termLabel.isNotEmpty()) DetailRow("学期", e.termLabel)
                    DetailRow("评价状态", e.status.ifEmpty { if (e.done) "已评" else "未评" })
                }
                CampusListSection {
                    CampusListButton("去评教（网页版）", onClick = {
                        detail = null
                        onOpenWeb(EVALUATION_WEB_PATH, "教学评价")
                    })
                }
            }
        }
    }
}

@Composable
private fun EvalCountCell(label: String, value: Int, modifier: Modifier = Modifier, color: Color) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$value", style = CampusTheme.textStyles.titleLarge, color = color, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(label, style = CampusTheme.textStyles.footnote, color = CampusTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}
