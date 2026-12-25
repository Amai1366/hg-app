package com.hebeu.jw.assistant

import com.hebeu.jw.card.CardState
import com.hebeu.jw.data.ServiceDirectory
import com.hebeu.jw.data.model.*
import com.hebeu.jw.data.parse.computeStats
import com.hebeu.jw.data.repo.JwRepository
import com.hebeu.jw.parcel.ParcelSummary
import com.hebeu.jw.power.PowerUiState
import com.hebeu.jw.power.formatMilli
import com.hebeu.jw.schedule.ScheduleEdit
import com.hebeu.jw.schedule.ScheduleResolver
import com.hebeu.jw.todo.TodoItem
import com.hebeu.jw.ui.RoomsUiState
import com.hebeu.jw.ui.mergeRoomResults
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*

internal data class Fact(val source: Source, val body: String, val status: String = "", val scope: String = "", val recordId: String = "",
    val presentation: AnswerPresentation? = null) {
    val available get() = status != "不可用"
    fun render() = listOf(recordId, source.label, scope.removePrefix(source.label).removePrefix(" · "), status)
        .filter(String::isNotBlank).joinToString(" · ") + "\n" + body
}

internal data class MakeupContext(val schedule: ScheduleData, val week: Int?, val today: LocalDate) {
    fun conflicts(draft: Draft, edits: List<ScheduleEdit>): String {
        val date = draft.date ?: return ""
        val time = draft.time?.let { it.hour * 60 + it.minute }
        val hits = ScheduleResolver.occurrencesOn(schedule, date, week, today, edits).filter { c ->
            when {
                draft.periods != null -> draft.periods.first <= c.endPeriod && draft.periods.last >= c.startPeriod
                time != null -> time in PeriodClock.startMin(c.startPeriod) until PeriodClock.endMin(c.endPeriod)
                else -> false
            }
        }
        if (hits.isEmpty()) return ""
        return "\n时间重叠 · " + hits.joinToString("、") { "${it.name} ${it.periodText}" } + "。确认后将同时保留。"
    }
}

private fun stamp(at: Long) = Instant.ofEpochMilli(at).atZone(SCHOOL_ZONE).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

internal fun taskText(items: List<TodoItem>, query: Query, question: String, now: LocalDateTime): String {
    val mode = query.mode ?: when {
        "已完成" in question && "未完成" !in question -> "completed"
        "逾期" in question -> "overdue"
        "作业" in question && "待办" !in question -> "homework"
        else -> "pending"
    }
    val filtered = items.filter {
        val due = it.dueAt?.let { at -> Instant.ofEpochMilli(at).atZone(SCHOOL_ZONE).toLocalDateTime() }
        val matchesMode = when (mode) {
            "all" -> true
            "completed" -> it.done
            "overdue" -> !it.done && due != null && due < now
            "homework" -> !it.done && (it.isHomework || "作业" in it.title)
            else -> !it.done
        }
        matchesMode && (query.date == null || due != null && (due.toLocalDate().inQuery(query) ||
            (!query.modelSelected && query.date == now.toLocalDate() && due < now && !it.done)))
    }.sortedBy { it.dueAt ?: Long.MAX_VALUE }
    val label = when (mode) {
        "all" -> "全部待办"
        "completed" -> "已完成"
        "overdue" -> "逾期"
        "homework" -> "未完成作业"
        else -> "未完成"
    }
    return filtered.map {
        val whenText = it.dueAt?.let { at ->
            val overdue = !it.done && at < now.atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
            (if (overdue) "逾期 " else "") + stamp(at)
        } ?: "无日期"
        val completion = if (mode == "all") if (it.done) "已完成" else "未完成" else ""
        listOf(completion, whenText, it.courseName, it.title, it.note.take(150)).filter(String::isNotBlank).joinToString(" ")
    }.summary(query, label)
}

private fun LocalDate.inQuery(query: Query) = query.date == null ||
    (this >= query.date && this < query.date.plusDays(query.days.toLong()))

private fun normalizedLookup(value: String) = value.lowercase().replace(Regex("""[\s()（）【】\[\]·—_-]+"""), "")
private fun String.matchesKeyword(keyword: String): Boolean =
    keyword.isBlank() || normalizedLookup(this).contains(normalizedLookup(keyword))

private fun List<String>.summary(query: Query, prefix: String = "", limit: Int = 16, rowLimit: Int = 260): String {
    val filtered = filter { it.matchesKeyword(query.keyword) }
    if (filtered.isEmpty()) {
        if (query.keyword.isBlank()) return "暂无符合条件的${prefix}记录。"
        val candidates = take(6).joinToString("\n") { it.take(90) }
        return "未找到包含「${query.keyword}」的${prefix}记录。查询范围中共有 ${size} 条；可换课程或主题名称再查。" +
            if (candidates.isBlank()) "" else "\n其他记录示例（仅供选择关键词）：\n$candidates"
    }
    val pageLimit = if (query.modelSelected) query.limit else minOf(limit, query.limit)
    val page = filtered.drop(query.offset).take(pageLimit)
    val suffix = when {
        page.isEmpty() -> "，本页已超出结果范围"
        query.offset > 0 || filtered.size > page.size -> "，本页第 ${query.offset + 1}–${query.offset + page.size} 条（其余未返回）"
        else -> ""
    }
    return "$prefix${filtered.size} 条$suffix\n" + page.joinToString("\n") { row ->
        if (row.length > rowLimit) row.take(rowLimit) + "…（节选）" else row
    }
}

internal fun classText(schedule: ScheduleData, info: TermInfo, edits: List<ScheduleEdit>, query: Query, question: String, now: LocalDateTime): String {
    val today = now.toLocalDate()
    val pending = (schedule.sessions + schedule.practical).filter { it.weekday !in 1..7 || it.startPeriod <= 0 || it.weeks.isEmpty() }
        .filter { listOf(it.name, it.teacher, it.room).joinToString(" ").matchesKeyword(query.keyword) }
    fun pendingNotice(items: List<CourseSession>) = if (items.isEmpty()) "" else "\n未排定具体日期或节次的课程： " +
        items.take(12).joinToString("、") { "${it.name} ${it.weeksRaw}".trim() } +
        "；上述课程不能作为已核对的空闲时段。"
    if (query.mode == "pattern") {
        val rows = (schedule.sessions + schedule.practical).map {
            listOf(it.name, it.teacher, it.room, it.campus, weekdayName(it.weekday), it.periodText,
                it.weeksRaw.ifBlank { it.weeks.sorted().joinToString("、") }).filter(String::isNotBlank).joinToString(" ")
        }
        return "${schedule.term.title} · 教务原始周循环安排（具体日期及本地调整请查日期范围）\n" + rows.summary(query) + pendingNotice(pending)
    }
    val from = query.date ?: today
    val days = if (query.date == null) 7 else query.days
    val reportedWeek = info.currentWeek.takeIf { schedule.term == info.current }
    val week = ScheduleResolver.weekOf(schedule.term, from, reportedWeek, today)
    val endWeek = ScheduleResolver.weekOf(schedule.term, from.plusDays(days - 1L), reportedWeek, today)
    if (week !in 1..schedule.maxWeek || endWeek !in 1..schedule.maxWeek) throw FactUnavailable("$from 起的日期范围含所选学期无法核对的周次，请确认学期与日期。")
    val pendingText = pendingNotice(pending.filter { it.weeks.isEmpty() || it.weeks.any { candidate -> candidate in week..endWeek } })
    val occurrences = ScheduleResolver.datedOccurrences(schedule, from, days, reportedWeek, today, edits)
    val span = if (days == 1) "$from" else "$from 至 ${from.plusDays(days - 1L)}"
    val scope = "${schedule.term.title} · $span · 第${week}周" + if (endWeek != week) "至第${endWeek}周" else ""
    if (query.mode == "free_periods") {
        val periods = query.periods ?: 1..12
        val rows = (0 until days).map { index ->
            val day = from.plusDays(index.toLong())
            val occupied = occurrences.filter { it.date == day }.flatMap { (it.startPeriod..it.endPeriod).toList() }.toSet()
            val available = periods.filter { it !in occupied }
            "$day 课表未占用节次：${available.joinToString("、").ifBlank { "无" }}" + if (available.isEmpty()) "" else
                " · 对应时间 " + available.joinToString("、") { "第${it}节 ${PeriodClock.timeText(PeriodClock.startMin(it))}-${PeriodClock.timeText(PeriodClock.endMin(it))}" }
        }
        return "$scope\n" + rows.summary(query, limit = 14) + "\n只核对课表占用；考试、待办和未排定课程需另行核对。" + pendingText
    }
    val next = query.mode == "next" || (!query.modelSelected && ("下一节" in question || "下节" in question))
    var filtered = occurrences.filter { c ->
        (!next || c.date > today || c.date == today && PeriodClock.startMin(c.startPeriod) > now.toLocalTime().toSecondOfDay() / 60) &&
            (query.periods == null || c.startPeriod <= query.periods.last && c.endPeriod >= query.periods.first) &&
            (query.modelSelected || when {
                "早八" in question -> c.startPeriod == 1
                "上午" in question -> c.startPeriod <= 4
                "下午" in question -> c.startPeriod in 5..8
                "晚上" in question -> c.startPeriod >= 9
                else -> true
            })
    }
    if (next) filtered = filtered.filter { "${it.name} ${it.room} ${it.teacher} ${it.campus}".matchesKeyword(query.keyword) }.take(1)
    val rows = filtered.map {
        val time = PeriodClock.timeText(PeriodClock.startMin(it.startPeriod)) + "–" + PeriodClock.timeText(PeriodClock.endMin(it.endPeriod))
        val day = if (days == 1) "" else "${it.date} ${WEEKDAY_NAMES[it.weekday - 1]} "
        val adjusted = if (it.source == com.hebeu.jw.schedule.Occurrence.SOURCE_OFFICIAL) "" else "（本地调整）"
        "$day${it.periodText}  $time\n${it.name} ${it.room} ${it.teacher} ${it.campus}$adjusted".trim()
    }
    val matching = filtered.filter { "${it.name} ${it.room} ${it.teacher} ${it.campus}".matchesKeyword(query.keyword) }
    val periodsTotal = matching.sumOf { it.endPeriod - it.startPeriod + 1 }
    val estimated = info.termEstimated || info.weekEstimated || reportedWeek == null
    val uncertainty = if (estimated) "\n教学周为估算；即使没有匹配课程，也不能确认当天无课。" else ""
    return "$scope\n" + rows.summary(query, limit = if (next) 1 else 24) +
        "\n符合条件的上课时段 ${matching.size} 个，共 $periodsTotal 个节次。" + pendingText + uncertainty
}

// Strip only query language. Unrecognized terms are treated as a requested subject, never as permission to return all grades.
internal fun localGradeSubject(question: String): String {
    val quoted = Regex("""[《「“"]([^》」”"]+)[》」”"]""").find(question)?.groupValues?.get(1)
    if (quoted != null) return quoted.trim()
    // Strip fillers only at the edges. Keep course names such as 有机化学、应用统计 intact.
    val prefix = Regex("""^(?:请问|帮我|请|我想知道|我想看|我想查|查询|查一下|看一下|看看|查看|我的|我|这学期|这个学期|本学期|上学期|最近|现在|目前|的|查|看|[：:，, ])+""")
    val suffix = Regex("""(?:期末成绩|考试成绩|成绩单|成绩|加权均分|平均绩点|平均分|均分|绩点|GPA|分数|考了多少分|考多少分|多少分|怎么样|如何|是多少|多少|是什么|是|呢|吗|呀|啊|的|[?？!！。.，, ])+$""", RegexOption.IGNORE_CASE)
    val rest = question.trim().replaceFirst(prefix, "").replace(suffix, "").trim()
    val generic = Regex("""(?:各科|各门|所有|全部|历年|总|课程|科目|门课|哪些|有没有|有无|不及格|挂科|没过|通过|未通过|多少门|几门|最高|最低|统计|汇总|明细|总览|情况|成绩|列表|和|与|的|了|有|怎么样|如何|[？?，, 、])*""")
    return if (rest.matches(generic)) "" else rest
}

internal fun gradeText(rows: List<GradeItem>, query: Query, question: String, term: Term? = null, officialGpa: Double? = null): String {
    val unclassified = if (term == null) 0 else rows.count { it.termKey.isBlank() && Term.fromLabel(it.termLabel) == null }
    val termRows = if (term == null) rows else rows.filter {
        it.termKey.ifBlank { Term.fromLabel(it.termLabel)?.key.orEmpty() } == term.key
    }
    val localToken = if (!query.modelSelected && query.keyword.isBlank()) localGradeSubject(question) else ""
    val keywordRows = when {
        query.keyword.isNotBlank() -> termRows.filter { "${it.courseName} ${it.courseCode} ${it.teacher} ${it.nature}".matchesKeyword(query.keyword) }
        localToken.isBlank() -> termRows
        else -> {
            val token = normalizedLookup(localToken)
            val exact = termRows.filter { normalizedLookup(it.courseName) == token || it.courseCode.isNotBlank() && normalizedLookup(it.courseCode) == token }
            val hits = exact.ifEmpty { termRows.filter { normalizedLookup(it.courseName).contains(token) } }
            val names = hits.map { it.courseName }.distinct()
            if (names.size != 1) return if (names.isEmpty()) "未找到可确认的课程「$localToken」。请提供完整课程名称或课程代码。"
                else "「$localToken」匹配多门课程：${names.take(6).joinToString("、")}。请指定一门后再查。"
            hits
        }
    }
    val mode = query.mode ?: if ("挂科" in question || "不及格" in question) "failed" else "all"
    val stats = computeStats(keywordRows)
    val filtered = when (mode) {
        "failed" -> keywordRows.filter { it.failed }
        "passed" -> keywordRows.filter { it.passed }
        "lowest" -> keywordRows.sortedBy { it.scoreValue ?: Double.MAX_VALUE }
        "highest" -> keywordRows.sortedByDescending { it.scoreValue ?: -1.0 }
        else -> keywordRows
    }
    val scope = term?.title ?: "全部已查询学期"
    val label = if (query.keyword.isBlank()) scope else "$scope · ${query.keyword}"
    val detail = filtered.map { "${it.termLabel} ${it.courseName} ${it.score} 学分${it.credit ?: "未知"} 绩点 ${it.gpa ?: "未知"}" }
    val listing = if (keywordRows.isEmpty() && query.keyword.isNotBlank()) {
        "未找到该课程或条件。可核对课程名称：" + termRows.map { it.courseName }.distinct().take(12).joinToString("、")
    } else detail.summary(query.copy(keyword = ""))
    val gpaText = if (term == null && query.keyword.isBlank() && localToken.isBlank() && mode == "all") {
        "学校官方累计平均绩点 ${officialGpa ?: "未获取"}"
    } else "此筛选范围未提供官方平均绩点"
    return "$label · ${keywordRows.size} 门 · 加权均分 ${stats.weightedAvg ?: "未知"} · $gpaText · 未通过 ${stats.failCount} · 已通过学分 ${stats.passedCredits}\n" +
        listing + if (unclassified > 0) "\n有 $unclassified 条成绩学期无法识别，未计入本学期统计。" else ""
}

private class FactUnavailable(message: String) : Exception(message)

internal fun chooseTerm(info: TermInfo, selector: String?): Term = when (selector) {
    null, "current" -> info.current
    "previous" -> {
        val previous = if (info.current.number == 1) Term(info.current.year - 1, 2)
        else Term(info.current.year, info.current.number - 1)
        previous.takeIf { it in info.terms } ?: info.terms.filter { it.key < info.current.key }.maxByOrNull { it.key }
            ?: throw FactUnavailable("教务未提供可核对的上一学期。")
    }
    else -> info.terms.firstOrNull { it.key == selector }
        ?: throw FactUnavailable("教务未提供学期 $selector，请先查询校历中的可选学期。")
}

private fun noticeDate(value: String): LocalDate? = runCatching {
    val match = Regex("""(\d{4})\s*[-/年.]\s*(\d{1,2})\s*[-/月.]\s*(\d{1,2})""")
        .find(value)?.groupValues ?: return@runCatching null
    LocalDate.of(match[1].toInt(), match[2].toInt(), match[3].toInt())
}.getOrNull()

/** Per-question reader. Reuses the repository's cache, authentication and demo data. */
internal class CampusFacts(
    private val repo: JwRepository,
    private val todos: () -> List<TodoItem>,
    private val edits: () -> List<ScheduleEdit>,
    private val card: suspend (LocalDate, Boolean) -> CardState,
    private val power: suspend () -> PowerUiState,
    private val parcels: suspend () -> ParcelSummary,
    private val cachedSchedule: () -> MakeupContext?,
    private val changeFeed: () -> com.hebeu.jw.changes.ChangeFeed = { com.hebeu.jw.changes.ChangeFeed() },
    private val currentTerm: () -> String? = { null },
    private val studyGap: (LocalDateTime) -> com.hebeu.jw.ui.StudyRoomGap? = { null },
) {
    suspend fun localAnswer(question: String, now: LocalDateTime, previousPlan: DayPlanRequest? = null,
                            memory: String = "", progress: (String) -> Unit = {}): Answer? {
        if (Regex("今日总结|今天总结|每日总结|日总结|本周总结|每周总结|周总结|周报|日报|本周复盘|今日复盘").containsMatchIn(question))
            return periodReport(todos(),now.toLocalDate(),"周" in question)
        if (Regex("学业分析|成绩分析|分析成绩|成绩趋势|薄弱课程|哪门课.*注意|目标均分|绩点.*(?:达到|提升|影响)|平均需要考|均分.*学分").containsMatchIn(question)) {
            progress("核对成绩与官方绩点…")
            val result = repo.getGrades() as? LoadResult.Ok ?: return Answer("未取得成绩，请先同步成绩。")
            val official = repo.getAcademicProgress() as? LoadResult.Ok
            return gradeReview(result.data,official?.data?.gpa,question).copy(notice=
                if (result.fromCache || official?.fromCache==true || result.warning!=null || official?.warning!=null) "含缓存或待核对数据，请以教务为准。" else "本机分析 · 以学校官方记录为准。")
        }
        if (Regex("考试倒计时|期末倒计时|期末还有|期末复习$").containsMatchIn(question)) {
            progress("核对本学期考试…")
            val term = (repo.getTerms() as? LoadResult.Ok)?.data?.current ?: return Answer("未取得学期。")
            val result = repo.getExams(term) as? LoadResult.Ok ?: return Answer("未取得考试安排。")
            return examReview(result.data,now.toLocalDate()).copy(notice=if (result.fromCache || result.warning!=null) "含缓存或待核对数据。" else null)
        }
        val plan = try { AssistantRules.dayPlan(question, now.toLocalDate(), previousPlan) } catch (_: java.time.DateTimeException) {
            return Answer("日期无效，请检查年月日。")
        }
        if (plan != null) {
            if (plan.day < now.toLocalDate()) return Answer("这一天已过去。请指定今天或以后的日期，或查询那天的课表。")
            progress("正在核对课表、考试和作业截止…")
            return coroutineScope {
                // Isolate a failed source. Account changes still cancel the complete read.
                suspend fun <T> safely(fetch: suspend () -> LoadResult<T>): LoadResult<T> = try { fetch() }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { LoadResult.Err("暂未取得") }
                val terms = safely { repo.getTerms() }
                val term = (terms as? LoadResult.Ok)?.data?.current
                val courses = async { if (term == null) LoadResult.Err("未取得学期") else safely { repo.getSchedule(term) } }
                val exams = async { if (term == null) LoadResult.Err("未取得学期") else safely { repo.getExams(term) } }
                buildDayPlan(plan, PlanInputs(terms, courses.await(), exams.await(), edits(), todos(), memory), now)
            }
        }
        return when (campusAction(question)) {
        CampusAction.CHANGES -> localChanges(changeFeed())
        CampusAction.COURSE_DUE -> localDeadlines(todos(), currentTerm(), now)
        CampusAction.GAP_ROOMS -> {
            val gap = studyGap(now)
            if (gap == null || ("两节" in question && gap.periods.size != 2)) {
                Answer("无法从已同步的课表和考试确认这个完整空档。请手动选择日期和节次。", localAction = "手动查空教室" to "rooms")
            } else {
                // Only the public room conditions go to the campus service. No model or task data is involved.
                val query = Query(listOf(Source.ROOMS), date = gap.date, periods = gap.periods.first()..gap.periods.last(),
                    mode = "range", limit = 12)
                val found = read(query, question, now)
                Answer("按已核对的空档查询", facts = found, localAction = "打开课间自习查询" to "rooms_gap")
            }
        }
        null -> null
        }
    }

    fun conflicts(draft: Draft, makeup: MakeupContext?): String =
        (makeup ?: cachedSchedule())?.conflicts(draft, edits()).orEmpty()

    suspend fun makeup(draft: Draft, today: LocalDate): MakeupContext? {
        val info = (repo.getTerms() as? LoadResult.Ok)?.data ?: return null
        val schedule = (repo.getSchedule(info.current) as? LoadResult.Ok)?.data ?: return null
        val periods = requireNotNull(draft.periods)
        require(ScheduleResolver.validate(schedule, info.currentWeek, today, requireNotNull(draft.date), periods.first, periods.last) == null)
        return MakeupContext(schedule, info.currentWeek, today)
    }

    suspend fun read(query: Query, question: String, now: LocalDateTime): List<Fact> = coroutineScope {
        val terms = async(start = CoroutineStart.LAZY) { repo.getTerms(query.refresh) }
        val result = query.sources.map { source ->
            async {
                val status = linkedSetOf<String>()
                var scope = AssistantTools.scope(query.copy(sources = listOf(source)))
                var presentation: AnswerPresentation? = null
                try {
                    fun <T> data(value: LoadResult<T>): T {
                        if (value !is LoadResult.Ok) throw FactUnavailable((value as LoadResult.Err).message.take(180))
                        if (value.fromCache) status += if (value.updatedAt > 0) "缓存 ${stamp(value.updatedAt)}" else "缓存"
                        else if (value.updatedAt > 0) status += "核对于 ${stamp(value.updatedAt)}"
                        if (value.warning != null) status += "数据待核实：${value.warning.take(140)}"
                        return value.data
                    }
                    suspend fun term(): TermInfo = data(terms.await()).also {
                        if (it.termEstimated || it.weekEstimated || it.currentWeek == null) status += "学期或周次为估算"
                    }
                    val today = now.toLocalDate()
                    val day = query.date ?: today
                    val force = query.refresh
                    val text = when (source) {
                        Source.CLASSES -> {
                            val info = term()
                            val selected = chooseTerm(info, query.term)
                            if (selected != info.current && query.mode != "pattern") status += "非当前学期日期和周次为估算"
                            scope += " · ${selected.title}"
                            classText(data(repo.getSchedule(selected, force)), info, edits(), query, question, now)
                        }
                        Source.EXAMS -> {
                            val selected = chooseTerm(term(), query.term)
                            scope += " · ${selected.title}"
                            val exams = data(repo.getExams(selected, force))
                            val mode = query.mode ?: when {
                                "过去" in question || "已结束" in question -> "past"
                                "全部" in question || query.date != null -> "all"
                                else -> "upcoming"
                            }
                            val filtered = exams.filter { item ->
                                val matchesDate = query.date == null || noticeDate(item.date)?.inQuery(query) == true
                                val matchesMode = when (mode) {
                                    "all" -> true
                                    "past" -> item.isPast(now)
                                    else -> !item.isPast(now)
                                }
                                matchesDate && matchesMode
                            }.sortedBy { it.date + it.startTime }
                            val undated = exams.count { noticeDate(it.date) == null }
                            scope += " · " + when (mode) { "all" -> "全部考试"; "past" -> "已结束"; else -> "未结束或时间待定" }
                            val matches = filtered.filter {
                                "${it.courseName} ${it.time} ${it.date} ${it.campus} ${it.room} ${it.seat}".matchesKeyword(query.keyword)
                            }
                            val cards = matches.drop(query.offset).take(if (query.modelSelected) query.limit else minOf(query.limit, 16)).map { item ->
                                val timing = listOf(item.date, item.startTime + if (item.endTime.isNotBlank()) "–" + item.endTime else "")
                                    .filter(String::isNotBlank).joinToString(" ").ifBlank { item.time.ifBlank { "时间待定" } }
                                val duration = runCatching {
                                    java.time.Duration.between(java.time.LocalTime.parse(item.startTime), java.time.LocalTime.parse(item.endTime))
                                        .toMinutes().takeIf { it > 0 }
                                }.getOrNull()
                                AnswerItem(item.courseName,
                                    listOf(timing, item.campus, item.room, "座位 " + item.seat.ifBlank { "待定" })
                                        .filter(String::isNotBlank).joinToString(" · "),
                                    duration?.let { "$it 分钟" })
                            }
                            presentation = AnswerPresentation("考试 · ${matches.size}场",
                                if (matches.isEmpty()) "该查询范围内暂无符合条件的考试。" else scope.removePrefix("考试 · "),
                                cards, caution = listOf(
                                    "另有 $undated 条日期无法核对的考试。".takeIf { undated > 0 },
                                    "仅显示本次返回的记录。".takeIf { cards.size < matches.size || query.offset > 0 },
                                ).filterNotNull().joinToString(" ").ifBlank { null })
                            filtered.map {
                                "${it.courseName} ${it.time.ifBlank { it.date + " " + it.startTime }} " +
                                    listOf(it.endTime.takeIf(String::isNotBlank)?.let { end -> "结束 $end" }, it.campus, it.room, "座位 ${it.seat.ifBlank { "待定" }}",
                                        if (it.date.isBlank()) "时间待定" else if (it.isPast(now)) "已结束" else "未结束").filterNotNull().joinToString(" ")
                            }.summary(query) + if (undated > 0) "\n另有 $undated 条考试日期无法核对，不能判断其日期或时段。" else ""
                        }
                        Source.TASKS -> {
                            status += "本机待办快照 ${stamp(now.atZone(SCHOOL_ZONE).toInstant().toEpochMilli())}"
                            taskText(todos(), query, question, now)
                        }
                        Source.GRADES -> {
                            val selected = when (val selector = query.term) {
                                null, "all" -> null
                                "current", "previous" -> chooseTerm(term(), selector)
                                else -> selector.split('-').let { Term(it[0].toInt(), it[1].toInt()) }
                            }
                            scope += " · " + (selected?.title ?: "全部成绩")
                            val rows = data(repo.getGrades(force))
                            val official = if (selected == null && query.keyword.isBlank() &&
                                (query.modelSelected || localGradeSubject(question).isBlank()) &&
                                (query.mode == null || query.mode == "all")) {
                                when (val result = repo.getAcademicProgress(force)) {
                                    is LoadResult.Ok -> {
                                        if (result.fromCache) status += "官方绩点来自缓存"
                                        if (result.warning != null) status += "官方绩点待核实"
                                        result.data.gpa
                                    }
                                    is LoadResult.Err -> null
                                }
                            } else null
                            gradeText(rows, query, question, selected, official)
                        }
                        Source.NOTICES -> {
                            val notices = data(repo.getNotices(force))
                            status += "教务近期通知范围（最多100条）"
                            val undated = notices.count { noticeDate(it.date) == null }
                            notices.filter { query.date == null || noticeDate(it.date)?.inQuery(query) == true }.map {
                                val content = it.content.ifBlank { it.summary }
                                val hit = if (query.keyword.isBlank()) -1 else content.indexOf(query.keyword, ignoreCase = true)
                                val excerpt = if (hit > 100) "…" + content.drop(hit - 80) else content
                                val text = excerpt.take(900)
                                "${it.date} ${it.title} $text" +
                                    if (it.truncated || excerpt.length > text.length || hit > 100) "（正文节选）" else ""
                            }.summary(query, limit = 8, rowLimit = 1000) +
                                if (query.date != null && undated > 0) "\n另有 $undated 条通知日期未识别，无法按日期核对。" else ""
                        }
                        Source.PROGRESS -> data(repo.getAcademicProgress(force)).let { p ->
                            if (AssistantRules.officialGpaOnly(question)) {
                                presentation = AnswerPresentation("学校官方累计平均绩点",
                                    p.gpa?.toString() ?: "学校未返回官方绩点",
                                    caution = "来源：教务学业情况，不使用本地加权绩点。")
                            }
                            val counts = p.counts?.let { c ->
                                "计划课程 ${c.plannedTotal} · 通过 ${c.passed} · 未通过 ${c.failed} · 未修 ${c.notTaken} · 在修 ${c.studying} · 计划外通过 ${c.outsidePassed}"
                            }.orEmpty()
                            val categories = p.categories.map {
                                "${it.title} 已修${it.earned ?: "未知"}/要求${it.required} 剩余${it.remaining ?: "未知"} 学分 ${it.status}"
                            }
                            val courses = p.categories.flatMap { category -> category.courses.map {
                                "${category.title} · ${it.title} 学分${it.credits} 成绩${it.score.ifBlank { "未提供" }} 学期${it.term}"
                            } }
                            "${p.program} · 学校官方累计平均绩点 ${p.gpa ?: "未获取"}\n$counts\n" +
                                if (query.mode == "courses") courses.summary(query) else categories.summary(query)
                        }
                        Source.COURSES -> {
                            scope += " · 教务当前选课接口"
                            data(repo.getSelectedCourses(force)).map {
                                "${it.termLabel} ${it.name} ${it.teacher} ${it.credit}学分 ${it.className} ${it.campus} ${it.status} ${it.nature}"
                            }.summary(query)
                        }
                        Source.EVALUATIONS -> data(repo.getEvaluations(force)).let { evaluations ->
                            val unknown = evaluations.count { it.status.isBlank() }
                            evaluations.filter {
                                when (query.mode) { "pending" -> !it.done && it.status.isNotBlank(); "completed" -> it.done; else -> true }
                            }.map { "${it.termLabel} ${it.courseName} ${it.teacher} ${it.status.ifBlank { "状态未提供" }}" }.summary(query) +
                                if (unknown > 0) "\n另有 $unknown 条评教状态未提供，无法确认是否完成。" else ""
                        }
                        Source.PLAN, Source.BOOKS -> {
                            val dest = ServiceDirectory.byId(source.route)?.dest as Dest.ListQuery
                            data(repo.getGenericList(dest.path, force)).rows.map { row ->
                                row.title + " " + row.fields.filter { (key, _) ->
                                    Regex("课程|学分|学时|学期|教材|书名|出版|作者|类别|性质").containsMatchIn(key)
                                }.joinToString(" ") { it.first + it.second }
                            }.summary(query)
                        }
                        Source.CALENDAR -> {
                            val info = term()
                            val selected = chooseTerm(info, query.term)
                            val reported = info.currentWeek.takeIf { selected == info.current }
                            val week = ScheduleResolver.weekOf(selected, day, reported, today)
                            if (reported == null) status += "日期周次按开学日估算"
                            "${selected.title} · $day 第${week}周 · 反推开学周周一 ${day.monday().minusWeeks(week - 1L)}\n" +
                                "当前学期：${info.current.title}；可选学期：" + info.terms.joinToString("、") { "${it.key} ${it.shortTitle}" }
                        }
                        Source.ROOMS -> {
                            val range = if (query.mode == "now") {
                                val current = (1..12).firstOrNull { PeriodClock.endMin(it) > now.toLocalTime().toSecondOfDay() / 60 }
                                    ?: throw FactUnavailable("今天已无可查询的剩余节次，请指定另一天。")
                                current..current
                            } else query.periods
                            if (range == null || range.first !in 1..12 || range.last !in range.first..12 || query.days != 1) {
                                throw FactUnavailable("请指定一天和节次，例如明天第3-4节，或查询当前节次。")
                            }
                            val info = term()
                            val week = ScheduleResolver.weekOf(info.current, day, info.currentWeek, today)
                            if (week !in 1..30) throw FactUnavailable("日期超出当前学期可核对的周次范围。")
                            val r = RoomQuery(info.current, week, day.dayOfWeek.value, range.toList())
                            val form = repo.getRoomFormOptions(force)
                            val allCampuses = if (form is LoadResult.Ok) data(form).campuses else emptyList()
                            val requested = RoomSemantics.campus(query.campus.ifBlank {
                                if (query.modelSelected) "" else RoomSemantics.campusIn(question).ifBlank { allCampuses.firstOrNull { question.contains(it.label) }?.label.orEmpty() }
                            })
                            val campuses = if (requested.isBlank()) allCampuses else allCampuses.filter {
                                it.label.matchesKeyword(requested) || it.value == requested
                            }
                            if (requested.isNotBlank() && campuses.isEmpty()) throw FactUnavailable("未识别校区「$requested」。可选校区：${allCampuses.joinToString("、") { it.label }.ifBlank { "暂不可读取" }}。")
                            if (allCampuses.isEmpty()) status += "校区列表未核对"
                            scope += " · 第${range.first}-${range.last}节"
                            val results = campuses.map { async { repo.getFreeRooms(r.copy(campusId = it.value), force) } }
                                .awaitAll().ifEmpty { listOf(repo.getFreeRooms(r, force)) }
                            val rooms = mergeRoomResults(r, campuses, results, RoomsUiState())
                            if (rooms.error != null) throw FactUnavailable(rooms.error)
                            if (rooms.warning != null) status += "校区范围待核实：${rooms.warning}"
                            if (rooms.fromCache) status += "缓存"
                            if (rooms.updatedAt > 0) status += "查询于 ${stamp(rooms.updatedAt)}"
                            val building = query.building.ifBlank { if (query.modelSelected) "" else RoomSemantics.buildingIn(question) }
                            val floor = query.floor ?: if (query.modelSelected) null else RoomSemantics.floorIn(question)
                            val selection = RoomSemantics.filter(rooms.rooms, building, floor, query.keyword)
                            val page = selection.rooms.drop(query.offset).take(query.limit)
                            val label = listOf("$day 第${range.first}–${range.last}节",
                                campuses.joinToString("、") { it.label }.ifBlank { "校区待核对" }, building,
                                floor?.let { "$it 楼" }.orEmpty()).filter(String::isNotBlank).joinToString(" · ")
                            val uncertainFloors = if (selection.unknownFloors > 0) "另有 ${selection.unknownFloors} 间楼层无法识别，未计入该楼层结果。" else ""
                            val roomCaution = listOf("临时借用或调课以现场为准。", uncertainFloors,
                                "只显示本次查询返回的第 ${query.offset + 1}–${query.offset + page.size} 条。".takeIf {
                                    page.isNotEmpty() && (query.offset > 0 || page.size < selection.rooms.size) }.orEmpty())
                                .filter(String::isNotBlank).joinToString(" ")
                            presentation = AnswerPresentation(
                                title = "空闲教室 · ${selection.rooms.size}间",
                                summary = label,
                                items = page.map { room -> AnswerItem(room.name,
                                    listOf(room.campus, room.building).filter(String::isNotBlank).joinToString(" · ").ifBlank { null },
                                    room.seats.takeIf(String::isNotBlank)?.let { "$it 座" }) },
                                caution = if (selection.rooms.isEmpty()) "该范围内未检出符合条件的教室。 $roomCaution" else roomCaution,
                            )
                            "$label\n" + selection.rooms.map { "${it.campus} ${it.building} ${it.name} ${it.seats}座" }
                                .summary(query.copy(keyword = ""), limit = 50) +
                                (if (uncertainFloors.isBlank()) "" else "\n$uncertainFloors") +
                                "\n仅代表教务接口在指定时段返回的空教室，临时借用或调课以现场为准。"
                        }
                        Source.SERVICES -> {
                            val menu = repo.getMenu(force)
                            val entries = ServiceDirectory.all(if (menu is LoadResult.Ok) data(menu) else emptyList())
                            if (menu !is LoadResult.Ok) status += "教务菜单未核对，仅显示内置功能"
                            val hits = if (query.modelSelected) entries else entries.filter { e ->
                                (e.aliases + e.title).any { it.isNotBlank() && question.contains(it) }
                            }.ifEmpty { entries }
                            hits.map { "${it.page.label} → ${it.title} ${it.subtitle} ${it.aliases.joinToString(" ")}" }.summary(query)
                        }
                        Source.PROFILE -> data(repo.getProfile(force)).filter { it.label in setOf("学院", "专业", "年级", "班级", "学制", "培养层次", "入学日期") }
                            .joinToString("\n") { "${it.label} ${it.value}" }.ifBlank { "请到学籍页查看详情。" }
                        Source.PARCELS -> parcels().let { "${it.text} · ${it.platformText}\n取件码请在「我的快递」查看。" }
                        Source.POWER -> power().let { p ->
                            val summary = "${p.balanceText} · ${p.summary(System.currentTimeMillis())}"
                            if ("充值" !in question || !p.hasBinding) summary else summary + "\n" +
                                p.data.adjustments.filter { it.meterId == p.data.binding?.meterId }.sortedByDescending { it.at }
                                    .map { "${stamp(it.at)} 充值 ${formatMilli(it.amountMilli)} ${it.unit}" }.summary(query)
                        }
                        Source.CARD -> card(day, "消费" in question || "流水" in question).let { c ->
                            when {
                                !c.connected -> throw FactUnavailable("校园卡请在官方「易校园」应用查询和刷码，本应用不接入校园卡账号。")
                                c.hidden -> "余额已隐藏，请到校园卡页查看。"
                                "消费" in question || "流水" in question -> if (c.day != day || c.entries == null) throw FactUnavailable("未能读取 $day 的流水：${c.historyError ?: "请在校园卡页核对"}。") else
                                    c.entries.map { "${it.occurred} ${it.place} ${it.amount} 元" }.summary(query)
                                c.balance == null -> throw FactUnavailable("暂无余额，请在校园卡页面刷新。")
                                else -> {
                                    if (c.balanceError != null || c.balanceLoading) status += "本次未核对，显示最近余额"
                                    "最近余额 ${c.balance} 元" + if (c.updatedAt > 0) " · ${stamp(c.updatedAt)}" else ""
                                }
                            }
                        }
                    }
                    Fact(source, text, status.joinToString(" · "), scope, presentation = presentation)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: FactUnavailable) {
                    Fact(source, e.message ?: "暂时无法读取，请前往对应页面核对。", "不可用", scope)
                } catch (_: Exception) {
                    Fact(source, "读取失败，请前往对应页面刷新。", "不可用", scope)
                }
            }
        }.awaitAll()
        terms.cancel()
        result
    }
}
