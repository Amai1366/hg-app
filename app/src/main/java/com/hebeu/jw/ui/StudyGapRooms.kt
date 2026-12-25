package com.hebeu.jw.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hebeu.jw.assistant.RoomSemantics
import com.hebeu.jw.data.model.*
import com.hebeu.jw.ui.components.*
import com.hebeu.jw.ui.kit.*
import java.time.LocalDateTime
import java.time.Instant
import java.time.format.DateTimeFormatter

/** Standalone route: a prefilled query is shown before any room lookup is sent. */
@Composable
internal fun StudyGapRooms(vm: MainViewModel, onBack: () -> Unit, onOpenTask: ((String) -> Unit)?, onManual: () -> Unit) {
    val home by vm.home.collectAsStateWithLifecycle()
    val exams by vm.exams.collectAsStateWithLifecycle()
    val todos by vm.todos.collectAsStateWithLifecycle()
    val state by vm.rooms.collectAsStateWithLifecycle()
    val options by vm.roomOptions.collectAsStateWithLifecycle()
    var clock by remember { mutableStateOf(LocalDateTime.now(SCHOOL_ZONE)) }
    VisibleRefresh(interval = 30_000) { clock = LocalDateTime.now(SCHOOL_ZONE) }
    val gap = studyRoomGap(home, exams, clock.toLocalDate(), clock.hour * 60 + clock.minute)
    val term = home.term
    CampusCompactTitleScaffold("课间去自习", subtitle = "按已同步的课表和考试安排",
        navigationIcon = { CampusBackButton(onClick = onBack) }) {
        if (gap == null || term == null) {
            Banner("现在没有可确认的完整空闲节次，可自行选择条件查询。", BannerKind.INFO)
            CampusListRow("手动选择日期和节次", chevron = true, onClick = onManual)
            return@CampusCompactTitleScaffold
        }
        val ident = "${term.key}:${gap.date}:${gap.week}:${gap.periods}"
        var requested by rememberSaveable(ident) { mutableStateOf(false) }
        var limit by rememberSaveable(ident) { mutableIntStateOf(30) }
        val q = RoomQuery(term, gap.week, gap.date.dayOfWeek.value, gap.periods)
        val p = gap.periods
        val span = if (p.size == 1) "第${p.first()}节" else "第${p.first()}–${p.last()}节"
        val times = "${PeriodClock.timeText(PeriodClock.startMin(p.first()))}–${PeriodClock.timeText(PeriodClock.endMin(p.last()))}"
        CampusListSection(header = "查询条件", footer = "只比较所列教学节次；临时占用以现场为准。") {
            CampusListRow("${gap.date} · ${weekdayName(q.weekday)} · 第${q.week}周", subtitle = "$span  $times")
            CampusListRow("修改日期、节次或校区", chevron = true, onClick = onManual)
        }
        var requestedCampuses by remember(ident) { mutableStateOf<List<RoomOption>?>(null) }
        val busy = requested && state.query == q && state.loading
        fun request() {
            requested = true
            requestedCampuses = options.campuses
            vm.prepareRooms()
            vm.loadRooms(q, force = true)
        }
        // If the first options request completed after lookup, retry once with the actual campuses.
        LaunchedEffect(requested, options.campuses, q) {
            if (requested && options.campuses.isNotEmpty() && requestedCampuses != options.campuses) {
                requestedCampuses = options.campuses
                vm.loadRooms(q)
            }
        }
        CampusButton(onClick = ::request, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "正在核对每一节…" else if (requested) "重新查询" else "查询这些节次")
        }
        if (requested && state.query == q) {
            state.warning?.let { Banner(it, BannerKind.WARNING) }
            val error = state.error
            when {
                state.loading -> LoadingView("正在核对空教室…")
                error != null -> ErrorView(error, onRetry = ::request)
                else -> {
                    val rooms = state.rooms.map { room ->
                        options.buildings.firstOrNull { it.value == room.building }?.let { room.copy(building = it.label) } ?: room
                    }
                    fun nearNext(room: FreeRoom): Boolean = gap.preferredBuilding.isNotBlank() &&
                        gap.preferredCampus.isNotBlank() && RoomSemantics.campus(room.campus) == gap.preferredCampus &&
                        RoomSemantics.matchesBuilding(room, gap.preferredBuilding)
                    val ranked = rooms.sortedByDescending(::nearNext)
                    val at = if (state.updatedAt > 0) Instant.ofEpochMilli(state.updatedAt).atZone(SCHOOL_ZONE)
                        .format(DateTimeFormatter.ofPattern("MM-dd HH:mm")) else "时间未知"
                    val source = when {
                        state.warning?.startsWith("刷新失败") == true -> "上次成功结果"
                        state.fromCache -> "含缓存"
                        state.warning != null -> "部分结果"
                        else -> "本次查询"
                    }
                    val order = if (ranked.firstOrNull()?.let(::nearNext) == true) " · 下节课同楼优先" else ""
                    val action = suggestGapAction(gap, ranked, todos, LocalDateTime.now(SCHOOL_ZONE), state, term.key)
                    if (action != null) CampusListSection(header = "课间可以做什么",
                        footer = "按课表、考试与刚查到的同校区空教室推荐；未创建待办，实际路程和占用以现场为准。") {
                        CampusListRow("${PeriodClock.timeText(action.start)}–${PeriodClock.timeText(action.end)} · ${action.room.name}",
                            subtitle = "留 ${action.end - action.start} 分钟做「${action.task.title}」")
                        if (onOpenTask != null) CampusListButton("查看这项作业", { onOpenTask(action.task.id) })
                    }
                    CampusListSection(header = "全时段均空闲 · ${ranked.size} 间", footer = "$source · 数据时间 $at$order") {
                        if (ranked.isEmpty()) CampusListRow("所查范围内未找到", subtitle = "可以缩短时段或更改条件", onClick = onManual)
                        ranked.take(limit).forEach { r ->
                            CampusListRow(r.name, subtitle = listOf(r.campus, r.building).filter { it.isNotBlank() }.joinToString(" · "),
                                value = r.seats.takeIf { it.isNotEmpty() }?.let { "$it 座" })
                        }
                        if (ranked.size > limit) CampusListRow("再看 30 间", onClick = { limit += 30 })
                    }
                }
            }
        }
    }
}
