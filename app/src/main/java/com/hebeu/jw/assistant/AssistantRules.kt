package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.data.model.monday
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Only these sources are addressable. No model-provided URLs, repository keys or method names. */
internal enum class Source(val label: String, val route: String, val localOnly: Boolean = false) {
    CLASSES("课表", "timetable"), EXAMS("考试", "exams"), TASKS("作业待办", "todos"),
    GRADES("成绩", "grades"), NOTICES("通知", "notices"), PROGRESS("学业进度", "progress"),
    COURSES("选课", "selected_courses"), EVALUATIONS("评教", "evaluations"),
    PLAN("培养方案", "plan"), BOOKS("教材", "textbook"), ROOMS("空闲教室", "rooms"),
    CALENDAR("校历", "calendar"), SERVICES("服务目录", "search"),
    PROFILE("学籍", "profile", true), POWER("宿舍用电", "power", true),
    PARCELS("快递", "parcels", true), CARD("校园卡", "campus_card", true),
}

internal data class Query(
    val sources: List<Source>,
    val date: LocalDate? = null,
    val days: Int = 1,
    val periods: IntRange? = null,
    val keyword: String = "",
    val term: String? = null,
    val mode: String? = null,
    val campus: String = "",
    val limit: Int = 24,
    val offset: Int = 0,
    val refresh: Boolean = false,
    val modelSelected: Boolean = false,
    val building: String = "",
    val floor: Int? = null,
)

internal data class Draft(
    val title: String,
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val homework: Boolean = false,
    val periods: IntRange? = null,
    val room: String = "",
    val note: String = "",
    val bring: Boolean = false,
    val studyMinutes: Int = 0,
    val reschedule: com.hebeu.jw.todo.TodoItem? = null,
    val lesson: com.hebeu.jw.todo.LessonLink? = null,
    val courseName: String = "",
    val notice: Boolean = false,
    val dateNeedsReview: Boolean = false,
    val timeNeedsReview: Boolean = false,
    val remindMinutes: Int? = null,
) {
    val dueAt get() = if (timeNeedsReview && time == null) null
        else date?.atTime(time ?: LocalTime.of(23, 59))?.atZone(SCHOOL_ZONE)?.toInstant()?.toEpochMilli()
    val destination get() = if (periods == null) Source.TASKS else Source.CLASSES
    fun validate(now: LocalDateTime): String? = when {
        title.isBlank() || title.length > 60 || room.length > 40 -> "请提供 1 至 60 字的标题，地点最多 40 字。"
        periods != null && (date == null || periods.first !in 1..12 || periods.last !in periods.first..12 || time != null) ->
            "补课需要日期和第 1 至 12 节内的连续节次。"
        studyMinutes>0 && (time==null || date==null) -> "学习时段需要明确的日期和时间。"
        dateNeedsReview && date == null -> "原文的日期需要核对，请填写完整年月日。"
        timeNeedsReview && time == null -> "原文的钟点不明确，请核对后填写截止时间。"
        time != null && date == null -> "请写明日期，例如明天 15:00。"
        remindMinutes != null && (!notice || remindMinutes !in listOf(10,30,120,1440) || date == null || time == null) ->
            "系统提醒需要明确的截止日期、时间及提前量。"
        remindMinutes != null && date != null && time != null && !date.atTime(time).minusMinutes(remindMinutes.toLong()).isAfter(now) ->
            "所选提醒时间已过，请缩短提前量或关闭系统提醒。"
        date != null && date.atTime(time ?: LocalTime.MAX) < now.withSecond(0).withNano(0) -> "时间已过，请指定未来的日期和时间。"
        else -> null
    }
    fun preview(): String = if (periods != null) {
        "本地补课 · $title\n$date 第${periods.first}–${periods.last}节 $room\n仅调整本机课表。"
    } else {
        val kind = if (homework) "作业" else "待办"
        val whenText = if (date == null) "无截止时间" else "$date ${time ?: "23:59（默认）"}"
        "$kind · $title\n$whenText\n保存到作业待办，不设置系统闹钟。"
    }
}

internal sealed interface Intent {
    data class Read(val query: Query) : Intent
    data class Add(val draft: Draft) : Intent
    data class Hint(val text: String) : Intent
}

internal object AssistantRules {
    /** Aggregate GPA is sourced only from the official academic progress endpoint. */
    fun officialGpaOnly(question: String): Boolean = Regex(
        """^(?:请问|帮我|查询|查一下|看看|我想知道|我的|我现在的|我|现在的|当前的|学校的|学校|官方|总|累计|全部学期的|目前的|的|\s)*(?:平均学分绩点|平均绩点|学分绩点|绩点|GPA)(?:现在|目前|是|为|有|多少|是多少|是什么|怎么样|呢|吗|呀|啊|[？?！!。\s])*$""",
        RegexOption.IGNORE_CASE,
    ).matches(question.trim())
    private val datePattern = Regex("""(?:\d{4}[-年/])?\d{1,2}月\d{1,2}[日号]?|\d{4}-\d{1,2}-\d{1,2}|\d{1,2}/\d{1,2}|大后天|后天|明天|明早|明晚|今天|今晚|昨天|[下本这上]?(?:周|星期)[一二三四五六日天]""")
    private val clock = Regex("""(凌晨|上午|早上|中午|下午|晚上|傍晚|晚|早)?\s*(\d{1,2}|[一二两三四五六七八九十]{1,2})(?:[:：](\d{1,2})|点(半|\d{1,2}分?)?)""")
    private val periods = Regex("""第?(\d{1,2})(?:[-到至~、](\d{1,2}))?节""")
    private val command = Regex("""(?:请)?(?:帮我|给我|为我)?(?:添加|新增|加上|加个|新建|记到待办|加到待办|写入待办|记下|记个|记录一下|记录(?=一条|一个|日程|作业|待办)|记一下|提醒我|安排一下|记(?=作业|待办|日程)|加(?=一个|一条|作业|待办|日程|补课))""")
    private val sensitive = Regex("""密码|验证码|密钥|令牌|cookie|token|api[ _-]?key|学号|手机号|身份证|取件码|\d{8,}""", RegexOption.IGNORE_CASE)
    fun privateQuestion(q: String) = sensitive.containsMatchIn(q)
    fun studyPlan(q: String) = Regex("复习计划|学习计划|复习安排|安排.*复习|安排.*学习").containsMatchIn(q)
    fun nextExam(q: String) = Regex("下一场考试|下场考试|下一门考试|下次考试|最近一场考试").containsMatchIn(q)

    private fun date(token: String, today: LocalDate): LocalDate = when (token) {
        "今天", "今晚" -> today
        "明天", "明早", "明晚" -> today.plusDays(1)
        "后天" -> today.plusDays(2)
        "大后天" -> today.plusDays(3)
        "昨天" -> today.minusDays(1)
        else -> if (token.contains("周") || token.contains("星期")) {
            val weekday = "一二三四五六日天".indexOf(token.last()).coerceAtMost(6)
            val day = today.monday().plusDays(weekday.toLong())
            when (token.first()) {
                '下' -> day.plusWeeks(1)
                '上' -> day.minusWeeks(1)
                '本', '这' -> day
                else -> if (day < today) day.plusWeeks(1) else day
            }
        } else {
            val parts = Regex("""\d+""").findAll(token).map { it.value.toInt() }.toList()
            LocalDate.of(if (parts.size == 3) parts[0] else today.year, parts[parts.size - 2], parts.last())
        }
    }

    /** A proposal is not a write action. Keep general questions/other domains available to the model. */
    fun dayPlan(q: String, today: LocalDate, last: DayPlanRequest? = null): DayPlanRequest? {
        val text = q.trim().replace(" ", "").trimEnd('？', '?', '。', '！', '!')
        if (privateQuestion(text) || Regex("添加|新建|新增|记下|提醒我|写入|记到|加入|加到|帮我记|保存|打卡|补课到|不要规划").containsMatchIn(text)) return null
        val token = datePattern.find(text)?.value
        if (last != null && (token == null || date(token,today)==last.day) && !command.containsMatchIn(text)) {
            if (text in listOf("重新规划","重新安排","没做完","任务没完成","重新排一下")) return last
            if (text in listOf("重置计划","取消避让")) return last.copy(part=DayPart.ALL,reserved=emptyList())
            if (Regex("懒觉|有事|出去|聚餐|吃饭|留出|空出|避开|不排|别排|没空|不方便|开会").containsMatchIn(text)) {
                val range = reserved(text)
                if (range != null) return last.copy(part=DayPart.ALL,reserved=(last.reserved+listOf(range)).distinct().takeLast(16))
            }
        }
        val planVerb = Regex("规划|计划|复习安排|学习安排|怎么(?:安排|过|规划|复习|备考)|如何(?:安排|复习|备考)|怎样(?:安排|复习|备考)|安排(?:一下|下)|给我安排|帮我安排").containsMatchIn(text)
        val multiDay = (token == null && Regex("[本这下]周").containsMatchIn(text)) ||
            Regex("一周|全周|整周|每天|每周|每个周|未来.{0,3}天").containsMatchIn(text) || datePattern.findAll(text).count() > 1
        if (multiDay || Regex("培养(?:方案|计划)|职业|旅游|旅行|预算|留学|项目|健身|运动|论文|购物|饮食|开会|会议|聚餐|看病|面试").containsMatchIn(text)) return null
        val quickFollow = last != null && Regex("""^(?:那|那么|改成|换成|换到|只看|只要|只排|重点看)?(?:${datePattern.pattern})?(?:的)?(?:上午|下午|傍晚|晚上|晚间|早上|早晨|早自习|复习计划|复习)?(?:呢|吧|试试)?$""").matches(text) &&
            (token != null || Regex("上午|下午|晚上|晚间|傍晚|早上|早晨|早自习|复习").containsMatchIn(text))
        if (!quickFollow && (!planVerb || token == null && !Regex("复习计划|学习计划|备考计划|一天|今天|今日|明日|明天|当日").containsMatchIn(text))) return null
        // Explicit multi-event or timed appointments must keep the existing confirmation flow.
        if (command.containsMatchIn(text) && (clock.containsMatchIn(text) || periods.containsMatchIn(text)) && !studyPlan(text)) return null
        val target = when {
            token != null -> date(token,today)
            "明日" in text -> today.plusDays(1)
            quickFollow -> last.day
            else -> today
        }
        val part = when {
            Regex("上午|明早|早上|早晨|早自习").containsMatchIn(text) -> DayPart.MORNING
            "下午" in text -> DayPart.AFTERNOON
            Regex("晚上|晚间|明晚|今晚|傍晚").containsMatchIn(text) -> DayPart.EVENING
            quickFollow -> last.part
            else -> DayPart.ALL
        }
        return DayPlanRequest(target, part, Regex("备考|复习").containsMatchIn(text) || quickFollow && last.review,
            last?.takeIf { quickFollow && it.day == target }?.reserved.orEmpty())
    }

    private fun parseTime(match: MatchResult, token: String?): LocalTime {
        val (_, hour, min, zh) = match.destructured
        val n = "零一二三四五六七八九十"
        var h = hour.toIntOrNull() ?: when {
            hour == "两" -> 2
            hour.startsWith("十") && hour.length == 2 -> 10 + n.indexOf(hour.last())
            hour.length == 1 -> n.indexOf(hour.first())
            else -> -1
        }
        val marker = match.groupValues[1].ifEmpty { token.orEmpty().takeLast(1) }
        if (marker in listOf("下午", "晚上", "傍晚", "晚") && h in 1..11 || marker == "中午" && h in 1..5) h += 12
        if (marker == "凌晨" && h == 12) h = 0
        return LocalTime.of(h, min.toIntOrNull() ?: if (zh == "半") 30 else zh.removeSuffix("分").toIntOrNull() ?: 0)
    }

    fun noticeDraft(text: String, today: LocalDate): Draft = NoticeDeadline.draft(text, today, ::date)

    private fun reserved(text: String): IntRange? {
        val hits = clock.findAll(text).toList()
        if (hits.size == 2) {
            val first = parseTime(hits[0],null)
            var end = parseTime(hits[1],null)
            if (hits[1].groupValues[1].isEmpty() && first.hour>=12 && end.hour in 1..11) end=end.plusHours(12)
            require(end > first)
            return first.toSecondOfDay()/60 until end.toSecondOfDay()/60
        }
        return when {
            Regex("懒觉|不早起|不喜欢早起|上午|早上").containsMatchIn(text) -> 0 until 720
            "下午" in text -> 720 until 1080
            Regex("晚上|晚间|傍晚").containsMatchIn(text) -> 1080 until 1440
            else -> null
        }
    }

    fun wakeMinute(memory: String): Int {
        if (Regex("不早起|不喜欢早起|上午不排").containsMatchIn(memory)) return 720
        val hit = clock.findAll(memory).firstOrNull { memory.substring(it.range.last+1).trimStart().startsWith("起床") }
        return runCatching { hit?.let { parseTime(it,null).toSecondOfDay()/60+30 } }.getOrNull() ?: 0
    }

    fun parse(q: String, now: LocalDateTime, previous: Query? = null): Intent {
        if (officialGpaOnly(q)) return Intent.Read(Query(listOf(Source.PROGRESS)))
        val today = now.toLocalDate()
        val token = datePattern.find(q)?.value
        val day = try { token?.let { date(it, today) } } catch (_: Exception) {
            return Intent.Hint("日期无效，请检查年月日。")
        }
        val range = periods.find(q)?.let {
            val start = it.groupValues[1].toInt()
            start..(it.groupValues[2].toIntOrNull() ?: start)
        }
        val action = command.find(q)
        if (action != null && !Regex("怎么|如何|能否|可以吗|不要|取消|删除|修改|有哪些|了吗").containsMatchIn(q)) {
            val makeup = "补课" in q
            val t = clock.find(q)
            if (Regex("每周|每天|重复|每月").containsMatchIn(q) || datePattern.findAll(q).count() > 1 || clock.findAll(q).count() > 1)
                return Intent.Hint("一次只能添加一个时间点，请分开填写。暂不支持重复日程。")
            if (makeup && range == null) return Intent.Hint("请指定节次，例如「添加补课 明天第3-4节 高数 在A101」。")
            if (!makeup && range != null) return Intent.Hint("日程请使用时刻，例如明天 15:00。按节次添加课程请写「添加补课」。")
            val time = try { t?.let { parseTime(it, token) } } catch (_: Exception) {
                return Intent.Hint("时间无效，请使用 24 小时制，例如 15:30。")
            }
            if (day == null && Regex("日程|提醒我|补课|会议").containsMatchIn(q)) return Intent.Hint("请补充日期，例如「添加日程 明天15:00 组会」。")
            val rest = q.removeRange(action.range).replace(datePattern, "").replace(clock, "").replace(periods, "")
                .trim(' ', '：', ':', '，', ',').replaceFirst(Regex("^(一个|一条|个)?\\s*的?(日程|待办|作业|补课)?[ ：:，,]*"), "").trim()
            val room = if (makeup) rest.substringAfterLast(" 在", "").trim() else ""
            val draft = Draft(if (room.isEmpty()) rest else rest.substringBeforeLast(" 在").trim(), day, time, "作业" in q, range, room)
            return draft.validate(now)?.let { Intent.Hint(it) } ?: Intent.Add(draft)
        }

        fun has(regex: String) = Regex(regex, RegexOption.IGNORE_CASE).containsMatchIn(q)
        // A plan based on named sources is not a request for every agenda module.
        val explicitStudyPlan = studyPlan(q) && has("课表|上课|课程|考试|考场|期末|作业|待办")
        val agenda = has("安排|日程|要做|有什么事|忙不忙|有空(?!教室)|空闲时间|复习计划|学习计划|冲突") &&
            !has("考试安排|课程安排") && !explicitStudyPlan
        val sources = buildList {
            if (agenda || has("课表|上课|有课|什么课|几节课|哪节课|课程安排|调课|补课|下节|下一节|早八|没课|哪上|在哪上|课在哪|几点上|课程表|哪些课|课程时间|哪天上|的课$|天课$|周课$|^课$")) add(Source.CLASSES)
            if (agenda || has("考试|考场|期末|座位|哪天考|什么时候考")) add(Source.EXAMS)
            if (agenda || has("待办|作业|任务|截止|要交|逾期")) add(Source.TASKS)
            if (has("成绩|挂科|绩点|均分|GPA|分数|多少分|不及格")) add(Source.GRADES)
            if (has("通知|公告")) add(Source.NOTICES)
            if (has("学分|学业|毕业|修满")) add(Source.PROGRESS)
            if (has("选课|已选|选了")) add(Source.COURSES)
            if (has("评教|教学评价")) add(Source.EVALUATIONS)
            if (has("培养方案|培养计划")) add(Source.PLAN)
            if (has("教材|课本")) add(Source.BOOKS)
            if (has("空闲教室|空教室|空的教室|空闲的教室|自习|教室.{0,8}(?:空着|空闲|是空|空的)|找.*教室")) add(Source.ROOMS)
            if (has("校历|第几周|周次|开学")) add(Source.CALENDAR)
            if (has("学籍|学制|学号|我的(?:专业(?!课|必修|选修|培养)|学院(?!通知|公告)|年级|班级)|(?:专业|学院|年级|班级)(?:是|叫|信息|是什么)|^(?:专业|学院|年级|班级)$")) add(Source.PROFILE)
            if (has("用电|电费|电量|余电|空调")) add(Source.POWER)
            if (has("快递|取件|包裹|驿站|代取|物流")) add(Source.PARCELS)
            if (has("校园卡|饭卡|餐卡|一卡通|消费|流水|饭钱|餐费")) add(Source.CARD)
            if (has("怎么|如何|入口|功能|服务|设置|天气|菜单")) add(Source.SERVICES)
        }
        val week = day == null && has("本周|这周|下周|上周")
        val start = when {
            day != null -> day
            week -> today.monday().plusWeeks(if ("下周" in q) 1 else if ("上周" in q) -1 else 0)
            agenda || has("最近|近期|未来") -> today
            else -> null
        }
        // “最近” includes day seven (today + 7); week means exactly Monday–Sunday.
        val days = if (week) 7 else if (day == null && has("最近|近期|未来|复习计划|学习计划")) {
            if (Source.EXAMS in sources && !agenda) 8 else 7
        } else 1
        val rooms = listOf(Source.ROOMS)
        val priorRooms = previous?.takeIf { it.sources == rooms }
        // A fresh room question starts clean. Only a room-only continuation may inherit filters.
        val followRooms = priorRooms != null && (sources.isEmpty() || sources == rooms &&
            Regex("^(?:那|那么|换成|改查|换到|改到|同样)").containsMatchIn(q))
        if (sources == rooms || followRooms) {
            val base = if (followRooms) priorRooms else null
            val explicitPeriods = range ?: RoomSemantics.rangeIn(q)
            val campus = RoomSemantics.campusIn(q)
            val building = RoomSemantics.buildingIn(q)
            val floor = RoomSemantics.floorIn(q)
            val room = RoomSemantics.roomIn(q)
            val nowRequest = has("现在|当前节次|当前时段|此刻|这(?:一)?节") && explicitPeriods == null &&
                (start == null || start == today)
            val hasFilter = start != null || explicitPeriods != null || nowRequest ||
                campus.isNotBlank() || building.isNotBlank() || floor != null || room.isNotBlank()
            if (sources == rooms || hasFilter) {
                val useNow = nowRequest || base?.mode == "now" && explicitPeriods == null && (start == null || start == today)
                val locationChanged = campus.isNotBlank() || building.isNotBlank() || floor != null
                return Intent.Read(Query(rooms,
                    date = if (useNow) today else start ?: base?.date,
                    days = if (start != null) days else 1,
                    periods = if (useNow) null else explicitPeriods ?: base?.periods,
                    // A previous exact-room ID must not exclude the newly requested floor or building.
                    keyword = room.ifBlank { if (locationChanged) "" else base?.keyword.orEmpty() },
                    mode = if (useNow) "now" else null,
                    campus = campus.ifBlank { base?.campus.orEmpty() },
                    building = building.ifBlank { if (room.isNotBlank()) "" else base?.building.orEmpty() },
                    floor = floor ?: base?.floor?.takeIf { room.isBlank() },
                ))
            }
        }
        if (sources.isEmpty() && start != null && previous != null) return Intent.Read(previous.copy(date = start, days = days))
        if (sources.isEmpty() && previous != null && has("那|呢|这些|它们|还有|具体|详细|多少|余额|再查")) {
            return Intent.Read(previous.copy(periods = range ?: previous.periods))
        }
        return Intent.Read(Query(sources, start, days, range,
            term = if (Source.GRADES in sources) when {
                has("上学期|上一学期") -> "previous"
                has("本学期|这学期|这个学期") -> "current"
                else -> null
            } else null))
    }
}
