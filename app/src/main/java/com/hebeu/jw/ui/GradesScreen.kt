package com.hebeu.jw.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.model.GradeItem
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.parse.FIELD_LABELS
import com.hebeu.jw.data.parse.computeStats
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.CampusGlass
import com.hebeu.jw.ui.components.DetailRow
import com.hebeu.jw.ui.components.EmptyOrFailedView
import com.hebeu.jw.ui.components.ErrorView
import com.hebeu.jw.ui.components.LoadingView
import com.hebeu.jw.ui.components.JwRollingText
import com.hebeu.jw.ui.components.formatUpdated
import com.hebeu.jw.ui.theme.tabular
import java.util.Locale
import androidx.compose.material3.IconButton
import com.hebeu.jw.ui.kit.CampusSheet
import com.hebeu.jw.ui.kit.CampusSheetContent
import com.hebeu.jw.ui.kit.CampusSheetHeader
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusDefaults
import com.hebeu.jw.ui.kit.CampusTheme

@Composable
fun GradesScreen(vm: MainViewModel, onBack: (() -> Unit)? = null) {
    val state by vm.grades.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    VisibleRefresh {
        vm.ensureGradesLoaded(it)
        vm.loadProgress(it)
    }
    var detail by remember { mutableStateOf<GradeItem?>(null) }
    var showProjection by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

    val cs = CampusTheme.colorScheme
    val terms = remember(state.grades) {
        state.grades.groupBy { it.termKey }
            .map { (key, list) -> key to (list.firstOrNull()?.termLabel ?: key) }
            .sortedByDescending { it.first }
    }
    val filtered = remember(state.grades, state.selectedTerm) {
        val base = if (state.selectedTerm == null) state.grades else state.grades.filter { it.termKey == state.selectedTerm }
        base.sortedWith(compareByDescending<GradeItem> { it.termKey }.thenBy { it.order })
    }
    val stats = remember(filtered) { computeStats(filtered) }
    val period = terms.firstOrNull { it.first == state.selectedTerm }?.second?.let(::shortTerm) ?: "全部学期"
    val updated = formatUpdated(state.updatedAt, state.fromCache)
    // 门数已在列表标题展示，副标题只保留更新时间，避免重复占位
    val subtitle = updated.ifEmpty { null }

    CampusCompactTitleScaffold(
        title = "成绩",
        subtitle = subtitle,
        navigationIcon = { if (onBack != null) CampusBackButton(onClick = onBack) },
        actions = {
            IconButton(onClick = { vm.loadGrades(true); vm.loadProgress(true) }) {
                CampusIcon("rotate-cw", contentDescription = "刷新成绩")
            }
        },
        onRefresh = { vm.loadGrades(true); vm.loadProgress(true) },
    ) {
        state.warning?.let { Banner(it, BannerKind.WARNING) }

        when {
            state.loading && state.grades.isEmpty() -> LoadingView("正在加载成绩…")
            state.error != null && state.grades.isEmpty() -> ErrorView(state.error ?: "加载失败", onRetry = { vm.loadGrades(true) })
            state.grades.isEmpty() -> EmptyOrFailedView("未显示成绩记录", onRetry = { vm.loadGrades(true) })
            else -> {
                // 学期筛选胶囊：选中项平滑变色，切换后自动滚到可见位置
                val chipState = rememberLazyListState()
                LaunchedEffect(state.selectedTerm, terms) {
                    val index = if (state.selectedTerm == null) 0 else terms.indexOfFirst { it.first == state.selectedTerm } + 1
                    if (index >= 0) chipState.animateScrollToItem(index)
                }
                LazyRow(
                    state = chipState,
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 2.dp),
                ) {
                    item { TermChip("全部", state.selectedTerm == null) { vm.selectGradeTerm(null) } }
                    items(terms, key = { it.first }) { (key, label) ->
                        TermChip(shortTerm(label), state.selectedTerm == key) { vm.selectGradeTerm(key) }
                    }
                }

                CampusGlass {
                    Column(Modifier.fillMaxWidth().padding(20.dp)) {
                        Text(
                            if (vm.isDemo()) "演示累计平均绩点" else "学校官方累计平均绩点",
                            style = CampusTheme.textStyles.subhead, color = cs.onSurfaceVariant,
                        )
                        JwRollingText(
                            text = progress.data?.gpa?.toString() ?: "—",
                            style = CampusTheme.textStyles.largeTitle.copy(
                                fontSize = 44.sp, lineHeight = 52.sp, fontWeight = FontWeight.Bold,
                            ).tabular(),
                        )
                        val gpaStatus = when {
                            progress.loading -> "正在获取学校官方值…"
                            progress.error != null -> "官方绩点暂时无法获取"
                            progress.data?.gpa == null -> "学校未返回官方绩点"
                            vm.isDemo() -> "演示数据"
                            progress.fromCache || progress.warning != null -> "学校官方缓存 · ${formatUpdated(progress.updatedAt, true)}"
                            else -> "来源：教务学业情况"
                        }
                        Text(gpaStatus, style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                        if (state.selectedTerm != null) {
                            Text("官方绩点为累计值；下方统计仅为当前筛选：$period。",
                                style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                        }
                        if (stats.weightedCount < stats.scoredCount) {
                            Text("无有效学分的成绩不参与加权均分。均分纳入 ${stats.weightedCount}/${stats.scoredCount} 门。",
                                style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth()) {
                            GradeStatCell("加权均分", stats.weightedAvg?.let { String.format(Locale.CHINA, "%.1f", it) } ?: "—",
                                Modifier.weight(1f))
                            GradeStatCell("已获学分", formatNum(stats.passedCredits), Modifier.weight(1f))
                            GradeStatCell("不及格", stats.failCount.toString(), Modifier.weight(1f),
                                if (stats.failCount > 0) cs.error else cs.onSurface)
                        }
                    }
                }

                CampusListSection {
                    CampusListRow("学期趋势与目标试算", subtitle = "查看各学期均分，估算后续课程所需分数", chevron = true,
                        onClick = { showProjection = true })
                }

                // 成绩分组列表
                filtered.groupBy { it.termKey }.values.forEach { group ->
                    val termLabel = if (state.selectedTerm == null) shortTerm(group.first().termLabel) else "成绩明细"
                    CampusListSection(header = "$termLabel  ·  ${group.size} 门") {
                        group.forEach { g ->
                            CampusListRow(
                                title = g.courseName,
                                subtitle = buildList {
                                    g.credit?.let { add("${formatNum(it)} 学分") }
                                    g.gpa?.takeIf { g.passed || g.failed }?.let { add("绩点 ${formatNum(it)}") }
                                    if (g.nature.isNotEmpty()) add(g.nature)
                                }.joinToString(" · "),
                                value = g.score.ifEmpty { "—" },
                                destructive = g.failed,
                                chevron = true,
                                onClick = { detail = g },
                            )
                        }
                    }
                }
            }
        }
        // 底部留白：最后一条成绩能完整滚出悬浮底栏
        JwBottomSpacer()
    }

    if (showProjection && state.grades.isNotEmpty()) AcademicProjectionSheet(state.grades) { showProjection = false }
    detail?.let { g ->
        CampusSheet(onDismiss = { detail = null }) {
            CampusSheetHeader(title = g.courseName)
            CampusSheetContent {
                CampusListSection {
                    DetailRow("成绩", g.score.ifEmpty { "—" })
                    DetailRow("绩点", g.gpa?.takeIf { g.passed || g.failed }?.let { formatNum(it) } ?: "—")
                    DetailRow("学分", g.credit?.let { formatNum(it) } ?: "—")
                    DetailRow("课程性质", g.nature.ifEmpty { "—" })
                    DetailRow("开课学期", g.termLabel.ifEmpty { "—" })
                    DetailRow("考核方式", g.examType.ifEmpty { "—" })
                    DetailRow("总学时", g.hours.ifEmpty { "—" })
                    DetailRow("课程代码", g.courseCode.ifEmpty { "—" })
                    if (g.teacher.isNotBlank()) DetailRow("教师", g.teacher)
                }
                val shownLabels = setOf("成绩", "绩点", "学分", "课程性质", "开课学期", "考核方式", "总学时", "课程代码", "课程名称", "教师", "teacher")
                val extra = g.raw.entries
                    .filter { !com.hebeu.jw.data.parse.isInternalKey(it.key) }
                    .map { (k, v) -> (FIELD_LABELS[k] ?: k) to v }
                    .filter { it.first !in shownLabels && it.second.length <= 60 }
                    .distinctBy { it.first }
                    .take(12)
                if (extra.isNotEmpty()) {
                    CampusListSection(header = "更多字段") {
                        extra.forEach { (k, v) -> DetailRow(k, v) }
                    }
                }
            }
        }
    }
}

@Composable
private fun GradeStatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: androidx.compose.ui.graphics.Color = CampusTheme.colorScheme.onSurface,
) {
    Column(modifier) {
        Text(value, style = CampusTheme.textStyles.navTitle, color = valueColor, maxLines = 1)
        Text(label, style = CampusTheme.textStyles.footnote, color = CampusTheme.colorScheme.onSurfaceVariant)
    }
}

/** 学期筛选胶囊：视觉保持紧凑，热区不小于 48dp 高、48dp 宽；选中态平滑过渡。 */
@Composable
private fun TermChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = CampusTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) cs.primary else CampusDefaults.fill(),
        animationSpec = tween(220),
        label = "term-chip-bg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) cs.onPrimary else cs.onSurfaceVariant,
        animationSpec = tween(220),
        label = "term-chip-fg",
    )
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(CampusTheme.shapes.full)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = CampusTheme.textStyles.footnote,
            color = fg,
            maxLines = 1,
            modifier = Modifier
                .clip(CampusTheme.shapes.full)
                .background(bg)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

private fun shortTerm(label: String): String =
    Term.fromLabel(label)?.shortTitle ?: label.ifBlank { "未标注学期" }

fun formatNum(v: Double): String {
    return if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else String.format(Locale.CHINA, "%.1f", v)
}
