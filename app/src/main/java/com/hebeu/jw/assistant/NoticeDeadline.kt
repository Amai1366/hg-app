package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.todo.LessonLink
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** Parse only unambiguous notice deadlines. Preserve the source and require a human edit otherwise. */
internal object NoticeDeadline {
    private val dateToken = Regex("""(?<!\d)\d{4}[-/]\d{1,2}[-/]\d{1,2}(?!\d)|(?:\d{4}年)?\d{1,2}月\d{1,2}[日号]?|(?<!\d)\d{1,2}/\d{1,2}(?!\d)|大后天|后天|明天|明早|明晚|今天|今晚|昨天|[下本这上]?(?:周|星期)[一二三四五六日天]""")
    private val clockToken = Regex("""(凌晨|上午|早上|中午|下午|晚上|傍晚|晚|早)?\s*(\d{1,2}|[零〇一二两三四五六七八九十]{1,3})(?:[:：](\d{1,2})(?!\d)|[点时](半|[一二三两123]刻|(?:\d{1,2}|[零〇一二两三四五六七八九十]{1,3})分)?)""")
    private val vagueDate = Regex("""下次(?:上)?课|下节课|下周|下星期|下个月|月底|周末|近日|待定|另行通知""")
    private val vagueTime = Regex("""凌晨|上午|早上|中午|下午|傍晚|晚上|早晨|午间|晚间|\d+点\d+|(?:点|时)(?:过|多|左右|一刻|半)|[零一二三四五六七八九十两\d]+分(?:钟)?前截止|[零一二三四五六七八九十两\d]+[～~至到—-][零一二三四五六七八九十两\d]+[点时]|[～~至到—-][零一二三四五六七八九十两\d]+(?:点|时)?(?=前|交|提交|截止|$)""")
    private val weekday = Regex("""(?:周|星期)([一二三四五六日天])""")
    private val nextLesson = Regex("下次(?:上)?课|下节课")
    private val lessonEnd = Regex("""(?:下次(?:上)?课|下节课)\s*(?:后|结束|下课)""")
    private val relativeTime = Regex("""第\s*[零〇一二两三四五六七八九十\d]+(?:[-至到、][零〇一二两三四五六七八九十\d]+)?\s*节|(?:提前|推迟|延后|前|后)\s*[零〇一二两三四五六七八九十\d]+\s*(?:分钟|小时|天|周)|[零〇一二两三四五六七八九十\d]+\s*(?:分钟|小时|天|周)\s*[前后]""")
    private fun num(text: String): Int? {
        text.toIntOrNull()?.let { return it }
        fun digit(c: Char) = "零一二三四五六七八九".indexOf(when(c) { '两' -> '二'; '〇' -> '零'; else -> c }).takeIf { it >= 0 }
        if (text.length == 1 && text != "十") return digit(text[0])
        if (text == "十") return 10
        if (text.indexOf('十') >= 0 && text.count { it == '十' } == 1) {
            val p = text.split('十')
            val ten = if (p[0].isEmpty()) 1 else p[0].singleOrNull()?.let(::digit) ?: return null
            val one = if (p[1].isEmpty()) 0 else p[1].singleOrNull()?.let(::digit) ?: return null
            return ten * 10 + one
        }
        return null
    }
    private fun clock(hit: MatchResult, token: String?): LocalTime? {
        val (marker,hour,minute,suffix) = hit.destructured
        var h = num(hour) ?: return null
        val m = when {
            minute.isNotBlank() -> minute.toInt()
            suffix.isEmpty() -> 0
            suffix == "半" -> 30
            suffix.endsWith("刻") -> (num(suffix.dropLast(1)) ?: return null) * 15
            else -> num(suffix.removeSuffix("分")) ?: return null
        }
        val part = marker.ifEmpty { token.orEmpty().takeLast(1) }
        // "晚上十二点" could mean midnight on either side of a date boundary.
        if (h == 12 && (part in listOf("晚","晚上","傍晚") || token == "今晚" || token == "明晚")) return null
        if (part in listOf("下午","晚上","傍晚","晚") && h in 1..11 || part == "中午" && h in 1..5) h += 12
        if (part == "凌晨" && h == 12) h=0
        return runCatching { LocalTime.of(h,m) }.getOrNull()
    }
    /**
     * Only an otherwise unqualified next-lesson notice may use the authoritative timetable.
     * An extra date/time cannot be silently overwritten with a class start; nor may ambiguous
     * text manufacture an additional task or fall back to the ordinary date-only 23:59 deadline.
     */
    fun resolveNextLesson(plain: Draft, lookup: () -> LessonLink?): Draft {
        if (!nextLesson.containsMatchIn(plain.note)) return plain
        val remaining = nextLesson.replace(plain.note, "")
        val hasExtraTime = plain.date != null || plain.time != null || plain.timeNeedsReview ||
            dateToken.containsMatchIn(remaining) || clockToken.containsMatchIn(remaining) ||
            vagueDate.containsMatchIn(remaining) || vagueTime.containsMatchIn(remaining) ||
            relativeTime.containsMatchIn(remaining) || lessonEnd.containsMatchIn(plain.note)
        val link = if (hasExtraTime) null else lookup()
        val time = link?.let { Instant.ofEpochMilli(it.due).atZone(SCHOOL_ZONE).toLocalTime() }
        val note = when {
            hasExtraTime -> ("下次课与额外日期或时段同时出现，待核对 · " + plain.note).take(500)
            link == null -> ("下次课待核对 · " + plain.note).take(500)
            else -> plain.note
        }
        return plain.copy(title=if (plain.bring) "携带 · "+(link?.course?.name.orEmpty()+" "+plain.title).take(54) else plain.title,
            date=link?.date, time=time, lesson=link, dateNeedsReview=link==null, timeNeedsReview=link==null, note=note)
    }

    fun draft(raw: String, base: LocalDate, resolve: (String,LocalDate)->LocalDate): Draft {
        val line = raw.trim().replace(Regex("""(?<=[\u4e00-\u9fa5]) +(?=[\u4e00-\u9fa50-9])|(?<=[0-9]) +(?=[\u4e00-\u9fa5])"""),"")
            .replace(Regex("""(?<=\d)\s*[:：]\s*(?=\d)"""),":")
        val dates = dateToken.findAll(line).map { it.value }.toList()
        // A bare weekday next to a calendar date is a cross-check, not a second deadline.
        val anchors = dates.filterNot(weekday::matches).ifEmpty { dates }
        val resolved = anchors.map { token -> runCatching { resolve(token,base) }.getOrNull()?.takeUnless { day ->
            day < base && (token.contains("月") || token.contains("/")) && Regex("""\d+""").findAll(token).count() == 2
        } }
        val anchor = resolved.filterNotNull().distinct().singleOrNull()?.takeIf { resolved.none { d -> d == null } }
        val day = anchor?.takeIf { d -> dates.filter(weekday::matches).all {
            "一二三四五六日天".indexOf(it.last()).coerceAtMost(6) + 1 == d.dayOfWeek.value
        } }
        val rest = dateToken.replace(line,"")
        val hits = clockToken.findAll(rest).toList()
        val stripped = clockToken.replace(rest,"")
        val abbreviatedRange = Regex("""[零〇一二三四五六七八九十两\d]+\s*[～~至到—-]\s*[零〇一二三四五六七八九十两\d]+[点时]""").containsMatchIn(rest)
        val approximateClock = hits.any { hit ->
            val before = rest.substring(0,hit.range.first).trimEnd()
            val after = rest.substring(hit.range.last+1).trimStart()
            Regex("""(?:大约|大概|约|差[一二三四五六七八九十两\d]+(?:刻|分))$""").containsMatchIn(before) ||
                Regex("""^(?:左右|前后|多|过|大约|许|钟左右)""").containsMatchIn(after)
        }
        val residualTime = abbreviatedRange || approximateClock || vagueTime.containsMatchIn(stripped) || Regex("""(?:点|时)(?:[零〇一二两三四五六七八九十\d]+)(?!分|刻)""").containsMatchIn(rest) &&
            hits.any { it.value.last() == '点' || it.value.last() == '时' }
        val timeDate = dates.firstOrNull { it == "今晚" || it == "明晚" } ?: dates.firstOrNull()
        val time = hits.singleOrNull()?.takeUnless { residualTime }?.let { clock(it,timeDate) }
        val dateReview = (dates.isNotEmpty() && day == null) || (dates.isEmpty() && vagueDate.containsMatchIn(rest))
        val timeReview = (hits.isNotEmpty() || residualTime || dates.any { it in listOf("明早","明晚","今晚") }) && time == null
        val title = stripped.replace(Regex("""[（(]\s*[)）]"""),"").replace(Regex("^(各位同学|通知|请于|请|[，：: ])+"),"")
            .trim('，','。',' ').ifBlank { line }
        return Draft(title.take(60),day,time,"作业" in line || "提交" in line,
            note=line.take(500), bring=Regex("携带|带上|纸质版").containsMatchIn(line),
            notice=true, dateNeedsReview=dateReview, timeNeedsReview=timeReview)
    }
}
