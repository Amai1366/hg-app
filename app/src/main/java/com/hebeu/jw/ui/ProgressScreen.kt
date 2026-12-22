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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.model.ProgressCategory
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.ErrorView
import com.hebeu.jw.ui.components.LoadingView
import com.hebeu.jw.ui.components.formatUpdated
import androidx.compose.material3.IconButton
import com.hebeu.jw.ui.kit.CampusSheet
import com.hebeu.jw.ui.kit.CampusSheetContent
import com.hebeu.jw.ui.kit.CampusSheetHeader
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListCard
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

private const val PROGRESS_WEB_PATH = "/xsxy/xsxyqk_cxXsxyqkIndex.html?gnmkdm=N105515&layout=default"

/** 学业情况：原生展示 GPA、课程通过统计与学分要求（解析自教务 N105515 页面）。 */
@Composable
fun ProgressScreen(vm: MainViewModel, onBack: () -> Unit, onOpenWeb: (String, String) -> Unit) {
    val state by vm.progress.collectAsStateWithLifecycle()
    VisibleRefresh { vm.loadProgress(it) }

    var detailCat by remember { mutableStateOf<ProgressCategory?>(null) }

    val cs = CampusTheme.colorScheme
    val data = state.data

    CampusCompactTitleScaffold(
        title = "学业情况",
        subtitle = formatUpdated(state.updatedAt, state.fromCache).ifEmpty { null },
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            IconButton(onClick = { vm.loadProgress(true) }) {
                CampusIcon("rotate-cw", contentDescription = "刷新")
            }
        },
        onRefresh = { vm.loadProgress(true) },
    ) {
        state.warning?.let { Banner(it, BannerKind.WARNING) }
        when {
            state.loading && data == null -> LoadingView("正在加载学业情况…")
            state.error != null && data == null -> ErrorView(state.error ?: "加载失败", onRetry = { vm.loadProgress(true) })
            data == null -> LoadingView("正在加载学业情况…")
            else -> {
                // GPA 主卡
                CampusListCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(if (vm.isDemo()) "演示平均学分绩点" else "学校官方平均学分绩点", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            data.gpa?.toString() ?: "—",
                            style = CampusTheme.textStyles.largeTitle,
                            color = cs.primary,
                        )
                        if (data.gpa == null) {
                            Text("学校未返回官方绩点", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                        }
                        if (data.program.isNotEmpty()) {
                            Spacer(Modifier.height(4.dp))
                            Text(data.program, style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                // 课程通过统计
                data.counts?.let { c ->
                    CampusListSection(
                        header = "课程通过情况",
                        footer = "计划总课程 ${c.plannedTotal} 门；计划外课程：通过 ${c.outsidePassed} 门，未通过 ${c.outsideFailed} 门",
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CountCell("已通过", c.passed, Modifier.weight(1f), cs.primary)
                            CountCell("未通过", c.failed, Modifier.weight(1f), if (c.failed > 0) cs.error else cs.onSurface)
                            CountCell("未修", c.notTaken, Modifier.weight(1f), cs.onSurface)
                            CountCell("在读", c.studying, Modifier.weight(1f), cs.onSurface)
                        }
                    }
                }

                // 学分要求
                if (data.categories.isNotEmpty()) {
                    CampusListSection(
                        header = "学分要求 · ${data.categories.size} 项",
                        footer = "来自培养方案学分要求；点开有课程的类别可查看课程明细",
                    ) {
                        data.categories.forEach { cat ->
                            val earnedText = cat.earned?.let { formatNum(it) } ?: "—"
                            val gap = cat.remaining
                            val gapText = when {
                                cat.earned == null -> ""
                                gap != null && gap > 0 -> " · 还差 ${formatNum(gap)} 学分"
                                else -> " · 已满足"
                            }
                            CampusListRow(
                                title = cat.title,
                                subtitle = "已修 $earnedText / 要求 ${formatNum(cat.required)} 学分$gapText",
                                value = if (cat.courses.isNotEmpty()) "${cat.courses.size} 门" else null,
                                chevron = cat.courses.isNotEmpty(),
                                onClick = if (cat.courses.isNotEmpty()) ({ detailCat = cat }) else null,
                            )
                        }
                    }
                }
            }
        }

        CampusListSection(footer = "学业情况为教务平台统计口径，仅供参考") {
            CampusListRow(
                title = "网页版学业情况",
                subtitle = "在教务平台原页面查看",
                chevron = true,
                onClick = { onOpenWeb(PROGRESS_WEB_PATH, "学业情况") },
            )
        }
        JwBottomSpacer()
    }

    detailCat?.let { cat ->
        CampusSheet(onDismiss = { detailCat = null }) {
            CampusSheetHeader(title = cat.title)
            CampusSheetContent {
                CampusListSection(
                    header = "要求 ${formatNum(cat.required)} 学分 · 已修 ${cat.earned?.let { formatNum(it) } ?: "—"} 学分",
                ) {
                    cat.courses.forEach { c ->
                        CampusListRow(
                            title = c.title,
                            subtitle = listOfNotNull(
                                c.credits.takeIf { it.isNotEmpty() }?.let { "$it 学分" },
                                c.nature.takeIf { it.isNotEmpty() },
                                c.point.takeIf { it.isNotEmpty() }?.let { "绩点 $it" },
                                c.term.takeIf { it.isNotEmpty() },
                            ).joinToString(" · "),
                            value = c.score.takeIf { it.isNotEmpty() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CountCell(label: String, value: Int, modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$value", style = CampusTheme.textStyles.titleLarge, color = color, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(label, style = CampusTheme.textStyles.footnote, color = CampusTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}
