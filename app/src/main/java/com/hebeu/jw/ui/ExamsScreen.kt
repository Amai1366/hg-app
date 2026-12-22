package com.hebeu.jw.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.model.ExamItem
import com.hebeu.jw.data.parse.FIELD_LABELS
import com.hebeu.jw.data.parse.isInternalKey
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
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
import com.hebeu.jw.ui.kit.CampusListIconTile
import com.hebeu.jw.ui.kit.CampusListLeadingStyle
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

@Composable
fun ExamsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val state by vm.exams.collectAsStateWithLifecycle()
    var now by remember { mutableStateOf(java.time.LocalDateTime.now(com.hebeu.jw.data.model.SCHOOL_ZONE)) }
    VisibleRefresh {
        now = java.time.LocalDateTime.now(com.hebeu.jw.data.model.SCHOOL_ZONE)
        vm.ensureExamsLoaded(it)
    }
    var detail by remember { mutableStateOf<ExamItem?>(null) }

    val cs = CampusTheme.colorScheme
    CampusCompactTitleScaffold(
        title = "考试安排",
        subtitle = formatUpdated(state.updatedAt, state.fromCache).ifEmpty { null },
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            IconButton(onClick = { vm.loadExams(true) }) {
                CampusIcon("rotate-cw", contentDescription = "刷新")
            }
        },
        onRefresh = { vm.loadExams(true) },
    ) {
        state.warning?.let { Banner(it, BannerKind.WARNING) }
        when {
            state.loading && state.exams.isEmpty() -> LoadingView("正在加载考试安排…")
            state.error != null && state.exams.isEmpty() -> ErrorView(state.error ?: "加载失败", onRetry = { vm.loadExams(true) })
            state.exams.isEmpty() -> EmptyOrFailedView("本学期未显示考试安排", onRetry = { vm.loadExams(true) })
            else -> {
                // 最近一场考试倒计时
                val next = state.exams.firstOrNull { !it.isPast(now) }
                if (next != null) {
                    val days = daysUntil(next.date)
                    CampusListCard {
                        Row(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(44.dp).clip(CampusTheme.shapes.medium).background(cs.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                CampusIcon("clock", tint = cs.onPrimaryContainer, size = 22.dp, contentDescription = null)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    when {
                                        days == null -> "最近考试"
                                        days == 0L -> "今天有考试"
                                        days == 1L -> "明天有考试"
                                        days > 0 -> "距离最近考试还有 $days 天"
                                        else -> "最近考试"
                                    },
                                    style = CampusTheme.textStyles.body,
                                    color = cs.onSurface,
                                )
                                val dateTime = listOfNotNull(
                                    next.date.takeIf { it.length >= 10 }?.let { monthDay(it) },
                                    next.startTime.takeIf { it.isNotEmpty() },
                                ).joinToString(" ")
                                Text(
                                    listOfNotNull(next.courseName, dateTime.ifEmpty { null }).joinToString(" · "),
                                    style = CampusTheme.textStyles.footnote,
                                    color = cs.onSurfaceVariant,
                                )
                                val nextPlace = listOfNotNull(
                                    next.room.takeIf { it.isNotEmpty() }?.let { "考场 $it" },
                                    next.seat.takeIf { it.isNotEmpty() }?.let { "座位 $it" },
                                ).joinToString(" · ")
                                if (nextPlace.isNotEmpty()) {
                                    Text(
                                        nextPlace,
                                        style = CampusTheme.textStyles.footnote,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                CampusListSection(
                    header = "${state.term?.title ?: "当前学期"} · 共 ${state.exams.size} 场",
                    footer = "数据来自教务平台，具体安排以学校通知为准",
                ) {
                    state.exams.forEach { e ->
                        val hasDate = e.date.length >= 10
                        val month = if (hasDate) e.date.substring(5, 7).toIntOrNull()?.toString() else null
                        val day = if (hasDate) e.date.substring(8, 10).toIntOrNull()?.toString() else null
                        // 时间、考场、座位分开排版：日期在左侧日期块，开考时间在右侧；缺考场 / 座位时明确写「待定」
                        val place = e.room.ifEmpty { "考场待定" } + " · 座位 " + e.seat.ifEmpty { "待定" }
                        CampusListRow(
                            title = e.courseName,
                            subtitle = place,
                            value = e.startTime.ifEmpty { "待定" },
                            leadingStyle = CampusListLeadingStyle.Tile,
                            // 默认 leading 槽位只有 28dp，会把「1/12」裁成「1/1」；这里显式给 48dp
                            leadingSize = 48.dp,
                            leading = {
                                // 48dp 日期块：两位月份 + 两位日期（如 1/12）在大字体下也完整不裁切
                                CampusListIconTile(
                                    containerColor = cs.primaryContainer,
                                    contentColor = cs.onPrimaryContainer,
                                    size = 48.dp,
                                ) {
                                    if (month != null && day != null) {
                                        Text(
                                            "$month/$day",
                                            style = CampusTheme.textStyles.footnote.copy(fontWeight = FontWeight.Bold),
                                            color = cs.onPrimaryContainer,
                                            maxLines = 1,
                                        )
                                    } else {
                                        CampusIcon("calendar-days", size = 16.dp)
                                    }
                                }
                            },
                            chevron = true,
                            onClick = { detail = e },
                        )
                    }
                }
            }
        }
        JwBottomSpacer()
    }

    detail?.let { e ->
        CampusSheet(onDismiss = { detail = null }) {
            CampusSheetHeader(title = e.courseName)
            CampusSheetContent {
                CampusListSection {
                    DetailRow("考试时间", e.time.ifEmpty { "—" })
                    DetailRow("结束时间", e.endTime.ifEmpty { "待公布" })
                    DetailRow("考场", e.room.ifEmpty { "—" })
                    DetailRow("座位号", e.seat.ifEmpty { "—" })
                    DetailRow("考试名称", e.examName.ifEmpty { "—" })
                    DetailRow("校区", e.campus.ifEmpty { "—" })
                    DetailRow("课程代码", e.courseCode.ifEmpty { "—" })
                }
                val shown = setOf("考试时间", "考场", "座位号", "考试名称", "校区", "课程代码", "课程名称")
                val extra = e.raw.entries
                    .filter { !isInternalKey(it.key) }
                    .map { (k, v) -> (FIELD_LABELS[k] ?: k) to v }
                    .filter { it.first !in shown && it.second.length <= 60 }
                    .distinctBy { it.first }
                    .take(10)
                if (extra.isNotEmpty()) {
                    CampusListSection(header = "更多字段") {
                        extra.forEach { (k, v) -> DetailRow(k, v) }
                    }
                }
            }
        }
    }
}
