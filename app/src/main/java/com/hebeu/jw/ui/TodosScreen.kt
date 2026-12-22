package com.hebeu.jw.ui

import android.app.DatePickerDialog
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
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var editorOpen by rememberSaveable { mutableStateOf(startNew) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingItem = todos.firstOrNull { it.id == editingId }
    var lastDone by remember { mutableStateOf<TodoItem?>(null) }
    VisibleRefresh { nowMs = System.currentTimeMillis() }
    val grouped = groupTodos(todos, nowMs)
    val undone = todos.count { !it.done }
    val cs = CampusTheme.colorScheme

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
                                        if (todo.isHomework) "作业" else "待办",
                                    ).filterNotNull().joinToString(" · "),
                                    style = CampusTheme.textStyles.footnote,
                                    color = if (bucket == TodoBucket.OVERDUE) cs.error else cs.onSurfaceVariant,
                                )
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
            onDismiss = {
                editorOpen = false
                editingId = null
                vm.clearTodoPrefill()
                if (closeAfterSave) onBack()
            },
            onSave = { draft, isNew ->
                if (isNew) {
                    vm.addTodo(draft.title, draft.note, draft.kind, draft.courseName, draft.dueAt, draft.remindMinutes)
                } else {
                    vm.updateTodo(draft)
                }
                editorOpen = false
                editingId = null
                vm.clearTodoPrefill()
                if (closeAfterSave) onBack()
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
    onDismiss: () -> Unit,
    onSave: (TodoItem, Boolean) -> Unit,
    onDelete: (TodoItem) -> Unit,
) {
    val context = LocalContext.current
    val cs = CampusTheme.colorScheme
    val zone = SCHOOL_ZONE
    val today = remember { Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone).toLocalDate() }
    var title by rememberSaveable(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var note by rememberSaveable(initial?.id) { mutableStateOf(initial?.note.orEmpty()) }
    var course by rememberSaveable(initial?.id) { mutableStateOf(initial?.courseName ?: initialCourse.orEmpty()) }
    var kind by rememberSaveable(initial?.id) { mutableStateOf(if (initial?.isHomework ?: defaultHomework) TodoItem.KIND_HOMEWORK else TodoItem.KIND_TODO) }
    var dueDate by rememberSaveable(initial?.id) {
        mutableStateOf(initial?.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() })
    }
    var timeText by rememberSaveable(initial?.id) {
        mutableStateOf(
            initial?.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime().let { t -> "%02d:%02d".format(t.hour, t.minute) } }
                ?: "18:00",
        )
    }
    var error by remember { mutableStateOf<String?>(null) }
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
                    items = persistentListOf("作业", "待办"),
                    selectedIndex = if (kind == TodoItem.KIND_HOMEWORK) 0 else 1,
                    onSelect = { kind = if (it == 0) TodoItem.KIND_HOMEWORK else TodoItem.KIND_TODO },
                    modifier = Modifier.fillMaxWidth(),
                )
                CampusTextField(value = title, onValueChange = { title = it.take(80); error = null }, placeholder = "标题（必填）", singleLine = true)
                CampusTextField(value = course, onValueChange = { course = it.take(60) }, placeholder = "课程（选填）", singleLine = true)
                CampusTextField(value = note, onValueChange = { note = it.take(500) }, placeholder = "说明（选填）", singleLine = false)
                Text("截止时间：${dueDate?.let { "${it.monthValue}月${it.dayOfMonth}日 $timeText" } ?: "无截止"}", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    SelectChip("无截止", dueDate == null, onClick = { dueDate = null })
                    SelectChip("今天", dueDate == today, onClick = { dueDate = today })
                    SelectChip("明天", dueDate == today.plusDays(1), onClick = { dueDate = today.plusDays(1) })
                    SelectChip("选日期", dueDate != null && dueDate != today && dueDate != today.plusDays(1), onClick = {
                        val base = dueDate ?: today
                        DatePickerDialog(context, { _, y, m, d -> dueDate = LocalDate.of(y, m + 1, d) }, base.year, base.monthValue - 1, base.dayOfMonth).show()
                    })
                }
                if (dueDate != null) {
                    CampusTextField(value = timeText, onValueChange = { timeText = it.filter { ch -> ch.isDigit() || ch == ':' }.take(5); error = null }, placeholder = "时间 HH:mm", singleLine = true)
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
                val now = System.currentTimeMillis()
                val item = initial?.copy(
                    title = clean, note = note.trim(), kind = kind, courseName = course.trim(), dueAt = dueAt,
                ) ?: TodoItem(
                    id = "", title = clean, note = note.trim(), kind = kind, courseName = course.trim(),
                    dueAt = dueAt, createdAt = now, updatedAt = now,
                )
                onSave(item, isNew)
            })
        },
        dismissButton = { JwTextAction("取消", onClick = onDismiss) },
    )
}
