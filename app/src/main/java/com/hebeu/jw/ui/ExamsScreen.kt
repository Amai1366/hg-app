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
import com.hebeu.jw.todo.ExamMatch
import com.hebeu.jw.todo.ExamReminderRules
import com.hebeu.jw.todo.formatTodoDateTime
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
                ExamAlertOptions(e, vm)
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

internal fun examStartMillis(item: ExamItem): Long? = runCatching {
    java.time.LocalDate.parse(item.date).atTime(java.time.LocalTime.parse(item.startTime))
        .atZone(com.hebeu.jw.data.model.SCHOOL_ZONE).toInstant().toEpochMilli()
}.getOrNull()

@Composable
internal fun ExamAlertOptions(item: ExamItem, vm: MainViewModel) {
    val due = examStartMillis(item) ?: return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tasks by vm.todos.collectAsStateWithLifecycle()
    val state by vm.exams.collectAsStateWithLifecycle()
    val feed by vm.changes.collectAsStateWithLifecycle()
    val term = state.term?.key ?: return
    val link = ExamReminderRules.link(term,item) ?: return
    val match = ExamReminderRules.match(term,item,state.exams,tasks,feed.events)
    val reliable = !state.fromCache && state.error==null && state.warning==null && !state.loading && !state.refreshing
    fun feedback(ok: Boolean) {
        android.widget.Toast.makeText(ctx,if(ok) "已保存，请在待办中查看" else "数据已变化，请刷新并重新核对",android.widget.Toast.LENGTH_SHORT).show()
    }
    val now = System.currentTimeMillis()
    if (due <= now) return
    var system by remember(item) { mutableStateOf(false) }
    var lead by remember(item) { mutableStateOf(0) }
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        system = it && com.hebeu.jw.todo.CourseTaskAlarms.canNotify(ctx)
    }
    CampusListSection(header = "考试提醒", footer = "教务变更不会自动改动个人待办。系统通知使用非精确定时，可能延迟。") {
        if (!reliable) {
            CampusListRow("请刷新考试安排后核对提醒",subtitle="只按本学期最新读取结果添加或更新，不改动现有待办。")
        } else if (match == ExamMatch.Ambiguous) {
            CampusListRow("场次或旧提醒无法唯一匹配",subtitle="请到作业待办核对；不自动替换，也不重复添加。")
        } else if (match is ExamMatch.Found) {
            val old = match.task
            val changed = ExamReminderRules.changed(old,link)
            if (changed || old.examLink == null) {
                CampusListRow("原本地提醒",subtitle=listOfNotNull(old.dueAt?.let { formatTodoDateTime(it) },old.note.takeIf { it.isNotBlank() }).joinToString(" · "))
                CampusListRow("当前教务安排",subtitle=listOf(formatTodoDateTime(due),item.room.ifBlank { "考场待定" },item.seat.ifBlank { "座位待定" }).joinToString(" · "))
                CampusListRow("保留原提醒设置",subtitle="保留同一条待办及提前量、系统通知开关。旧版提醒的考试说明将换为本次教务信息。")
                if(old.systemReminder && old.remindMinutes?.let { due-it*60000L<=now }==true)
                    CampusListRow("原提前时间已过，更新后系统可能立即通知。")
                com.hebeu.jw.ui.kit.CampusListButton(if(changed) "确认更新原考试提醒" else "确认关联原提醒",
                    { feedback(vm.saveExamReminder(term,item,old,0,false)) })
            } else CampusListRow("已关联这场考试",subtitle="保留原提醒，可在作业待办中调整。")
        } else {
            val choices = listOf(10080 to "一周",1440 to "一天",120 to "两小时",30 to "半小时").filter { due-it.first*60000L > now }
            if (choices.isEmpty()) CampusListRow("距开考不足半小时，请留意时间")
            else {
                choices.forEach { (minutes,label) ->
                    CampusListRow("提前$label",value = if (lead == minutes) "已选" else null,onClick = { lead = minutes })
                }
                CampusListRow("同时发送系统通知",subtitle = "默认仅在应用内提醒，省电策略可能延迟通知",trailing = {
                    androidx.compose.material3.Switch(system,{ enabled ->
                        when {
                            !enabled -> system = false
                            com.hebeu.jw.todo.CourseTaskAlarms.canNotify(ctx) -> system = true
                            android.os.Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED ->
                                permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            else -> android.widget.Toast.makeText(ctx,"请在提醒中心检查通知渠道",android.widget.Toast.LENGTH_LONG).show()
                        }
                    })
                })
                if (lead > 0) com.hebeu.jw.ui.kit.CampusListButton("确认添加考试提醒", {
                    feedback(vm.saveExamReminder(term,item,null,lead,system))
                })
            }
        }
    }
}
