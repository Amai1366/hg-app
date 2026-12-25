package com.hebeu.jw.ui

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.assistant.periodReport
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.ui.kit.*
import java.time.LocalDate

/** Both the study tab and assistant lead here; the report is local and sends no model request. */
@Composable
internal fun StudyReviewScreen(vm: MainViewModel, onBack: () -> Unit, onTasks: () -> Unit) {
    val todos by vm.todos.collectAsStateWithLifecycle()
    var weekly by rememberSaveable { mutableStateOf(false) }
    var day by remember { mutableStateOf(LocalDate.now(SCHOOL_ZONE)) }
    VisibleRefresh(interval = 60_000) { day = LocalDate.now(SCHOOL_ZONE) }
    val lines = remember(todos, day, weekly) { periodReport(todos, day, weekly).text.lines() }
    CampusCompactTitleScaffold("学习复盘", subtitle = "仅统计本机待办", navigationIcon = { CampusBackButton(onClick = onBack) }) {
        CampusListSection(header = "范围") {
            CampusListRow("今天", value = if (!weekly) "已选" else null, onClick = { weekly = false })
            CampusListRow("本周", value = if (weekly) "已选" else null, onClick = { weekly = true })
        }
        // The final line in the conversational rendering is a follow-up suggestion, not report data.
        CampusListSection(header = lines.first(), footer = "完成率仅计所选期间到期的任务。") {
            lines.drop(1).dropLast(1).filter(String::isNotBlank).forEach { CampusListRow(it) }
        }
        CampusListButton("查看作业待办", onTasks)
    }
}
