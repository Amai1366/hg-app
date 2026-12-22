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
import com.hebeu.jw.data.model.SelectedCourse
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
import com.hebeu.jw.ui.kit.CampusListCard
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme
import java.util.Locale

private const val SELECT_WEB_PATH = "/xsxk/xsxk_index.html?gnmkdm=N253512"

/** 我的选课：原生展示教务平台选课结果（N255010），选课 / 退课动作再走网页版。 */
@Composable
fun SelectedCoursesScreen(vm: MainViewModel, onBack: () -> Unit, onOpenWeb: (String, String) -> Unit) {
    val state by vm.selectedCourses.collectAsStateWithLifecycle()
    VisibleRefresh { vm.loadSelectedCourses(it) }

    var detail by remember { mutableStateOf<SelectedCourse?>(null) }

    val cs = CampusTheme.colorScheme
    val items = state.data
    val knownCredits = items.mapNotNull { it.credit.toDoubleOrNull()?.takeIf { n -> n.isFinite() && n >= 0 } }
    val totalCredits = knownCredits.sum()
    val terms = items.map { it.termLabel }.filter { it.isNotEmpty() }.distinct()

    CampusCompactTitleScaffold(
        title = "我的选课",
        subtitle = formatUpdated(state.updatedAt, state.fromCache).ifEmpty { null },
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            IconButton(onClick = { vm.loadSelectedCourses(true) }) {
                CampusIcon("rotate-cw", contentDescription = "刷新")
            }
        },
        onRefresh = { vm.loadSelectedCourses(true) },
    ) {
        state.warning?.let { Banner(it, BannerKind.WARNING) }
        when {
            state.loading && items.isEmpty() -> LoadingView("正在加载选课结果…")
            state.error != null && items.isEmpty() -> ErrorView(state.error ?: "加载失败", onRetry = { vm.loadSelectedCourses(true) })
            items.isEmpty() -> EmptyOrFailedView("暂无选课记录", onRetry = { vm.loadSelectedCourses(true) })
            else -> {
                CampusListCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            when {
                                terms.size > 1 -> "选课记录 · 跨 ${terms.size} 个学期"
                                terms.size == 1 && items.all { it.termLabel.isNotEmpty() } -> terms.first()
                                else -> "选课记录 · 学期待核对"
                            },
                            style = CampusTheme.textStyles.footnote,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("已选 ${items.size} 门", style = CampusTheme.textStyles.navTitle, color = cs.onSurface)
                            Spacer(Modifier.weight(1f))
                            Text(
                                if (knownCredits.isEmpty()) "学分待公布" else (if (knownCredits.size < items.size) "已知 " else "合计 ") + String.format(Locale.CHINA, "%.1f 学分", totalCredits),
                                style = CampusTheme.textStyles.subhead,
                                color = cs.primary,
                            )
                        }
                    }
                }
                CampusListSection(
                    header = "选课结果 · ${items.size} 门",
                    footer = "数据来自教务平台选课查询；选课、退课等操作请在网页版办理",
                ) {
                    items.forEach { c ->
                        val sub = listOfNotNull(
                            c.termLabel.takeIf { terms.size > 1 && it.isNotEmpty() },
                            c.teacher.takeIf { it.isNotEmpty() },
                            c.credit.takeIf { it.isNotEmpty() }?.let { "$it 学分" },
                            c.nature.takeIf { it.isNotEmpty() },
                            c.className.takeIf { it.isNotEmpty() && it != c.name },
                        ).joinToString(" · ").ifEmpty { c.category }
                        CampusListRow(
                            title = c.name,
                            subtitle = sub,
                            value = c.status.takeIf { it.isNotEmpty() },
                            chevron = true,
                            onClick = { detail = c },
                        )
                    }
                }
            }
        }

        CampusListSection(footer = "选课、退课、补选等需要与教务系统交互的操作，请在网页版完成") {
            CampusListRow(
                title = "去选课（网页版）",
                subtitle = "打开教务平台选课页面",
                chevron = true,
                onClick = { onOpenWeb(SELECT_WEB_PATH, "选课") },
            )
        }
        JwBottomSpacer()
    }

    detail?.let { c ->
        CampusSheet(onDismiss = { detail = null }) {
            CampusSheetHeader(title = c.name)
            CampusSheetContent {
                CampusListSection {
                    DetailRow("课程名称", c.name)
                    if (c.code.isNotEmpty()) DetailRow("课程代码", c.code)
                    if (c.className.isNotEmpty()) DetailRow("教学班", c.className)
                    if (c.teacher.isNotEmpty()) DetailRow("教师", c.teacher)
                    if (c.credit.isNotEmpty()) DetailRow("学分", c.credit)
                    if (c.nature.isNotEmpty()) DetailRow("课程性质", c.nature)
                    if (c.category.isNotEmpty()) DetailRow("课程类别", c.category)
                    if (c.kind.isNotEmpty()) DetailRow("课程类型", c.kind)
                    if (c.status.isNotEmpty()) DetailRow("开课状态", c.status)
                    if (c.payStatus.isNotEmpty()) DetailRow("缴费状态", c.payStatus)
                    if (c.selectedAt.isNotEmpty()) DetailRow("选课时间", c.selectedAt)
                    if (c.campus.isNotEmpty()) DetailRow("校区", c.campus)
                    if (c.college.isNotEmpty()) DetailRow("开课学院", c.college)
                    if (c.termLabel.isNotEmpty()) DetailRow("开课学期", c.termLabel)
                }
                CampusListSection {
                    CampusListRow(
                        title = "去选课（网页版）",
                        subtitle = "退课、补选等操作在教务平台完成",
                        chevron = true,
                        onClick = { detail = null; onOpenWeb(SELECT_WEB_PATH, "选课") },
                    )
                }
            }
        }
    }
}
