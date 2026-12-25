package com.hebeu.jw.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.ServiceDirectory
import com.hebeu.jw.data.ServiceEntry
import com.hebeu.jw.data.model.Dest
import com.hebeu.jw.data.model.NoticeItem
import com.hebeu.jw.todo.TodoBucket
import com.hebeu.jw.todo.TodoItem
import com.hebeu.jw.todo.deadlineSummary
import com.hebeu.jw.todo.groupTodos
import com.hebeu.jw.todo.todoDueLabel
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.adaptive.LocalJwLayout
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.JwIconBlock
import com.hebeu.jw.ui.components.JwIconTrack
import com.hebeu.jw.ui.components.JwMetricTile
import com.hebeu.jw.ui.components.JwStatusTag
import com.hebeu.jw.ui.components.JwTagKind
import com.hebeu.jw.ui.components.functionIconName
import com.hebeu.jw.ui.components.jwPressable
import com.hebeu.jw.ui.components.rememberJwTick
import com.hebeu.jw.ui.theme.JwText
import androidx.compose.material3.IconButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusLazyCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

/**
 * 学习：学业中枢。
 * 顶栏只留搜索与圆形「+」；首行三列等宽数据指标微卡；任务行带逾期 / 今天语义标签；
 * 常用教务办理与资料均为直接入口，低频网页集中到已有的服务目录。
 */
@Composable
fun StudyScreen(
    vm: MainViewModel,
    onOpenRoute: (String) -> Unit,
    onOpenNotice: (NoticeItem) -> Unit,
    onOpenEntry: (ServiceEntry) -> Unit,
    onNewTodo: () -> Unit,
    onSearch: () -> Unit,
) {
    val todos by vm.todos.collectAsStateWithLifecycle()
    val exams by vm.exams.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val notices by vm.notices.collectAsStateWithLifecycle()
    val changes by vm.changes.collectAsStateWithLifecycle()
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val tick = rememberJwTick()
    var lastDone by remember { mutableStateOf<TodoItem?>(null) }
    VisibleRefresh {
        nowMs = System.currentTimeMillis()
        vm.loadNotices(it)
        vm.ensureExamsLoaded(it)
        vm.loadProgress(it)
        vm.ensureMenuLoaded()
    }

    val cs = CampusTheme.colorScheme
    val grouped = groupTodos(todos, nowMs)
    val taskRows = grouped
        .filter { it.first != TodoBucket.DONE }
        .sortedBy { if (it.first == TodoBucket.TODAY) -1 else it.first.ordinal }
        .flatMap { (bucket, list) -> list.map { bucket to it } }
        .take(3)
    val undone = todos.count { !it.done }
    val deadlines = deadlineSummary(todos, nowMs)
    val nextExam = exams.exams.firstOrNull { !it.isPast() }
    val latestNotice = notices.data.firstOrNull()
    val gradeAvg = progress.data?.gpa?.toString()
    val examDays = nextExam?.let { daysUntil(it.date) }

    TodoFeedbackFrame(lastDone, { lastDone = null }, { item -> if (todos.any { it.id == item.id && it.done }) vm.toggleTodo(item.id) }) {
    CampusLazyCompactTitleScaffold(
        title = "学习",
        subtitle = if (LocalJwLayout.current.widthDp >= 600f) "学业进度、任务与教务办理" else "任务与成绩",
        actions = {
            IconButton(onClick = onSearch) {
                CampusIcon("search", contentDescription = "搜索")
            }
            IconButton(onClick = onNewTodo) {
                CampusIcon("plus", contentDescription = "新增待办")
            }
        },
        onRefresh = {
            nowMs = System.currentTimeMillis()
            vm.loadNotices(true)
            vm.loadExams(true)
            vm.loadProgress(true)
            vm.ensureMenuLoaded()
        },
    ) {
        notices.warning?.let { item { Banner("通知 · $it", BannerKind.WARNING) } }
        progress.warning?.let { item { Banner("官方绩点 · $it", BannerKind.WARNING) } }

        // 三列等宽数据指标微卡：大数字等宽居中，切换时垂直翻滚
        item(key = "metrics") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                JwMetricTile(
                    label = "作业待办",
                    value = undone.toString(),
                    caption = listOfNotNull(
                        "今 ${deadlines.today}".takeIf { deadlines.today > 0 },
                        "逾期 ${deadlines.overdue}".takeIf { deadlines.overdue > 0 },
                    ).joinToString(" · ").ifEmpty { if (undone == 0) "无待办" else "无今天截止" },
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenRoute("todos") },
                )
                JwMetricTile(
                    label = "考试安排",
                    value = when {
                        examDays == null -> "—"
                        examDays <= 0L -> "今天"
                        else -> "$examDays 天"
                    },
                    caption = nextExam?.let { "下场 " + monthDay(it.date) } ?: when {
                        exams.loading -> "查询中…"
                        exams.error != null || exams.warning != null -> "未能确认"
                        exams.updatedAt == 0L -> "待查询"
                        else -> "暂无考试"
                    },
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenRoute("exams") },
                )
                JwMetricTile(
                    label = if (vm.isDemo()) "演示绩点" else "官方绩点",
                    value = gradeAvg ?: "—",
                    caption = when {
                        progress.loading -> "查询中…"
                        progress.error != null -> "未能获取"
                        gradeAvg == null -> "暂无官方值"
                        vm.isDemo() -> "演示数据"
                        progress.fromCache || progress.warning != null -> "教务缓存"
                        else -> "教务官方累计"
                    },
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenRoute("grades") },
                )
            }
        }

        item(key = "tasks") {
            CampusListSection(
                header = "任务列表",
                footer = if (taskRows.isEmpty()) "没有待处理的作业或待办，点右上角「+」记一条。" else null,
            ) {
                if (taskRows.isEmpty()) {
                    CampusListRow(title = "记作业", subtitle = "新建作业或普通待办", chevron = true, onClick = onNewTodo)
                } else {
                    taskRows.forEach { (bucket, todo) ->
                        TaskRow(
                            todo = todo,
                            bucket = bucket,
                            nowMs = nowMs,
                            onToggle = { tick(); vm.toggleTodo(todo.id); lastDone = todo },
                            onOpen = { onOpenRoute("todos") },
                        )
                    }
                    CampusListRow(title = "查看全部待办", value = "${todos.size} 项", chevron = true, onClick = { onOpenRoute("todos") })
                }
            }
        }

        item(key = "changes") {
            CampusListSection {
                CampusListRow(title = "学习复盘", subtitle = "今天和本周的完成情况、接下来的截止项",
                    chevron = true, onClick = { onOpenRoute("study_review") })
                CampusListRow(title = "教务变化", subtitle = "查看成功同步前后的差异",
                    value = changes.unreadCount.takeIf { it > 0 }?.let { "$it 条未读" },
                    chevron = true, onClick = { onOpenRoute("changes") })
            }
        }

        item(key = "notices") {
            CampusListSection(header = "教务通知") {
                if (latestNotice != null) {
                    CampusListRow(
                        title = latestNotice.title,
                        subtitle = noticeTime(latestNotice.date),
                        chevron = true,
                        onClick = { onOpenNotice(latestNotice) },
                    )
                } else {
                    CampusListRow(
                        title = when {
                            notices.loading -> "正在加载通知…"
                            notices.error != null || notices.warning != null -> "通知未能核对，点此重试"
                            notices.updatedAt == 0L -> "通知待查询，点此查询"
                            else -> "暂无教务通知"
                        },
                        chevron = !notices.loading,
                        onClick = { vm.loadNotices(true) },
                    )
                }
                CampusListRow(title = "全部通知", value = "${notices.data.size} 条", chevron = true, onClick = { onOpenRoute("notices") })
            }
        }

        item(key = "data") {
            CampusListSection(header = "学业资料") {
                ServiceDirectory.STUDY_RESOURCE_IDS.mapNotNull { ServiceDirectory.byId(it) }.forEach { entry ->
                    EntryRow(entry, onOpen = onOpenEntry)
                }
            }
        }

        item(key = "office") {
            CampusListSection(header = "教务办理") {
                ServiceDirectory.STUDY_OFFICE_IDS.mapNotNull { ServiceDirectory.byId(it) }.forEach { entry ->
                    EntryRow(entry, onOpen = onOpenEntry)
                }
            }
        }

        item(key = "all-study-services") {
            CampusListSection {
                CampusListRow(
                    title = "全部教务功能",
                    subtitle = "查找考试报名、学籍办理等其他校方服务",
                    chevron = true,
                    onClick = onSearch,
                )
            }
        }

        exams.error?.let { if (exams.exams.isEmpty()) item { Banner("考试 · $it", BannerKind.WARNING) } }
        item { JwBottomSpacer() }
    }
    }
}

/** 任务行：勾选即完成；右侧给逾期 / 今天 / 明天语义标签，一眼分出优先级。 */
@Composable
private fun TaskRow(todo: TodoItem, bucket: TodoBucket, nowMs: Long, onToggle: () -> Unit, onOpen: () -> Unit) {
    val cs = CampusTheme.colorScheme
    val due = todoDueLabel(todo, nowMs)
    val (tag, kind) = when {
        bucket == TodoBucket.OVERDUE -> "已逾期" to JwTagKind.DANGER
        bucket == TodoBucket.TODAY -> "今天" to JwTagKind.WARNING
        due.startsWith("明天") -> "明天" to JwTagKind.ACCENT
        else -> null to JwTagKind.NEUTRAL
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .jwPressable(onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = false, onCheckedChange = { onToggle() })
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(todo.title, style = JwText.bodyStrong(), color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(todoDueLabel(todo, nowMs), todo.courseName).filter { it.isNotBlank() }.joinToString(" · "),
                style = JwText.meta(), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (tag != null) {
            Spacer(Modifier.width(8.dp))
            JwStatusTag(tag, kind)
        }
    }
}

@Composable
internal fun EntryRow(entry: ServiceEntry, onOpen: (ServiceEntry) -> Unit, value: String? = null, showPage: Boolean = false) {
    val tag = value ?: when {
        entry.isWeb() -> "网页"
        entry.availability != com.hebeu.jw.data.ServiceAvailability.AVAILABLE -> entry.availability.label
        else -> null
    }
    val subtitle = listOfNotNull(entry.page.label.takeIf { showPage }, entry.subtitle.takeIf { it.isNotBlank() }).joinToString(" · ")
    CampusListRow(
        title = entry.title,
        subtitle = subtitle.ifEmpty { null },
        value = tag,
        leadingStyle = com.hebeu.jw.ui.kit.CampusListLeadingStyle.Tile,
        leading = { JwIconBlock(functionIconName(entry.iconKey), JwIconTrack.NEUTRAL, size = 30.dp, iconSize = 17.dp) },
        chevron = true,
        onClick = { onOpen(entry) },
    )
}

private fun ServiceEntry.isWeb(): Boolean = dest is Dest.Web || dest is Dest.ListQuery
