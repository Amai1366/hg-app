package com.hebeu.jw.ui

import android.app.DatePickerDialog
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.hebeu.jw.todo.CourseTaskAlarms
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.todo.CourseTaskCalendar
import com.hebeu.jw.todo.LessonLink
import com.hebeu.jw.todo.formatTodoDateTime
import com.hebeu.jw.todo.inAppReminderActive
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.hebeu.jw.todo.TodoBucket
import com.hebeu.jw.todo.TodoItem
import com.hebeu.jw.todo.groupTodos
import com.hebeu.jw.todo.todoDueDateTime
import com.hebeu.jw.todo.todoDueLabel
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.components.EmptyView
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.components.SelectChip
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import androidx.compose.material3.IconButton
import androidx.compose.material3.Checkbox
import com.hebeu.jw.ui.kit.CampusSegmentedControl
import com.hebeu.jw.ui.kit.CampusTextField
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusBackButton
import com.hebeu.jw.ui.kit.CampusLazyCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusTheme

/** 作业待办列表：按 已逾期 / 今天 / 近期 / 无日期 / 已完成 分组，勾选立即完成并可撤销。 */
@Composable
fun TodosScreen(
    vm: MainViewModel,
    startNew: Boolean = false,
    closeAfterSave: Boolean = false,
    onBack: () -> Unit,
) {
    val todos by vm.todos.collectAsStateWithLifecycle()
    val prefill by vm.todoPrefill.collectAsStateWithLifecycle()
    val homework by vm.todoPrefillHomework.collectAsStateWithLifecycle()
    val selectedLesson by vm.todoLesson.collectAsStateWithLifecycle()
    val todoToOpen by vm.todoToOpen.collectAsStateWithLifecycle()
    val timetable by vm.timetable.collectAsStateWithLifecycle()
    val edits by vm.scheduleEdits.collectAsStateWithLifecycle()
    LaunchedEffect(todos.any { !it.done && it.lesson != null }) {
        if (todos.any { !it.done && it.lesson != null }) vm.ensureTimetableLoaded()
    }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val schoolToday = Instant.ofEpochMilli(nowMs).atZone(SCHOOL_ZONE).toLocalDate()
    val termWarning = vm.home.collectAsStateWithLifecycle().value.termWarning
    val calendar = remember(timetable, edits, schoolToday, termWarning) {
        val schedule = timetable.schedule
        val week = timetable.currentWeek
        if (schedule != null && week != null && week in 1..30 &&
            timetable.term == schedule.term && timetable.termInfo?.current == schedule.term &&
            !timetable.weekEstimated && timetable.termInfo?.termEstimated == false &&
            timetable.warning == null && termWarning == null && timetable.error == null && !timetable.loading &&
            timetable.date == schoolToday && (timetable.demo || (timetable.updatedAt > 0 &&
                Instant.ofEpochMilli(timetable.updatedAt).atZone(SCHOOL_ZONE).toLocalDate() == schoolToday))) {
            CourseTaskCalendar.build(schedule, week, timetable.date, edits)
        } else null
    }
    var editorOpen by rememberSaveable { mutableStateOf(startNew) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(todoToOpen) {
        val id = todoToOpen ?: return@LaunchedEffect
        if (todos.any { it.id == id }) { editingId = id; editorOpen = true }
        vm.consumeOpenTodo()
    }
    val editingItem = todos.firstOrNull { it.id == editingId }
    var lastDone by remember { mutableStateOf<TodoItem?>(null) }
    VisibleRefresh { nowMs = System.currentTimeMillis() }
    val grouped = groupTodos(todos, nowMs)
    val undone = todos.count { !it.done }
    val cs = CampusTheme.colorScheme
    val soon = todos.filter { inAppReminderActive(it, nowMs) }.sortedBy { it.dueAt }

    TodoFeedbackFrame(lastDone, { lastDone = null }, { item -> if (todos.any { it.id == item.id && it.done }) vm.toggleTodo(item.id) }) {
    CampusLazyCompactTitleScaffold(
        title = "作业待办",
        subtitle = "$undone 项未完成 · 共 ${todos.size} 项",
        navigationIcon = { CampusBackButton(onClick = onBack) },
        actions = {
            IconButton(onClick = {
                editingId = null
                editorOpen = true
            }) {
                CampusIcon("plus", contentDescription = "新增待办")
            }
        },
    ) {
        if (soon.isNotEmpty()) item(key = "lesson-reminders") {
            CampusListSection(header = "即将截止 · 应用内提醒") {
                soon.forEach { t ->
                    JwTextAction("${t.title} · ${todoDueLabel(t, nowMs)}", onClick = { editingId = t.id; editorOpen = true })
                }
            }
        }
        if (grouped.isEmpty()) {
            item { EmptyView("还没有作业或待办，点右上角「+」记一条") }
        }
        grouped.forEach { (bucket, list) ->
            item(key = "bucket-${bucket.name}") {
                CampusListSection(header = "${bucket.label} · ${list.size}") {
                    list.forEach { todo ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = todo.done, onCheckedChange = {
                                vm.toggleTodo(todo.id)
                                if (!todo.done) lastDone = todo
                            })
                            Spacer(Modifier.width(12.dp))
                            Column(
                                Modifier.weight(1f).clickable {
                                    editingId = todo.id
                                    editorOpen = true
                                },
                            ) {
                                Text(
                                    todo.title,
                                    style = CampusTheme.textStyles.body.copy(
                                        fontWeight = FontWeight.Medium,
                                        textDecoration = if (todo.done) TextDecoration.LineThrough else null,
                                    ),
                                    color = if (todo.done) cs.onSurfaceVariant else cs.onSurface,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    listOf(
                                        todoDueLabel(todo, nowMs),
                                        todo.courseName.takeIf { it.isNotBlank() },
                                        when { todo.isHomework -> "作业"; todo.kind == TodoItem.KIND_BRING -> "携带"; else -> "待办" },
                                        todo.lesson?.let { "随课" },
                                    ).filterNotNull().joinToString(" · "),
                                    style = CampusTheme.textStyles.footnote,
                                    color = if (bucket == TodoBucket.OVERDUE) cs.error else cs.onSurfaceVariant,
                                )
                                if (calendar?.review(todo) != null) {
                                    Text("课次有变化 · 点此核对截止时间", style = CampusTheme.textStyles.footnote, color = cs.primary)
                                }
                                if (todo.note.isNotBlank()) {
                                    Text(todo.note, style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
        item { JwBottomSpacer() }
    }
    }

    if (editorOpen && (editingId == null || editingItem != null)) {
        TodoEditorDialog(
            initial = editingItem,
            initialCourse = if (editingItem == null && startNew) prefill else null,
            defaultHomework = startNew && homework,
            fromLesson = editingItem == null && startNew && selectedLesson != null,
            nextLesson = if (editingItem == null && startNew) selectedLesson?.let { calendar?.next(it, nowMs) } else null,
            calendar = calendar,
            nowMs = nowMs,
            onDismiss = {
                editorOpen = false
                editingId = null
                vm.clearTodoPrefill()
                if (closeAfterSave) onBack()
            },
            onSave = { draft, isNew ->
                val saved = if (isNew) {
                    vm.addTodo(draft.title, draft.note, draft.kind, draft.courseName, draft.dueAt, draft.remindMinutes, draft.lesson, draft.systemReminder)
                } else {
                    vm.updateTodo(draft)
                }
                if (saved) {
                    editorOpen = false
                    editingId = null
                    vm.clearTodoPrefill()
                    if (closeAfterSave) onBack()
                }
                saved
            },
            onDelete = { item ->
                vm.deleteTodo(item.id)
                editorOpen = false
                editingId = null
            },
        )
    }
}

@Composable
private fun TodoEditorDialog(
    initial: TodoItem?,
    initialCourse: String?,
    defaultHomework: Boolean,
    fromLesson: Boolean,
    nextLesson: LessonLink?,
    calendar: CourseTaskCalendar?,
    nowMs: Long,
    onDismiss: () -> Unit,
    onSave: (TodoItem, Boolean) -> Boolean,
    onDelete: (TodoItem) -> Unit,
) {
    val context = LocalContext.current
    val cs = CampusTheme.colorScheme
    val zone = SCHOOL_ZONE
    val today = remember { Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone).toLocalDate() }
    var title by rememberSaveable(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var note by rememberSaveable(initial?.id) { mutableStateOf(initial?.note.orEmpty()) }
    var course by rememberSaveable(initial?.id) { mutableStateOf(initial?.courseName ?: initialCourse.orEmpty()) }
    var kind by rememberSaveable(initial?.id) { mutableStateOf(initial?.kind ?: if (defaultHomework) TodoItem.KIND_HOMEWORK else TodoItem.KIND_TODO) }
    val firstLink = if (initial == null) nextLesson else initial.lesson
    var encodedLink by rememberSaveable(initial?.id) { mutableStateOf(firstLink?.let { Json.encodeToString(it) }) }
    val link = remember(encodedLink) { encodedLink?.let { Json.decodeFromString<LessonLink>(it) } }
    var remind by rememberSaveable(initial?.id) { mutableStateOf(initial?.remindMinutes) }
    var notifySystem by rememberSaveable(initial?.id) { mutableStateOf(initial?.systemReminder == true && CourseTaskAlarms.canNotify(context)) }
    var notice by rememberSaveable(initial?.id) { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifySystem = granted && CourseTaskAlarms.canNotify(context)
        notice = if (notifySystem) null else "通知未开启，仍可保存并在应用内查看。"
    }
    var choosing by rememberSaveable(initial?.id) { mutableStateOf(false) }
    val firstDue = initial?.dueAt ?: firstLink?.due
    var dueDate by rememberSaveable(initial?.id) {
        mutableStateOf(firstDue?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() })
    }
    var timeText by rememberSaveable(initial?.id) {
        mutableStateOf(
            firstDue?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime().let { t -> "%02d:%02d".format(java.util.Locale.ROOT, t.hour, t.minute) } }
                ?: "18:00",
        )
    }
    var error by remember { mutableStateOf<String?>(null) }
    fun chooseLesson(target: LessonLink) {
        encodedLink = Json.encodeToString(target)
        val point = Instant.ofEpochMilli(target.due).atZone(zone)
        dueDate = point.toLocalDate()
        timeText = "%02d:%02d".format(java.util.Locale.ROOT, point.hour, point.minute)
        course = target.course.name
        choosing = false
        error = null
    }
    fun makeFixed() { encodedLink = null; choosing = false }
    val isNew = initial == null
    var deleting by remember { mutableStateOf(false) }
    if (deleting && initial != null) {
        AlertDialog(onDismissRequest = { deleting = false }, title = { Text("删除这条待办？") },
            text = { Text(initial.title) }, confirmButton = { JwTextAction("确认删除", { onDelete(initial) }, color = cs.error) },
            dismissButton = { JwTextAction("保留", { deleting = false }) }, containerColor = cs.surface)
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = cs.surface,
        title = { Text(if (isNew) "记作业 / 新增待办" else "编辑待办", style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
        text = {
            Column(
                Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CampusSegmentedControl(
                    items = persistentListOf("作业", "待办", "带物品"),
                    selectedIndex = when (kind) { TodoItem.KIND_HOMEWORK -> 0; TodoItem.KIND_BRING -> 2; else -> 1 },
                    onSelect = { kind = when (it) { 0 -> TodoItem.KIND_HOMEWORK; 2 -> TodoItem.KIND_BRING; else -> TodoItem.KIND_TODO } },
                    modifier = Modifier.fillMaxWidth(),
                )
                CampusTextField(value = title, onValueChange = { title = it.take(80); error = null }, placeholder = "标题（必填）", singleLine = true)
                CampusTextField(value = course, onValueChange = { if (it != course) makeFixed(); course = it.take(60) }, placeholder = "课程（选填）", singleLine = true)
                CampusTextField(value = note, onValueChange = { note = it.take(500) }, placeholder = "说明（选填）", singleLine = false)
                if (fromLesson || initial?.lesson != null) {
                    val review = initial?.let { calendar?.review(it) }
                    if (initial != null && review != null && link == initial.lesson) {
                        Text("原截止 ${formatTodoDateTime(initial.dueAt ?: initial.lesson!!.due)}；" +
                            (review.proposed?.let { "建议改至 ${formatTodoDateTime(it.due)}" }
                                ?: "原课次无法唯一对应，请重选。"), style = CampusTheme.textStyles.footnote, color = cs.error)
                        review.proposed?.let { changed -> JwTextAction("跟随调整", { chooseLesson(changed) }) }
                        JwTextAction("保留原时间（转为固定）", { makeFixed() })
                    }
                    if (fromLesson && nextLesson == null) {
                        Text("未找到可确认的下次课，请手动选择日期。", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    }
                    nextLesson?.let { next ->
                        JwTextAction(if (kind == TodoItem.KIND_BRING) "下次带物品" else "下次课交", { chooseLesson(next) })
                    }
                    link?.let { target ->
                        Text("随课 · ${formatTodoDateTime(target.due)} · 第${target.start}–${target.end}节", style = CampusTheme.textStyles.footnote, color = cs.primary)
                    }
                    val courseRef = link?.course ?: initial?.lesson?.course ?: nextLesson?.course
                    if (courseRef != null && calendar != null && initial?.done != true &&
                        calendar.term == (initial?.lesson ?: nextLesson)?.term) {
                        JwTextAction(if (choosing) "收起课次" else "重新选择课次", { choosing = !choosing })
                        if (choosing) {
                            val options = calendar.future(courseRef, nowMs)
                            if (options.isEmpty()) Text("无可确认的后续课次，可手选固定时间。", style = CampusTheme.textStyles.footnote)
                            options.forEach { slot ->
                                JwTextAction("${formatTodoDateTime(slot.due)} · 第${slot.start}–${slot.end}节", { chooseLesson(slot) })
                            }
                        }
                    }
                }
                Text("截止时间：${dueDate?.let { "${it.monthValue}月${it.dayOfMonth}日 $timeText" } ?: "无截止"}", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    SelectChip("无截止", dueDate == null, onClick = { makeFixed(); dueDate = null; remind = null })
                    SelectChip("今天", dueDate == today, onClick = { makeFixed(); dueDate = today })
                    SelectChip("明天", dueDate == today.plusDays(1), onClick = { makeFixed(); dueDate = today.plusDays(1) })
                    SelectChip("选日期", dueDate != null && dueDate != today && dueDate != today.plusDays(1), onClick = {
                        val base = dueDate ?: today
                        DatePickerDialog(context, { _, y, m, d -> makeFixed(); dueDate = LocalDate.of(y, m + 1, d) }, base.year, base.monthValue - 1, base.dayOfMonth).show()
                    })
                }
                if (dueDate != null) {
                    CampusTextField(value = timeText, onValueChange = { makeFixed(); timeText = it.filter { ch -> ch.isDigit() || ch == ':' }.take(5); error = null }, placeholder = "时间 HH:mm", singleLine = true)
                }
                if (dueDate != null) {
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(30 to "提前半小时",120 to "提前两小时",180 to "提前三小时",1440 to "提前一天提醒",10080 to "提前一周").forEach { (lead,label) ->
                            SelectChip(label, remind == lead, onClick = { remind = if (remind == lead) null else lead })
                        }
                    }
                    if (remind != null) {
                        val clock = runCatching { LocalTime.parse(timeText) }.getOrNull()
                        val lead = remind ?: 0
                        val at = clock?.let { dueDate!!.atTime(it).atZone(zone).minusMinutes(lead.toLong()).toInstant().toEpochMilli() }
                        Text("提醒时间：${at?.let { formatTodoDateTime(it) } ?: "请核对时间"} · ${if (notifySystem) "应用内和系统通知" else "仅在应用内显示"}", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                        SelectChip("同时发系统通知", notifySystem, onClick = {
                            notice = null
                            when {
                                notifySystem -> notifySystem = false
                                CourseTaskAlarms.canNotify(context) -> notifySystem = true
                                Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED ->
                                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else -> notice = "系统通知或提醒渠道已关闭，可到系统设置开启；待办仍可保存。"
                            }
                        })
                        if (notifySystem) Text("锁屏不显示任务内容；系统省电策略可能延迟送达。", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                        notice?.let { Text(it, style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant) }
                    }
                }
                error?.let { Text(it, style = CampusTheme.textStyles.footnote, color = cs.error) }
                if (!isNew && initial != null) {
                    JwTextAction("删除这条", onClick = { deleting = true }, color = cs.error)
                }
            }
        },
        confirmButton = {
            JwTextAction("保存", onClick = {
                val clean = title.trim()
                if (clean.isEmpty()) {
                    error = "请填写标题"
                    return@JwTextAction
                }
                var dueAt: Long? = null
                if (dueDate != null) {
                    val parts = timeText.split(":")
                    val hour = parts.getOrNull(0)?.toIntOrNull()
                    val minute = parts.getOrNull(1)?.toIntOrNull()
                    if (parts.size != 2 || hour == null || minute == null || hour !in 0..23 || minute !in 0..59) {
                        error = "时间格式应为 HH:mm，例如 18:00"
                        return@JwTextAction
                    }
                    dueAt = todoDueDateTime(dueDate!!, hour, minute)
                }
                if (link != null && initial?.lesson != link &&
                    (calendar == null || link !in calendar.future(link.course, System.currentTimeMillis()))) {
                    error = "课次已过或课表已变，请重新选择课次或固定日期。"
                    return@JwTextAction
                }
                val now = System.currentTimeMillis()
                val systemReminder = dueAt != null && remind != null && notifySystem && CourseTaskAlarms.canNotify(context)
                val item = initial?.copy(
                    title = clean, note = note.trim(), kind = kind, courseName = course.trim(), dueAt = dueAt, lesson = link, remindMinutes = if (dueAt == null) null else remind, systemReminder = systemReminder,
                ) ?: TodoItem(
                    id = "", title = clean, note = note.trim(), kind = kind, courseName = course.trim(),
                    dueAt = dueAt, createdAt = now, updatedAt = now,
                    lesson = link, remindMinutes = if (dueAt == null) null else remind, systemReminder = systemReminder,
                )
                if (!onSave(item, isNew)) error = "未能保存，登录状态或待办已变化。"

            })
        },
        dismissButton = { JwTextAction("取消", onClick = onDismiss) },
    )
}
