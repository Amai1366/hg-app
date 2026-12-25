// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.*
import com.hebeu.jw.schedule.Occurrence
import com.hebeu.jw.schedule.ScheduleEdit
import com.hebeu.jw.schedule.ScheduleResolver
import com.hebeu.jw.todo.TodoItem
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class DayPart(val label: String, val from: Int, val until: Int) {
    ALL("一天", 0, 1440), MORNING("上午", 0, 720), AFTERNOON("下午", 720, 1080), EVENING("晚上", 1080, 1440),
}

internal data class DayPlanRequest(val day: LocalDate, val part: DayPart = DayPart.ALL, val review: Boolean = false, val reserved: List<IntRange> = emptyList())
internal data class PlanInputs(
    val terms: LoadResult<TermInfo>,
    val courses: LoadResult<ScheduleData>,
    val exams: LoadResult<List<ExamItem>>,
    val edits: List<ScheduleEdit>,
    val todos: List<TodoItem>,
    val memory: String = "",
)

private data class Fixed(val start: Int, val end: Int, val title: String, val detail: String)
private data class NextStep(val title: String, val detail: String, val minutes: Int, val before: LocalDateTime?, val existing: TodoItem? = null)
private val dateAndTime = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)
private val shortDay = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)
private fun hm(m: Int) = "%02d:%02d".format(Locale.ROOT, m / 60, m % 60)
internal fun examDay(item: ExamItem): LocalDate? = runCatching {
    val m = Regex("""(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})""").find(item.date.ifBlank { item.time }) ?: return null
    LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
}.getOrNull()
private fun minutes(clock: String): Int? = runCatching {
    val m = Regex("""^(\d{1,2}):(\d{2})(?::\d{2})?$""").matchEntire(clock.trim()) ?: return null
    LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt()).toSecondOfDay() / 60
}.getOrNull()
private fun LoadResult<*>.label() = when (this) {
    is LoadResult.Err -> "未取得"
    is LoadResult.Ok -> (if (source?.startsWith("demo:") == true) "演示" else if (fromCache) "缓存" else "教务记录") +
        (if (updatedAt > 0) " " + Instant.ofEpochMilli(updatedAt).atZone(SCHOOL_ZONE).format(dateAndTime) else "") +
        (if (warning != null) "（待核实）" else "")
}

/** The time blocks below are proposals, not school records. Nothing is persisted or sent to a model. */
internal fun buildDayPlan(request: DayPlanRequest, input: PlanInputs, now: LocalDateTime): Answer {
    val (day, part, review) = request
    val today = now.toLocalDate()
    val floor = maxOf(part.from, if (day == today) (now.toLocalTime().toSecondOfDay() + 59) / 60 else 0)
    val ceiling = part.until
    val info = (input.terms as? LoadResult.Ok)?.data
    val timetable = (input.courses as? LoadResult.Ok)?.data
    val examRows = (input.exams as? LoadResult.Ok)?.data
    val issues = linkedSetOf<String>()
    val fixed = mutableListOf<Fixed>()
    val untimed = mutableListOf<AnswerItem>()
    val weekBase = info?.weekAsOf ?: today
    val week = timetable?.let { ScheduleResolver.weekOf(it.term, day, info?.currentWeek, weekBase) }
    if (info == null || info.termEstimated || info.currentWeek == null || info.weekEstimated) issues += "学期或教学周待核对"
    if (timetable == null) issues += "未取得课表"
    else if (info == null || info.current != timetable.term || week == null || week !in 1..timetable.maxWeek) {
        issues += "该日不在可核对的学期内"
    } else {
        val unresolved = (timetable.sessions + timetable.practical).any {
            (it.weekday == day.dayOfWeek.value || it.weekday !in 1..7) && (it.weeks.isEmpty() || week in it.weeks) &&
                (it.weeks.isEmpty() || it.weekday !in 1..7 || !PeriodClock.hasTimes(it.startPeriod, it.endPeriod))
        }
        if (timetable.partialForChanges || unresolved) issues += "部分课程日期或节次不完整"
        val occurrences = ScheduleResolver.occurrencesOn(timetable, day, info.currentWeek, weekBase, input.edits)
        for (c in occurrences) {
            if (!PeriodClock.hasTimes(c.startPeriod, c.endPeriod)) {
                issues += "部分课程时段不明确"
                untimed += AnswerItem(c.name, "课程 · 时段待核对")
            } else fixed += Fixed(PeriodClock.startMin(c.startPeriod), PeriodClock.endMin(c.endPeriod), c.name,
                listOf("课程", c.periodText, c.room, if (c.source != Occurrence.SOURCE_OFFICIAL) "本地调整" else "")
                    .filter(String::isNotBlank).joinToString(" · "))
        }
    }
    if (examRows == null) issues += "未取得考试安排"
    for (e in examRows.orEmpty()) {
        val date = examDay(e)
        if (date == null) { issues += "有考试尚未定日期"; continue }
        if (date != day) continue
        val a = minutes(e.startTime)
        val b = minutes(e.endTime)
        if (a == null || b == null || b <= a) {
            issues += "当天有考试时段待定"
            untimed += AnswerItem(e.courseName, "考试 · " + (a?.let { hm(it) + " 开始，结束待定" } ?: "时间待核对"))
        } else fixed += Fixed(a,b,e.courseName,listOf("考试",e.room).filter(String::isNotBlank).joinToString(" · "))
    }
    if ((input.terms as? LoadResult.Ok)?.warning != null || (input.courses as? LoadResult.Ok)?.warning != null ||
        (input.exams as? LoadResult.Ok)?.warning != null) issues += "教务来源有未核实数据"

    val fixedInView = fixed.filter { it.end > floor && it.start < ceiling }.sortedBy { it.start }
    val candidates = mutableListOf<NextStep>()
    val deadlines = mutableListOf<Pair<TodoItem,LocalDateTime>>()
    val todoList = input.todos.filterNot { it.done }
    val dated = todoList.mapNotNull { t ->
        t.dueAt?.let { t to Instant.ofEpochMilli(it).atZone(SCHOOL_ZONE).toLocalDateTime() }
    }.sortedBy { it.second }
    for ((t,due) in dated) {
        if (due.toLocalDate() == day && due.toLocalTime().toSecondOfDay()/60 in part.from until ceiling) deadlines += t to due
        if (t.studyMinutes > 0) continue
        if (due.toLocalDate() in day..day.plusDays(7) && due > now && due > day.atStartOfDay().plusMinutes(floor.toLong())) {
            candidates += NextStep("推进「${t.title}」", "先完成一小段，留时间检查提交 · ${due.format(dateAndTime)} 截止",25,due)
        }
    }
    val nextExam = examRows.orEmpty().mapNotNull { e -> examDay(e)?.let { Triple(it,minutes(e.startTime),e) } }
        .filter { (d,min,_) -> d in day..day.plusDays(30) && (d > day || min != null && min > floor) }
        .minWithOrNull(compareBy<Triple<LocalDate,Int?,ExamItem>> { it.first }.thenBy { it.second ?: 1440 })
    if (nextExam != null) {
        val (d,start,e) = nextExam
        candidates += NextStep("复习「${e.courseName}」","闭卷回忆要点，再做两道错题 · ${d.format(shortDay)}考试",
            30, d.atStartOfDay().plusMinutes((start ?: 0).toLong()))
    }
    val overdue = dated.filter { (t, due) -> due < now && t.studyMinutes==0 }
    val moved = dated.filter { (task,due) ->
        val start = due.toLocalTime().toSecondOfDay()/60
        task.studyMinutes>0 && (due.plusMinutes(task.studyMinutes.toLong()) < now ||
            due.toLocalDate()==day && request.reserved.any { start<=it.last && start+task.studyMinutes>it.first })
    }
    moved.forEach { (task,_) ->
        candidates += NextStep(task.title, "调整已有学习待办 · 确认后移动原项",task.studyMinutes,null,task)
    }
    val firstLate = overdue.firstOrNull()
    val extra = when {
        firstLate != null -> NextStep("核对「${firstLate.first.title}」", "已过记录截止时间；先确认能否补交", 15, null)
        todoList.any { it.dueAt == null } -> todoList.first { it.dueAt == null }.let {
            NextStep("推进「${it.title}」","本机待办未设截止 · 先完成一个小步骤",25,null) }
        else -> null
    }
    val focus = input.memory.split(Regex("[，。；,\\n]")).map { it.trim() }
        .firstOrNull { Regex("薄弱|较差|比较差|目标|备考|准备|优先|四级|六级").containsMatchIn(it) }
    if (focus != null) candidates += NextStep("专项练习「${focus.take(32)}」","来自学习记忆 · 先自测再纠错",25,null)
    val ordered = candidates.sortedWith(compareBy<NextStep> { it.before ?: LocalDateTime.MAX }.thenBy { it.title }).toMutableList()
    // If a review was explicitly requested reserve a slot, without displacing the earliest due task.
    if (review && nextExam != null) {
        val index = ordered.indexOfFirst { it.title.startsWith("复习「") }
        if (index > 1) ordered.add(1, ordered.removeAt(index))
    }
    if (extra != null) ordered += extra
    if (ordered.isEmpty()) {
        ordered += NextStep(if (review) "自选一门课做一轮回顾" else "给自己留一段机动时间",
            if (review) "自主练习：先列三个薄弱点，再选一个复习" else "没有查到近期截止或已定考试；可休息，也可选一件自己的事", 25,null)
    }

    // Keep lunch, dinner, travel time and the late evening free; never propose a passed time today.
    val busy = fixed.map { (it.start - 10) until (it.end + 10) }.toMutableList()
    for ((t,due) in dated) {
        if (t.studyMinutes<=0 || due.toLocalDate()!=day) continue
        val start = due.toLocalTime().toSecondOfDay()/60
        busy.add(start until start+t.studyMinutes+10)
    }
    busy.addAll(request.reserved)
    val wake = AssistantRules.wakeMinute(input.memory)
    if (wake > 0) busy.add(0 until wake)
    val proposals = mutableListOf<Draft>()
    val windows = listOf(8*60 until 12*60, 14*60 until 18*60, 19*60 until 21*60+30)
    val steps = mutableListOf<AnswerItem>()
    val alternatives = mutableListOf<AnswerItem>()
    for (candidate in ordered.distinctBy { it.title }.take(5)) {
        if (steps.size >= 2) break
        if (candidate.existing==null && dated.any { (task,due) ->
                task.studyMinutes>0 && due.toLocalDate()==day && task.title=="学习 · ${candidate.title}".take(60)
            }) continue
        val latest = candidate.before?.takeIf { it.toLocalDate() == day }?.toLocalTime()?.toSecondOfDay()?.div(60)?.minus(5) ?: ceiling
        val begin = if (issues.isNotEmpty()) null else windows.firstNotNullOfOrNull { w ->
            val lo = ((maxOf(floor, w.first) + 4) / 5)*5
            val hi = minOf(latest,ceiling,w.last+1) - candidate.minutes
            (lo..hi step 5).firstOrNull { start -> busy.none { start <= it.last && start + candidate.minutes > it.first } }
        }
        if (begin != null) {
            proposals += Draft(candidate.existing?.title ?: "学习 · ${candidate.title}".take(60),day,LocalTime.ofSecondOfDay(begin*60L),
                reschedule=candidate.existing, studyMinutes=candidate.minutes, note=candidate.existing?.note ?: "学习 ${candidate.minutes} 分钟 · ${candidate.detail}")
            steps += AnswerItem(candidate.title, candidate.detail, "建议 ${hm(begin)}–${hm(begin + candidate.minutes)}")
            busy += begin until (begin+candidate.minutes+10)
        } else alternatives += AnswerItem(candidate.title, candidate.detail, "建议 · 不指定时间")
    }
    val suggestions = steps + alternatives.take(2-steps.size)
    val fixedItems = fixedInView.map { AnswerItem(it.title,it.detail, "${hm(it.start)}–${hm(it.end)}") }
    val dueItems = deadlines.map { (t,due) -> AnswerItem(t.title, if (t.studyMinutes>0) "已采用 · 学习 ${t.studyMinutes} 分钟" else if (due < now) "本机待办 · 已逾期" else "本机待办 · 截止",
        due.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))) }
    val title = "${day.format(shortDay)}${WEEKDAY_NAMES[day.dayOfWeek.value-1]} · " +
        (if (part == DayPart.ALL) "" else part.label) + if (review) "复习计划" else "行动计划"
    val firstEvent = fixedInView.firstOrNull()
    val summary = listOfNotNull(
        request.reserved.takeIf { it.isNotEmpty() }?.joinToString("、",prefix="避开 ") { "${hm(it.first)}–${hm(it.last+1)}" },
        if (wake>0) "${hm(wake)} 后安排学习" else null,if (day == today) "从现在起" else null,
        firstEvent?.let { "${hm(it.start)} ${it.title}" }, "已读安排 ${fixedItems.size} 项","到期事项 ${dueItems.size} 项").joinToString(" · ")
    val clash = fixedInView.zipWithNext().firstOrNull { (a,b) -> b.start < a.end }
    val source = "课表：${input.courses.label()}（含本地调补课，钟点按节次换算）；考试：${input.exams.label()}；待办：本机未完成记录。"
    val qualifier = when {
        issues.isNotEmpty() -> issues.joinToString("、") + "，不推算空档。"
        steps.isEmpty() -> "在所查剩余时段未找到合适的连续空档，不强塞时间。"
        else -> "建议时间仅避开已知安排，未写入日程。"
    }
    val items = suggestions + dueItems + fixedItems + untimed
    val caution = listOfNotNull(clash?.let { (a,b) -> "「${a.title}」与「${b.title}」时段重叠，先核对。" }, qualifier,
        "使用缓存，可能有新调课或考试。".takeIf { (input.terms as? LoadResult.Ok)?.fromCache == true ||
                (input.courses as? LoadResult.Ok)?.fromCache == true || (input.exams as? LoadResult.Ok)?.fromCache == true },
        "未列入的私事和临时通知仍需自行核对。".takeIf { fixed.isEmpty() },
        "有 ${overdue.size} 项本机待办已逾期。".takeIf { overdue.isNotEmpty() }).joinToString(" ")
    val body = (listOf(title,summary,source) + items.map { listOfNotNull(it.value,it.title,it.detail).joinToString(" · ") } + caution).joinToString("\n")
    return Answer(title, facts=listOf(Fact(Source.SERVICES, body, "本机只读规划", presentation=AnswerPresentation(title,summary,items,caution=caution))),
        proposals=proposals, dayPlan=request, localAction="查看作业待办" to "todos")
}
