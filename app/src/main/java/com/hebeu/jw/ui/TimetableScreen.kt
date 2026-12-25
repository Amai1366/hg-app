package com.hebeu.jw.ui

import android.app.DatePickerDialog
import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import com.hebeu.jw.data.repo.AuthState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.data.model.PeriodClock
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.model.weekMonday
import com.hebeu.jw.data.model.weekdayName
import com.hebeu.jw.assistant.StudyCourse
import com.hebeu.jw.assistant.StudyNote
import com.hebeu.jw.assistant.courseForOccurrence
import com.hebeu.jw.assistant.examMatches
import com.hebeu.jw.assistant.studyCourses
import com.hebeu.jw.schedule.IcsExport
import com.hebeu.jw.schedule.Occurrence
import com.hebeu.jw.schedule.ScheduleEdit
import com.hebeu.jw.schedule.ScheduleResolver
import com.hebeu.jw.ui.adaptive.JwBottomSpacer
import com.hebeu.jw.ui.adaptive.LocalJwLayout
import com.hebeu.jw.ui.components.Banner
import com.hebeu.jw.ui.components.BannerKind
import com.hebeu.jw.ui.components.DetailRow
import com.hebeu.jw.ui.components.EmptyView
import com.hebeu.jw.ui.components.ErrorView
import com.hebeu.jw.ui.components.JwTextAction
import com.hebeu.jw.ui.components.LoadingView
import com.hebeu.jw.ui.components.Pill
import com.hebeu.jw.ui.theme.CourseColors
import com.hebeu.jw.ui.theme.JwText
import com.hebeu.jw.ui.theme.courseColors
import java.io.OutputStream
import java.time.LocalDate
import kotlin.math.abs
import androidx.compose.material3.IconButton
import com.hebeu.jw.ui.kit.CampusSheet
import com.hebeu.jw.ui.kit.CampusSheetContent
import com.hebeu.jw.ui.kit.CampusSheetHeader
import com.hebeu.jw.ui.kit.CampusTextField
import androidx.compose.material3.Text
import com.hebeu.jw.ui.kit.CampusIcon
import com.hebeu.jw.ui.kit.CampusListCard
import com.hebeu.jw.ui.kit.CampusListRow
import com.hebeu.jw.ui.kit.CampusListSection
import com.hebeu.jw.ui.kit.CampusLazyCompactTitleScaffold
import com.hebeu.jw.ui.kit.CampusDefaults
import com.hebeu.jw.ui.kit.CampusTheme

@Composable
fun TimetableScreen(
    vm: MainViewModel,
    listMode: Boolean,
    onListModeChange: (Boolean) -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenCalendar: () -> Unit = {},
    onSharedTime: () -> Unit = {},
    onNewTodo: (Occurrence) -> Unit = {},
) {
    val state by vm.timetable.collectAsStateWithLifecycle()
    val edits by vm.scheduleEdits.collectAsStateWithLifecycle()
    VisibleRefresh { vm.ensureTimetableLoaded(it) }
    val context = LocalContext.current

    val tasks by vm.todos.collectAsStateWithLifecycle()
    val tests by vm.exams.collectAsStateWithLifecycle()
    val desk by vm.assistant.state.collectAsStateWithLifecycle()
    val auth by vm.authState.collectAsStateWithLifecycle()
    val owner = (auth as? com.hebeu.jw.data.repo.AuthState.LoggedIn)?.username.orEmpty()
    val colors = remember(owner) { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    fun colorKey(name: String) = "course_hue_" + java.security.MessageDigest.getInstance("SHA-256")
        .digest("$owner/$name".toByteArray()).joinToString("") { "%02x".format(it) }
    fun tint(name: String) = colors[name] ?: vm.prefs.getString(colorKey(name),null) ?: name
    var scale by rememberSaveable { mutableStateOf(vm.prefs.getFloat("grid_scale",1f).coerceIn(.85f,1.8f)) }
    val choices = remember(state.schedule) { studyCourses(state.schedule) }
    var library by remember(owner,state.term) { mutableStateOf<Pair<StudyCourse,StudyNote?>?>(null) }
    var detail by remember(owner,state.term) { mutableStateOf<Occurrence?>(null) }
    var adjustingKey by rememberSaveable { mutableStateOf<String?>(null) }
    var overlapping by remember { mutableStateOf<List<Occurrence>>(emptyList()) }
    var addingMakeup by rememberSaveable { mutableStateOf(false) }
    var confirmCancel by remember { mutableStateOf<Occurrence?>(null) }
    var showEdits by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var contextMenu by remember { mutableStateOf<Occurrence?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var nowMin by remember { mutableIntStateOf(PeriodClock.nowMinutes()) }
    VisibleRefresh { nowMin = PeriodClock.nowMinutes() }

    val effective = state.effective ?: state.schedule
    val monday = remember(state.term, state.selectedWeek, state.currentWeek, state.date) {
        state.term?.let { weekMonday(it, state.selectedWeek, state.currentWeek, state.date) } ?: state.date
    }
    val occurrences = remember(state.schedule, state.selectedWeek, monday, state.termEdits) {
        val raw = state.schedule ?: return@remember emptyList()
        ScheduleResolver.occurrencesForWeek(raw, state.selectedWeek, monday, state.termEdits)
    }
    val activeEdits = edits.filter { it.termKey == state.term?.key && !it.undone }
    val termEdits = edits.filter { it.termKey == state.term?.key }

    val shareScope = rememberCoroutineScope()
    var shareBusy by remember { mutableStateOf(false) }
    LaunchedEffect(context.cacheDir) {
        withContext(Dispatchers.IO) { TimetableShareFiles.prune(context.cacheDir) }
    }
    fun shareSnapshot(format: TimetableShareFiles.Format, mime: String, name: String, chooser: String,
                      success: String? = null, writer: (OutputStream) -> Unit) {
        if (shareBusy) return
        val session = vm.authState.value as? AuthState.LoggedIn ?: return
        if (session.username != owner) return
        shareBusy = true
        shareScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    TimetableShareFiles.create(context.cacheDir, format, writer)
                }
                val current = vm.authState.value as? AuthState.LoggedIn
                if (current == null || current.username != session.username || current.demo != session.demo) {
                    // Never offer a snapshot computed before logout or an account change.
                    file.delete()
                    return@launch
                }
                try {
                    val send = timetableSendIntent(context, file, mime, name)
                    context.startActivity(Intent.createChooser(send, chooser))
                    if (success != null) message = success
                } catch (failure: Exception) {
                    file.delete()
                    throw failure
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { message = "未能生成或分享文件，请检查可用空间及分享应用。" }
            finally { shareBusy = false }
        }
    }
    fun exportIcs() {
        val raw = state.schedule
        if (raw == null) {
            message = "课表尚未加载，暂时无法导出。"
            return
        }
        val today = LocalDate.now(SCHOOL_ZONE)
        val occ = ScheduleResolver.datedOccurrences(raw, today, 30, state.currentWeek, today, activeEdits)
        val result = IcsExport.generate(occ, System.currentTimeMillis())
        if (result.written == 0) {
            message = if (result.omitted > 0) "有 ${result.omitted} 个课次缺少可导出的时间，未生成空日历。" else "未来 30 天没有可导出的课次。"
            return
        }
        val success = "已生成未来 30 天共 ${result.written} 个课次的 .ics 日历文件，可在目标应用保存。" +
            if (result.omitted > 0) " 另有 ${result.omitted} 个时间未知或重复课次未写入。" else ""
        shareSnapshot(TimetableShareFiles.Format.CALENDAR, "text/calendar", "timetable.ics", "导出课表日历", success) {
            it.write(result.content.toByteArray(Charsets.UTF_8))
        }
    }

    // 合并双层工具栏后多出的纵向空间全部还给网格：首屏可见节次增加约 1 节
    val gridHeight = (LocalConfiguration.current.screenHeightDp * 0.68f).coerceIn(440f, 680f).dp

    CampusLazyCompactTitleScaffold(
        title = "课表",
        // 双按钮顶栏在窄屏只留约 116dp 给标题列；学期名收进周次下拉，窄屏不再重复占位
        subtitle = if (LocalJwLayout.current.widthDp >= 600f) state.term?.shortTitle else null,
        actions = {
            IconButton(onClick = { addingMakeup = true }) {
                CampusIcon("plus", contentDescription = "添加补课")
            }
            Box {
                IconButton(onClick = { moreMenu = true }) {
                    CampusIcon("ellipsis", contentDescription = "更多")
                }
                DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                    DropdownMenuItem(text = { Text("双指缩放 · 恢复原始行高") }, onClick = {
                        moreMenu = false
                        scale = 1f
                        vm.prefs.edit().remove("grid_scale").apply()
                    })
                    DropdownMenuItem(text = { Text("分享本周图片 · 仅课程与教室") }, enabled = !shareBusy && occurrences.isNotEmpty(), onClick = {
                        moreMenu = false
                        val week = state.selectedWeek
                        shareSnapshot(TimetableShareFiles.Format.WEEK, "image/png", "week-$week.png", "分享本周已排课表") {
                            writeWeekImage(it, week, occurrences)
                        }
                    })
                    DropdownMenuItem(
                        text = { Text("一起有空 · 课表忙闲分享") },
                        onClick = { moreMenu = false; onSharedTime() },
                    )
                    DropdownMenuItem(
                        text = { Text("导出日历（.ics）") }, enabled = !shareBusy,
                        onClick = { moreMenu = false; exportIcs() },
                    )
                    DropdownMenuItem(
                        text = { Text("调整记录" + if (termEdits.isNotEmpty()) "（${activeEdits.size} 生效）" else "") },
                        onClick = { moreMenu = false; showEdits = true },
                    )
                    DropdownMenuItem(
                        text = { Text("课表外观") },
                        onClick = { moreMenu = false; onOpenSettings() },
                    )
                    DropdownMenuItem(
                        text = { Text("刷新课表") },
                        onClick = { moreMenu = false; vm.loadTimetable(force = true) },
                    )
                }
            }
        },
        onRefresh = { vm.loadTimetable(force = true) },
    ) {
        // 待定和重叠提示占用工具栏中间空位，保持网格纵向位置稳定。
        if (state.term != null) {
            item(key = "toolbar") {
                val hint = remember(occurrences, effective, state.selectedWeek) {
                    val data = effective ?: return@remember null
                    val week = state.selectedWeek
                    val pending = unscheduledCourses(data, week).size
                    val overlap = occurrences.groupBy { it.date }.values.any { day ->
                        day.sortedBy { it.startPeriod }.zipWithNext().any { (a, b) -> a.endPeriod >= b.startPeriod }
                    }
                    when {
                        overlap -> "有重叠"
                        pending > 0 -> "$pending 项待定"
                        else -> null
                    }
                }
                WeekToolbar(
                    hint = hint,
                    state = state,
                    onPrev = { vm.selectWeek(state.selectedWeek - 1) },
                    onNext = { vm.selectWeek(state.selectedWeek + 1) },
                    onSelectWeek = { vm.selectWeek(it) },
                    onBackToCurrent = { vm.goCurrentWeek() },
                    onOpenCalendar = onOpenCalendar,
                    terms = state.termInfo?.terms.orEmpty(),
                    onSelectTerm = { vm.selectTimetableTerm(it) },
                    listMode = listMode,
                    onListModeChange = onListModeChange,
                )
            }
        }
        if (activeEdits.isNotEmpty()) {
            item {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { showEdits = true }.padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CampusIcon("pencil", tint = CampusTheme.colorScheme.primary, size = 15.dp, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "有 ${activeEdits.size} 项本地调整生效中（只影响本机） · 查看",
                        style = CampusTheme.textStyles.footnote, color = CampusTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        message?.let { item { Banner(it, BannerKind.INFO) } }
        state.warning?.let { item { Banner(it, BannerKind.WARNING) } }

        when {
            state.loading && state.schedule == null -> item { LoadingView("正在加载课表…", Modifier.fillMaxWidth().height(320.dp)) }
            state.error != null && state.schedule == null -> item { ErrorView(state.error ?: "加载失败", onRetry = { vm.loadTimetable(force = true) }) }
            state.schedule == null -> item { LoadingView("正在加载课表…", Modifier.fillMaxWidth().height(320.dp)) }
            else -> {
                if (state.currentWeek == null && state.term == state.termInfo?.current) item {
                    Banner("当前教学周未确认；正在浏览第 ${state.selectedWeek} 周，不代表本周上课。", BannerKind.INFO)
                }
                val today = if (state.selectedWeek == state.currentWeek) state.date.dayOfWeek.value else 0
                val pending = unscheduledCourses(effective ?: state.schedule!!, state.selectedWeek)
                if (listMode) {
                    item {
                        TimetableList(occurrences, pending, state.selectedWeek) { detail = it }
                    }
                } else {
                    item {
                        TimetableGrid(
                            scale = scale, tint = ::tint,
                            onScale = { scale = it },
                            saveScale = { vm.prefs.edit().putFloat("grid_scale", scale).apply() },
                            occurrences = occurrences,
                            pendingCount = pending.size,
                            week = state.selectedWeek,
                            monday = monday,
                            today = today,
                            maxWeek = state.maxWeek,
                            nowMin = if (state.selectedWeek == state.currentWeek) nowMin else null,
                            contextMenu = contextMenu,
                            onDismissMenu = { contextMenu = null },
                            onSwipePrev = { vm.selectWeek(state.selectedWeek - 1) },
                            onSwipeNext = { vm.selectWeek(state.selectedWeek + 1) },
                            onCourseClick = { selected ->
                                val group = overlappingWith(occurrences, selected)
                                if (group.size > 1) overlapping = group else detail = selected
                            },
                            onCourseLongClick = { selected ->
                                val group = overlappingWith(occurrences, selected)
                                if (group.size > 1) overlapping = group else contextMenu = selected
                            },
                            onMenuAction = { occ, action ->
                                contextMenu = null
                                when (action) {
                                    CourseMenuAction.DETAIL -> detail = occ
                                    CourseMenuAction.ADJUST -> adjustingKey = occ.key
                                    CourseMenuAction.CANCEL -> confirmCancel = occ
                                    CourseMenuAction.TODO -> onNewTodo(occ)
                                }
                            },
                            height = gridHeight,
                        )
                    }
                }
            }
        }
        item { JwBottomSpacer() }
    }

    detail?.let { occ ->
        CampusSheet(onDismiss = { detail = null }) {
            CampusSheetHeader(title = occ.name)
            CampusSheetContent {
                CampusListSection {
                    DetailRow("日期", "${occ.date.monthValue}月${occ.date.dayOfMonth}日 ${weekdayName(occ.weekday)}")
                    DetailRow("节次", occ.periodText)
                    if (!PeriodClock.hasTimes(occ.startPeriod, occ.endPeriod)) DetailRow("作息", "时间待核对，不纳入日历导出；起始时间未知时不发提醒")
                    DetailRow("教室", occ.room.ifEmpty { "—" })
                    DetailRow("教师", occ.teacher.ifEmpty { "—" })
                    DetailRow(
                        "来源",
                        when (occ.source) {
                            Occurrence.SOURCE_MOVED -> "本地调课（只影响本机）"
                            Occurrence.SOURCE_MAKEUP -> "本地补课（只影响本机）"
                            else -> "教务课表"
                        },
                    )
                    if (occ.campus.isNotEmpty()) DetailRow("校区", occ.campus)
                    if (occ.className.isNotEmpty()) DetailRow("教学班", occ.className)
                    if (occ.courseCode.isNotEmpty()) DetailRow("课程代码", occ.courseCode)
                    if (occ.credit.isNotEmpty()) DetailRow("学分", occ.credit)
                    if (PeriodClock.hasTimes(occ.startPeriod,occ.endPeriod)) {
                        val end = PeriodClock.endMin(occ.endPeriod)
                        val start = PeriodClock.startMin(occ.startPeriod)
                        DetailRow("时间", PeriodClock.timeText(start)+" – "+PeriodClock.timeText(end) +
                            if (occ.date == LocalDate.now(SCHOOL_ZONE) && nowMin in start until end) " · 还有 ${end-nowMin} 分钟下课" else "")
                    }
                }
                CampusListSection(header = "本课工作台") {
                    val binding = remember(state.schedule,occ) { courseForOccurrence(state.schedule,occ) }
                    val linked = tasks.filter { task -> binding != null && task.lesson?.let {
                        it.term == binding.term && it.course == binding.course
                    } == true }
                    val manual = tasks.filter { it.lesson == null && it.courseName.trim() == occ.name.trim() }
                    DetailRow("随课待办", "${linked.count { !it.done }} 项未完成 · ${linked.count { it.done }} 项已完成")
                    linked.filterNot { it.done }.sortedBy { it.dueAt ?: Long.MAX_VALUE }.forEach { task ->
                        DetailRow(task.title, task.dueAt?.let { com.hebeu.jw.todo.formatTodoDateTime(it) } ?: "未定截止")
                    }
                    if (manual.isNotEmpty()) {
                        DetailRow("同名待办", "${manual.size} 项 · 学期未核实，不计入随课任务")
                        manual.filterNot { it.done }.sortedBy { it.dueAt ?: Long.MAX_VALUE }.take(3).forEach {
                            DetailRow(it.title,it.dueAt?.let { due -> com.hebeu.jw.todo.formatTodoDateTime(due) } ?: "未定截止")
                        }
                    }
                    val matching = tests.exams.filter { binding?.examMatches(it,tests.term?.key,choices) == true }
                    matching.forEach {
                        DetailRow("考试", listOf(it.date,it.time,it.room).filter(String::isNotBlank).joinToString(" · "))
                    }
                    if (tests.term == state.term && tests.exams.any { it.courseName == occ.name && it !in matching })
                        DetailRow("同名考试", "场次无法确认为本课，请到考试安排核对")
                    if(binding==null) DetailRow("课程资料","学期或教学班身份不全，暂不自动关联资料")
                    else {
                        val notes = desk.desk.notes.filter { it.binding == binding }
                        notes.forEach { n ->
                            CampusListRow(n.title,subtitle=n.reviewedAt?.let { "上次复习 · "+com.hebeu.jw.todo.formatTodoDateTime(it) } ?: "查看课件与原文自测",
                                onClick={library=binding to n},chevron=true)
                        }
                        CampusListRow("管理本课资料",subtitle="${notes.size} 份 · 添加讲义或关联原有资料",
                            onClick={library=binding to null},chevron=true)
                    }
                    CampusListRow("课程配色", subtitle = "点击换色 · 仅影响本机周视图", onClick = {
                        val next = ((tint(occ.name).hashCode() and 7) + 1) % 8
                        val seed = ('H'.code + next).toChar().toString()
                        colors[occ.name] = seed
                        vm.prefs.edit().putString(colorKey(occ.name),seed).apply()
                    }, trailing = { Box(Modifier.size(26.dp).background(courseColors(tint(occ.name)).fg, androidx.compose.foundation.shape.CircleShape)) })
                }
                CampusListSection(footer = "调课、停课与补课只影响本机，不写回教务；作业截止时间不随调课改变。") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        JwTextAction("记作业", onClick = {
                            detail = null
                            onNewTodo(occ)
                        })
                        JwTextAction("调整时间", onClick = {
                            detail = null
                            adjustingKey = occ.key
                        })
                        JwTextAction("停课", onClick = { confirmCancel = occ }, color = CampusTheme.colorScheme.error)
                    }
                    if (occ.source != Occurrence.SOURCE_OFFICIAL && occ.editId != null) {
                        JwTextAction("撤销本次调整", onClick = {
                            detail = null
                            vm.undoEdit(occ.editId)
                        })
                    }
                }
            }
        }
    }

    library?.let { (course, note) ->
        CourseLibraryDialog(desk, vm.assistant, choices, scopeCourse=course, initial=note, onDismiss={library=null})
    }
    if (overlapping.isNotEmpty()) {
        AlertDialog(onDismissRequest = { overlapping = emptyList() }, title = { Text("选择重叠的课程") },
            text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                overlapping.forEach { c ->
                    JwTextAction("${c.name} · ${c.periodText} ${c.room}", onClick = { overlapping = emptyList(); detail = c })
                }
            } }, confirmButton = { JwTextAction("关闭", onClick = { overlapping = emptyList() }) })
    }
    occurrences.firstOrNull { it.key == adjustingKey }?.let { occ ->
        AdjustDialog(occ, vm, onDismiss = { adjustingKey = null })
    }
    if (addingMakeup) {
        MakeupDialog(vm, state.date, onDismiss = { addingMakeup = false })
    }
    confirmCancel?.let { occ ->
        AlertDialog(
            onDismissRequest = { confirmCancel = null },
            containerColor = CampusTheme.colorScheme.surface,
            title = { Text("停课本次？", style = CampusTheme.textStyles.titleLarge, color = CampusTheme.colorScheme.onSurface) },
            text = {
                Text(
                    "只影响本机：${occ.date.monthValue}月${occ.date.dayOfMonth}日 的《${occ.name}》将从首页、课表、提醒与导出中移除；可在「调整记录」中恢复。教务原表保留。",
                    color = CampusTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                JwTextAction("确认停课", onClick = {
                    vm.cancelOccurrence(occ)
                    confirmCancel = null
                    detail = null
                    message = "已停课本次：${occ.name}（只影响本机）"
                }, color = CampusTheme.colorScheme.error)
            },
            dismissButton = { JwTextAction("取消", onClick = { confirmCancel = null }) },
        )
    }
    if (showEdits) {
        EditsDialog(termEdits, onDismiss = { showEdits = false }, onUndo = { vm.undoEdit(it) }, onRestore = { vm.restoreEdit(it) })
    }
}

/** 长按课程块浮起菜单的四个动作。 */
enum class CourseMenuAction(val label: String, val icon: String) {
    DETAIL("查看详情", "info"),
    ADJUST("调整时间", "clock"),
    TODO("记作业", "square-pen"),
    CANCEL("停课", "circle-slash"),
}

/**
 * 单行工具栏：上一周 / 周次下拉（含学期与校历）/ 本周胶囊 / 周列切换 / 下一周。
 *
 * 合并掉原来的第二行后，首屏多出约一节可视高度。「本周」胶囊始终占同一个槽位：
 * 已经在本周时是静态标识，不在本周时变成一键回跳，课格纵向位置不会因为它出现或消失而跳动。
 * 校历放在直接入口行，有重叠 / 待定时同排显示。
 */
@Composable
private fun WeekToolbar(
    state: TimetableUiState,
    hint: String?,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSelectWeek: (Int) -> Unit,
    onBackToCurrent: () -> Unit,
    onOpenCalendar: () -> Unit,
    terms: List<Term>,
    onSelectTerm: (Term) -> Unit,
    listMode: Boolean,
    onListModeChange: (Boolean) -> Unit,
) {
    val cs = CampusTheme.colorScheme
    val current = state.currentWeek
    val wide = LocalJwLayout.current.widthDp >= 560f
    // 320dp 或大字号下工具栏放不下「本周」胶囊：先让位给周次文字，回本周仍可在周次下拉里点
    val tight = LocalJwLayout.current.widthDp < 360f || LocalDensity.current.fontScale > 1.1f
    val onCurrent = state.selectedWeek == current
    var weekMenu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        CampusListCard(Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onPrev, enabled = state.selectedWeek > 1) {
                    CampusIcon("chevron-left", contentDescription = "上一周")
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    Row(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(CampusTheme.shapes.full)
                            .clickable(role = Role.Button, onClickLabel = "选择周次") { weekMenu = true }
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "第 ${state.selectedWeek} 周",
                            style = CampusTheme.textStyles.navTitle,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(1.dp))
                        CampusIcon("chevron-down", size = 14.dp, tint = cs.onSurfaceVariant, contentDescription = null)
                    }
                    DropdownMenu(expanded = weekMenu, onDismissRequest = { weekMenu = false }) {
                        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                            if (!onCurrent && (current != null || state.term != state.termInfo?.current)) {
                                DropdownMenuItem(text = { Text("返回当前学期") },
                                    onClick = { weekMenu = false; onBackToCurrent() })
                            }
                            for (w in 1..state.maxWeek) {
                                DropdownMenuItem(
                                    text = { Text("第 $w 周" + if (w == current) " · 本周" else "") },
                                    onClick = { weekMenu = false; onSelectWeek(w) },
                                )
                            }
                            if (terms.isNotEmpty()) {
                                HorizontalDivider()
                                terms.forEach { t ->
                                    DropdownMenuItem(
                                        text = { Text(t.title) },
                                        onClick = { weekMenu = false; onSelectTerm(t) },
                                    )
                                }
                            }
                        }
                    }
                }
                if (!tight && (current != null || state.term != state.termInfo?.current)) {
                    CurrentWeekCapsule(
                        onCurrent = onCurrent,
                        estimated = state.weekEstimated,
                        wide = wide,
                        onClick = onBackToCurrent,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                ViewModeToggle(listMode, onListModeChange, wide)
                IconButton(onClick = onNext, enabled = state.selectedWeek < state.maxWeek) {
                    CampusIcon("chevron-right", contentDescription = "下一周")
                }
            }
        }
        // 校历是直接入口；不再埋在带几十个周次的选择器中。状态提示仍保留在同一行。
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "查看校历", onClick = onOpenCalendar)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CampusIcon("calendar-range", size = 17.dp, tint = cs.primary, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("校历", color = cs.primary, style = CampusTheme.textStyles.footnote, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            if (hint != null && !listMode) {
                Text(
                    "$hint ›", color = cs.primary, style = CampusTheme.textStyles.footnote, maxLines = 1,
                    modifier = Modifier.clickable(role = Role.Button, onClickLabel = "查看课程列表") { onListModeChange(true) }
                        .padding(horizontal = 4.dp, vertical = 14.dp),
                )
            }
        }
    }
}

/** 「本周」槽位：在本周时是静态标识，不在本周时是一键回跳，宽度始终一致。 */
@Composable
private fun CurrentWeekCapsule(onCurrent: Boolean, estimated: Boolean, wide: Boolean, onClick: () -> Unit) {
    val cs = CampusTheme.colorScheme
    val label = if (estimated && onCurrent) (if (wide) "本周估算" else "估算") else "本周"
    Box(
        modifier = Modifier
            .widthIn(min = 44.dp)
            .heightIn(min = 48.dp)
            .then(
                if (onCurrent) Modifier
                else Modifier.clip(CampusTheme.shapes.full).clickable(role = Role.Button, onClickLabel = "回到本周", onClick = onClick),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Pill(
            label,
            if (onCurrent) cs.primaryContainer else cs.primary,
            if (onCurrent) cs.onPrimaryContainer else cs.onPrimary,
        )
    }
}

/** 周视图 / 列表切换：两段各自至少 48dp 高，选中段用主色实底 + 加粗文字双重标识。 */
@Composable
private fun ViewModeToggle(listMode: Boolean, onChange: (Boolean) -> Unit, wide: Boolean) {
    Row(
        Modifier.height(52.dp).clip(CampusTheme.shapes.full).background(CampusDefaults.fill()).padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToggleSegment(if (wide) "周视图" else "周", selected = !listMode) { onChange(false) }
        ToggleSegment(if (wide) "列表" else "列", selected = listMode) { onChange(true) }
    }
}

@Composable
private fun ToggleSegment(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = CampusTheme.colorScheme
    Box(
        Modifier
            .fillMaxHeight()
            .widthIn(min = 44.dp)
            .clip(CampusTheme.shapes.full)
            .background(if (selected) cs.primary else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = CampusTheme.textStyles.footnote.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (selected) cs.onPrimary else cs.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun TimetableGrid(
    scale: Float, onScale: (Float) -> Unit, saveScale: () -> Unit, tint: (String) -> String,
    occurrences: List<Occurrence>,
    pendingCount: Int,
    week: Int,
    today: Int,
    monday: LocalDate,
    maxWeek: Int,
    onSwipePrev: () -> Unit,
    onSwipeNext: () -> Unit,
    modifier: Modifier = Modifier,
    onCourseClick: (Occurrence) -> Unit,
    onCourseLongClick: (Occurrence) -> Unit,
    nowMin: Int? = null,
    contextMenu: Occurrence? = null,
    onDismissMenu: () -> Unit = {},
    onMenuAction: (Occurrence, CourseMenuAction) -> Unit = { _, _ -> },
    height: Dp = 520.dp,
) {
    val cs = CampusTheme.colorScheme
    val currentScale = androidx.compose.runtime.rememberUpdatedState(scale)
    val maxPeriod = maxOf(12, occurrences.maxOfOrNull { it.endPeriod } ?: 12)
    val scroll = rememberScrollState()
    val dayNames = listOf("一", "二", "三", "四", "五", "六", "日")

    BoxWithConstraints(modifier.fillMaxWidth().height(height)) {
        // 列宽够放「11/16」才显示月/日；大字体或超窄屏只显示“日”，避免被裁成「11/1」
        val fontScale = LocalDensity.current.fontScale
        val timeColWidth = if (maxWidth >= 560.dp) 36.dp else 28.dp
        val dayColWidth = (maxWidth - timeColWidth) / 7
        val showMonth = dayColWidth >= 38.dp * fontScale
        Column(Modifier.fillMaxSize()) {
            // 表头：星期 + 日期（按学期起点与所选周次推算），今天用主色胶囊突出
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(timeColWidth))
                dayNames.forEachIndexed { idx, name ->
                    val day = idx + 1
                    val date = monday.plusDays(idx.toLong())
                    val isToday = day == today
                    Column(
                        Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            Modifier
                                .clip(CampusTheme.shapes.full)
                                .background(if (isToday) cs.primary else Color.Transparent)
                                .padding(horizontal = 7.dp, vertical = 1.dp),
                        ) {
                            Text(
                                name,
                                style = CampusTheme.textStyles.footnote.copy(
                                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                ),
                                color = if (isToday) cs.onPrimary else cs.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Text(
                            if (showMonth) "${date.monthValue}/${date.dayOfMonth}" else date.dayOfMonth.toString(),
                            style = CampusTheme.textStyles.footnote,
                            color = if (isToday) cs.primary else cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(cs.outlineVariant.copy(alpha = 0.8f)))
            // 网格区域：横向滑动只切周（左右滑），纵向仍由内部滚动浏览节次
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .pointerInput(week, maxWeek) {
                        val threshold = 56.dp.toPx()
                        val slop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var zooming = false
                            var dx = 0f
                            var dy = 0f
                            var decided = false
                            var horizontal = false
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.count { it.pressed } >= 2) {
                                    zooming = true
                                    val ratio = event.calculateZoom()
                                    if (ratio.isFinite()) onScale((currentScale.value * ratio).coerceIn(.85f,1.8f))
                                    event.changes.forEach { it.consume() }
                                    continue
                                }
                                if (zooming) { horizontal = false; saveScale(); break }
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                dx += change.positionChange().x
                                dy += change.positionChange().y
                                if (!decided && (abs(dx) > slop || abs(dy) > slop)) {
                                    decided = true
                                    horizontal = abs(dx) > abs(dy) * 1.25f
                                }
                                if (horizontal) change.consume()
                            }
                            if (horizontal) {
                                when {
                                    dx <= -threshold && week < maxWeek -> onSwipeNext()
                                    dx >= threshold && week > 1 -> onSwipePrev()
                                }
                            }
                        }
                    },
            ) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    // 高度充足时（平板 / 桌面窗口）把节次拉高铺满可视区域；手机保持 56dp 紧凑节高
                    val periodHeight = (maxHeight / maxPeriod).coerceIn(56.dp, 92.dp) * scale
                    val wide = maxWidth >= 560.dp
                    val gridLine = cs.outlineVariant.copy(alpha = 0.5f)
                    val todayTint = cs.primaryContainer.copy(alpha = 0.22f)
                    val lineOffset = if (nowMin != null && today in 1..7) periodOffset(nowMin, periodHeight, maxPeriod) else null
                    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                        Box(Modifier.fillMaxWidth().height(periodHeight * maxPeriod)) {
                            Row(Modifier.fillMaxWidth().height(periodHeight * maxPeriod)) {
                                // 左侧节次号
                                Column(Modifier.width(timeColWidth)) {
                                    for (p in 1..maxPeriod) {
                                        Box(Modifier.height(periodHeight).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                            Text("$p", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                                        }
                                    }
                                }
                                for (day in 1..7) {
                                    Box(Modifier.weight(1f).fillMaxHeight()) {
                                        Column(Modifier.fillMaxSize()) {
                                            for (p in 1..maxPeriod) {
                                                Box(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .height(periodHeight)
                                                        .drawBehind {
                                                            if (day == today) drawRect(todayTint)
                                                            val thin = 0.5.dp.toPx()
                                                            drawLine(gridLine, Offset(size.width, 0f), Offset(size.width, size.height), thin)
                                                            // 第 4、8 节后用略粗的分隔线标出午休 / 晚休边界，不遮挡课格
                                                            val bottom = if (p == 4 || p == 8) 1.5.dp.toPx() else thin
                                                            drawLine(gridLine, Offset(0f, size.height), Offset(size.width, size.height), bottom)
                                                        },
                                                )
                                            }
                                        }
                                        occurrences.filter { it.weekday == day && it.startPeriod > 0 }.forEach { c ->
                                            val col = courseColors(tint(c.name))
                                            val span = (c.endPeriod - c.startPeriod + 1).coerceAtLeast(1)
                                            val top = periodHeight * (c.startPeriod - 1)
                                            val h = periodHeight * span
                                            CourseBlock(c, col, top, h, wide, { onCourseClick(c) }, { onCourseLongClick(c) })
                                        }
                                    }
                                }
                            }
                            // 当前时间指示线：只在看本周且今天在这一周里时出现
                            if (lineOffset != null) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .drawBehind {
                                            val y = lineOffset.toPx()
                                            val x0 = timeColWidth.toPx()
                                            drawLine(cs.primary, Offset(x0, y), Offset(size.width, y), strokeWidth = 1.5.dp.toPx())
                                            drawCircle(
                                                cs.primary,
                                                radius = 4.dp.toPx(),
                                                center = Offset(x0 + dayColWidth.toPx() * (today - 0.5f), y),
                                            )
                                        },
                                )
                            }
                        }
                        JwBottomSpacer()
                    }

                    if (occurrences.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(top = 72.dp), contentAlignment = Alignment.TopCenter) {
                            Text(
                                if (pendingCount == 0) "第 $week 周没有课程安排" else "有时间待定的课程，请查看列表",
                                style = CampusTheme.textStyles.subhead, color = cs.onSurfaceVariant,
                            )
                        }
                    }

                    // 长按浮起菜单：背景压暗、被按的课程块放大浮起、旁侧弹出菜单
                    val menu = contextMenu
                    if (menu != null) {
                        val density = LocalDensity.current
                        val span = (menu.endPeriod - menu.startPeriod + 1).coerceAtLeast(1)
                        val blockX = timeColWidth + dayColWidth * (menu.weekday - 1)
                        val blockY = periodHeight * (menu.startPeriod - 1)
                        val blockH = periodHeight * span
                        val menuWidth = 176.dp
                        val menuHeight = 48.dp * CourseMenuAction.entries.size + 8.dp
                        val placeLeft = blockX + dayColWidth + menuWidth + 12.dp > maxWidth
                        val menuX = if (placeLeft) (blockX - menuWidth - 8.dp).coerceAtLeast(4.dp) else blockX + dayColWidth + 8.dp
                        val menuY = (blockY + blockH / 2 - menuHeight / 2)
                            .coerceIn(8.dp, (maxHeight - menuHeight - 8.dp).coerceAtLeast(8.dp))
                        val scrollDp = with(density) { scroll.value.toDp() }
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(cs.scrim.copy(alpha = 0.32f))
                                .clickable(role = Role.Button, onClickLabel = "关闭菜单", onClick = onDismissMenu),
                        )
                        val lifted = courseColors(tint(menu.name))
                        Column(
                            Modifier
                                .offset(x = blockX, y = blockY - scrollDp)
                                .width(dayColWidth)
                                .height(blockH)
                                .padding(horizontal = 1.dp, vertical = 2.dp)
                                .graphicsLayer { scaleX = 1.03f; scaleY = 1.03f }
                                .shadow(12.dp, CampusTheme.shapes.small)
                                .clip(CampusTheme.shapes.small)
                                .background(lifted.bg)
                                .padding(horizontal = 3.dp, vertical = 3.dp),
                        ) {
                            CourseBlockContent(menu, lifted, wide = false, height = blockH)
                        }
                        Column(
                            Modifier
                                .offset(x = menuX, y = menuY - scrollDp)
                                .width(menuWidth)
                                .shadow(18.dp, CampusTheme.shapes.medium)
                                .clip(CampusTheme.shapes.medium)
                                .background(cs.surface)
                                .padding(vertical = 4.dp),
                        ) {
                            CourseMenuAction.entries.forEach { action ->
                                val destructive = action == CourseMenuAction.CANCEL
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable(role = Role.Button, onClick = { onMenuAction(menu, action) })
                                        .padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CampusIcon(
                                        action.icon,
                                        size = 18.dp,
                                        tint = if (destructive) cs.error else cs.onSurface,
                                        contentDescription = null,
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        action.label,
                                        style = JwText.body(),
                                        color = if (destructive) cs.error else cs.onSurface,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 把「现在几点」映射到 12 节网格里的纵向位置。
 * 课间按上下两节的边界线性插值；早于第 1 节或晚于第 12 节时不画线。
 */
private fun periodOffset(nowMin: Int, periodHeight: Dp, maxPeriod: Int): Dp? {
    val timedPeriods = (1..maxPeriod).takeWhile { PeriodClock.hasTimes(it, it) }
    if (timedPeriods.isEmpty() || nowMin < PeriodClock.startMin(1) || nowMin > PeriodClock.endMin(timedPeriods.last())) return null
    for (p in timedPeriods) {
        val start = PeriodClock.startMin(p)
        val end = PeriodClock.endMin(p)
        if (nowMin in start..end) {
            val fraction = if (end > start) (nowMin - start).toFloat() / (end - start).toFloat() else 0f
            return periodHeight * (p - 1 + fraction)
        }
        if (p < timedPeriods.last()) {
            val nextStart = PeriodClock.startMin(p + 1)
            if (nowMin in (end + 1) until nextStart) {
                val fraction = (nowMin - end).toFloat() / (nextStart - end).toFloat()
                return periodHeight * (p - 1 + fraction)
            }
        }
    }
    return null
}

/** 课程块：课程名优先、教室其次；窄列只给教室一行，保证课程名不被挤掉。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CourseBlock(
    c: Occurrence,
    col: CourseColors,
    top: Dp,
    height: Dp,
    wide: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .offset(y = top)
            .fillMaxWidth()
            .height(height)
            .padding(horizontal = 1.dp, vertical = 2.dp)
            .clip(CampusTheme.shapes.small)
            .background(col.bg)
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = if (wide) 8.dp else 3.dp, vertical = if (wide) 6.dp else 3.dp),
    ) {
        CourseBlockContent(c, col, wide, height)
    }
}

/** 课程块内容：长按浮起的幽灵块复用同一份排版，保证「浮起来的就是原来那块」。 */
@Composable
private fun CourseBlockContent(c: Occurrence, col: CourseColors, wide: Boolean, height: Dp) {
    // 教务返回的房间号常带空格（如「教 1-101」），去掉后更紧凑、完整
    val room = c.room.ifEmpty { c.campus }.replace(Regex("\\s+"), "")
    // 窄列按块高分配行数：两节以上的块给课程名 3 行，单节块只给 2 行，避免把教室挤掉
    val tall = height >= 100.dp
    Text(
        c.name,
        style = CampusTheme.textStyles.footnote.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = if (wide) 13.sp else 11.sp,
            lineHeight = if (wide) 17.sp else 14.sp,
        ),
        color = col.fg,
        maxLines = if (wide) 3 else if (tall) 3 else 2,
        overflow = TextOverflow.Ellipsis,
    )
    if (room.isNotEmpty()) {
        Text(
            room,
            style = CampusTheme.textStyles.footnote.copy(
                fontWeight = FontWeight.Medium,
                fontSize = if (wide) 12.sp else 10.sp,
                lineHeight = if (wide) 16.sp else 13.sp,
            ),
            color = col.fg,
            maxLines = if (wide) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp),
        )
    }
    if (c.source != Occurrence.SOURCE_OFFICIAL) {
        Text(
            if (c.source == Occurrence.SOURCE_MOVED) "调课" else "补课",
            style = CampusTheme.textStyles.footnote.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
            color = col.fg,
            maxLines = 1,
        )
    }
    if (wide && c.teacher.isNotEmpty()) {
        Text(
            c.teacher,
            style = CampusTheme.textStyles.footnote,
            color = col.fg.copy(alpha = 0.85f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun TimetableList(
    occurrences: List<Occurrence>,
    unscheduled: List<com.hebeu.jw.data.model.CourseSession>,
    week: Int,
    modifier: Modifier = Modifier,
    onCourseClick: (Occurrence) -> Unit,
) {
    if (occurrences.isEmpty() && unscheduled.isEmpty()) {
        EmptyView("第 $week 周没有课程安排")
        return
    }
    Column(modifier) {
        if (unscheduled.isNotEmpty()) UnscheduledCourses(unscheduled) { }
        for (day in 1..7) {
            val list = occurrences.filter { it.weekday == day }.sortedBy { it.startPeriod }
            if (list.isNotEmpty()) {
                CampusListSection(header = "${weekdayName(day)} · ${list.size} 节") {
                    list.forEach { c ->
                        CampusListRow(
                            title = c.name + if (c.source != Occurrence.SOURCE_OFFICIAL) (if (c.source == Occurrence.SOURCE_MOVED) " · 调课" else " · 补课") else "",
                            subtitle = listOfNotNull(
                                c.room.takeIf { it.isNotEmpty() }?.let { "教室 $it" },
                                c.teacher.takeIf { it.isNotEmpty() },
                            ).joinToString(" · ").ifEmpty { c.date.let { "${it.monthValue}月${it.dayOfMonth}日" } },
                            value = c.periodText,
                            onClick = { onCourseClick(c) },
                            chevron = true,
                        )
                    }
                }
            }
        }
        JwBottomSpacer()
    }
}

internal fun overlappingWith(all: List<Occurrence>, selected: Occurrence): List<Occurrence> =
    all.filter { it.date == selected.date && it.startPeriod <= selected.endPeriod && it.endPeriod >= selected.startPeriod }

private fun unscheduledCourses(data: ScheduleData, week: Int) =
    data.practical.filter { (it.startPeriod <= 0 || it.weekday !in 1..7) && week in it.weeks } +
        (data.sessions + data.practical).filter { it.weeks.isEmpty() }

@Composable
private fun UnscheduledCourses(courses: List<com.hebeu.jw.data.model.CourseSession>, onClick: (com.hebeu.jw.data.model.CourseSession) -> Unit) {
    CampusListSection(header = "周次或节次待确认") {
        courses.forEach { c ->
            val timing = if (c.weeks.isEmpty()) c.weeksRaw.ifBlank { "周次待确认" } else c.weeksRaw + " · 节次待确认"
            CampusListRow(
                title = c.name,
                subtitle = listOf(timing, c.room).filter(String::isNotBlank).joinToString(" · "),
                chevron = false,
                onClick = { onClick(c) },
            )
        }
    }
}

@Composable
private fun AdjustDialog(occ: Occurrence, vm: MainViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = CampusTheme.colorScheme
    var date by rememberSaveable { mutableStateOf(occ.date) }
    var start by rememberSaveable { mutableStateOf(occ.startPeriod.toString()) }
    var end by rememberSaveable { mutableStateOf(occ.endPeriod.toString()) }
    var room by rememberSaveable { mutableStateOf(occ.room) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = cs.surface,
        title = { Text("调整上课时间", style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${occ.name}\n原时间：${occ.date.monthValue}月${occ.date.dayOfMonth}日 第${occ.startPeriod}-${occ.endPeriod}节 ${occ.room}",
                    style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "目标日期：${date.monthValue}月${date.dayOfMonth}日 ${weekdayName(date.dayOfWeek.value)}",
                        style = CampusTheme.textStyles.body, color = cs.onSurface, modifier = Modifier.weight(1f),
                    )
                    JwTextAction("选日期", onClick = {
                        DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d); error = null },
                            date.year, date.monthValue - 1, date.dayOfMonth).show()
                    })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CampusTextField(value = start, onValueChange = { start = it.filter(Char::isDigit).take(2); error = null },
                        placeholder = "开始节", singleLine = true, modifier = Modifier.weight(1f))
                    CampusTextField(value = end, onValueChange = { end = it.filter(Char::isDigit).take(2); error = null },
                        placeholder = "结束节", singleLine = true, modifier = Modifier.weight(1f))
                }
                CampusTextField(value = room, onValueChange = { room = it.take(40) }, placeholder = "教室（选填）", singleLine = true)
                Text("只改本次课，只影响本机；确认后首页、课表、提醒与导出同步更新。", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                error?.let { Text(it, style = CampusTheme.textStyles.footnote, color = cs.error) }
            }
        },
        confirmButton = {
            JwTextAction("保存调整", onClick = {
                val s = start.toIntOrNull()
                val e = end.toIntOrNull()
                if (s == null || e == null) {
                    error = "请输入节次数字"
                    return@JwTextAction
                }
                val err = vm.moveOccurrence(occ, date, s, e, room.trim().ifEmpty { null })
                if (err != null) error = err else onDismiss()
            })
        },
        dismissButton = { JwTextAction("取消", onClick = onDismiss) },
    )
}

@Composable
private fun MakeupDialog(vm: MainViewModel, defaultDate: LocalDate, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val cs = CampusTheme.colorScheme
    var name by rememberSaveable { mutableStateOf("") }
    var teacher by rememberSaveable { mutableStateOf("") }
    var room by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(defaultDate) }
    var start by rememberSaveable { mutableStateOf("1") }
    var end by rememberSaveable { mutableStateOf("2") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = cs.surface,
        title = { Text("添加补课", style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CampusTextField(value = name, onValueChange = { name = it.take(60); error = null }, placeholder = "课程名称（必填）", singleLine = true)
                CampusTextField(value = teacher, onValueChange = { teacher = it.take(30) }, placeholder = "教师（选填）", singleLine = true)
                CampusTextField(value = room, onValueChange = { room = it.take(40) }, placeholder = "教室（选填）", singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("日期：${date.monthValue}月${date.dayOfMonth}日 ${weekdayName(date.dayOfWeek.value)}", style = CampusTheme.textStyles.body, color = cs.onSurface, modifier = Modifier.weight(1f))
                    JwTextAction("选日期", onClick = {
                        DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d); error = null },
                            date.year, date.monthValue - 1, date.dayOfMonth).show()
                    })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CampusTextField(value = start, onValueChange = { start = it.filter(Char::isDigit).take(2); error = null }, placeholder = "开始节", singleLine = true, modifier = Modifier.weight(1f))
                    CampusTextField(value = end, onValueChange = { end = it.filter(Char::isDigit).take(2); error = null }, placeholder = "结束节", singleLine = true, modifier = Modifier.weight(1f))
                }
                Text("补课只加入本机课表，不写回教务。", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                error?.let { Text(it, style = CampusTheme.textStyles.footnote, color = cs.error) }
            }
        },
        confirmButton = {
            JwTextAction("添加补课", onClick = {
                val s = start.toIntOrNull()
                val e = end.toIntOrNull()
                if (s == null || e == null) {
                    error = "请输入节次数字"
                    return@JwTextAction
                }
                val err = vm.addMakeup(name, teacher, room, date, s, e)
                if (err != null) error = err else onDismiss()
            })
        },
        dismissButton = { JwTextAction("取消", onClick = onDismiss) },
    )
}

@Composable
private fun EditsDialog(
    edits: List<ScheduleEdit>,
    onDismiss: () -> Unit,
    onUndo: (String) -> Unit,
    onRestore: (String) -> Unit,
) {
    val cs = CampusTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = cs.surface,
        title = { Text("调整记录", style = CampusTheme.textStyles.titleLarge, color = cs.onSurface) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (edits.isEmpty()) {
                    Text("还没有本地调整。长按课程块或打开课程详情可调整时间、停课；右上角「添加」可补课。", color = cs.onSurfaceVariant)
                } else {
                    edits.sortedByDescending { it.createdAt }.forEach { edit ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(ScheduleResolver.describe(edit), style = CampusTheme.textStyles.body, color = cs.onSurface)
                                Text(if (edit.undone) "已撤销" else "生效中 · 只影响本机", style = CampusTheme.textStyles.footnote, color = if (edit.undone) cs.onSurfaceVariant else cs.primary)
                            }
                            JwTextAction(if (edit.undone) "恢复" else "撤销", onClick = {
                                if (edit.undone) onRestore(edit.id) else onUndo(edit.id)
                            })
                        }
                    }
                }
                Text("停课保留可恢复记录；补课独立添加；撤销后首页、课表、提醒与导出同步恢复。", style = CampusTheme.textStyles.footnote, color = cs.onSurfaceVariant)
            }
        },
        confirmButton = { JwTextAction("关闭", onClick = onDismiss) },
    )
}
