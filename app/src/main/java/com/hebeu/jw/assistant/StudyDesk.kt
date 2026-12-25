// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.*
import com.hebeu.jw.todo.TodoItem
import com.hebeu.jw.ui.projectionBasis
import com.hebeu.jw.ui.targetAverage
import com.hebeu.jw.ui.Projection
import kotlinx.serialization.Serializable
import java.time.*
import java.time.temporal.ChronoUnit
import java.util.Locale

// v10 stored the document title under "course"; keep that wire name in old desks and .hue files.
@Serializable internal data class StudyNote(
    @kotlinx.serialization.SerialName("course") val title: String,
    val text: String,
    val binding: StudyCourse? = null,
    val reviewedAt: Long? = null,
)
@Serializable internal data class SavedLine(
    val question: String, val text: String, val day: String? = null, val part: String = "ALL",
    val review: Boolean = false, val reserved: List<Int> = emptyList(),
    val sources: List<String> = emptyList(), val date: String? = null, val days: Int = 1,
) {
    fun restore(): Turn {
        val plan = day?.let { DayPlanRequest(LocalDate.parse(it), DayPart.valueOf(part), review, reserved.chunked(2).map { (a,b) -> a..b }) }
        val query = sources.takeIf { it.isNotEmpty() }?.let { Query(it.map(Source::valueOf), date?.let(LocalDate::parse), days) }
        return Turn(question, Answer(text, query=query, dayPlan=plan, notice="历史记录 · 请重新查询后操作。"))
    }
}
@Serializable internal data class ThreadLog(val id: String, val lines: List<SavedLine>)
@Serializable internal data class StudyDesk(
    val memory: String = "", val tone: String = "温柔", val pace: String = "正常",
    val notes: List<StudyNote> = emptyList(), val history: List<ThreadLog> = emptyList(),
    val keep: Boolean = false,
) {
    fun record(id: String, turns: List<Turn>): StudyDesk {
        if (!keep) return this
        val lines = turns.filter { it.answer.draft == null &&
            !Regex("记住|我的记忆|我的偏好|查课件").containsMatchIn(it.question) && !AssistantRules.privateQuestion(it.question) &&
            it.answer.queries.none { q -> q.sources.any { source -> source.localOnly } } &&
            it.answer.facts.none { f -> f.source.localOnly } }.takeLast(10).map { (q, answer) ->
            val plan = answer.dayPlan
            val query = answer.query
            val body = (listOf(answer.text) + answer.facts.map { it.body }).distinct().joinToString("\n")
            SavedLine(q, body.take(1500), plan?.day?.toString(), plan?.part?.name ?: "ALL", plan?.review ?: false,
                plan?.reserved.orEmpty().flatMap { listOf(it.first,it.last) }, query?.sources.orEmpty().map { it.name },
                query?.date?.toString(), query?.days ?: 1)
        }
        if (lines.isEmpty()) return this
        return copy(history=(listOf(ThreadLog(id, lines)) + history.filterNot { it.id == id }).take(8))
    }

    fun greeting(hour: Int): String = when (tone) {
        "高冷" -> if (hour >= 22) "该休息了。" else "先做一件事。"
        "活泼" -> if (hour >= 22) "收工啦，明天再战！" else "开工喵！今天先做什么？"
        "毒舌" -> if (hour >= 22) "别跟枕头赌气了。" else "计划写得再好，也得动手呀。"
        else -> when (hour) {
            in 5..11 -> "早呀，慢慢来就好"
            in 12..17 -> "下午好，记得歇一歇"
            else -> "晚上好，给自己留点时间"
        }
    }
}

internal fun periodReport(todos: List<TodoItem>, today: LocalDate, weekly: Boolean): Answer {
    val start = if (weekly) today.monday() else today
    val end = start.plusDays(if (weekly) 7 else 1)
    fun Long.day() = Instant.ofEpochMilli(this).atZone(SCHOOL_ZONE).toLocalDate()
    val due = todos.filter { it.dueAt?.day()?.let { d -> d >= start && d < end } == true }
    val finished = todos.count { it.done && it.doneAt?.day()?.let { d -> d in start..today } == true }
    val done = due.count { it.done }
    val next = todos.filterNot { it.done }.sortedBy { it.dueAt }.filter {
        it.dueAt?.day()?.let { d -> d >= end && d < end.plusDays(if (weekly) 7 else 1) } == true }
    return Answer(buildString {
        appendLine(if (weekly) "本周总结 · $start 至 ${end.minusDays(1)}" else "今日总结 · $today")
        appendLine("期间完成 $finished 项。到期 ${due.size} 项" +
            if (due.isEmpty()) "，暂无完成率。" else "，已完成 $done 项（${done*100/due.size}%）。")
        due.filterNot { it.done }.sortedBy { it.dueAt }.take(4).forEach { appendLine("待处理 · ${it.title}") }
        appendLine((if (weekly) "下周" else "明天") + "到期 ${next.size} 项")
        next.take(5).forEach { appendLine("${it.dueAt?.day()} · ${it.title}") }
        append("按本机待办统计。可继续问「规划明天」。")
    }, localAction="查看作业待办" to "todos")
}

internal data class TermResult(val label: String, val score: Double, val credits: Double)

internal fun gradeReview(rows: List<GradeItem>, official: Double?, question: String): Answer {
    val basis = projectionBasis(rows)
    fun Double.fmt() = String.format(Locale.ROOT,"%.2f",this)
    val trend = basis.included.groupBy { it.termKey.ifBlank { it.termLabel } }.toSortedMap().values.toList()
        .takeLast(8).mapNotNull { grades ->
            val term = projectionBasis(grades)
            TermResult(grades.first().termLabel.ifBlank { grades.first().termKey }.ifBlank { "学期未标明" },
                term.average ?: return@mapNotNull null,term.credits)
        }
    return Answer(buildString {
        appendLine("学业分析 · 官方累计绩点 ${official ?: "未取得"}")
        appendLine("百分制加权均分 ${basis.average?.fmt() ?: "暂无"} · 纳入 ${basis.credits.fmt()} 学分，排除 ${basis.excluded.size} 条重修或口径不明记录")
        trend.forEach { appendLine("${it.label} · ${it.score.fmt()} 分 · ${it.credits.fmt()} 学分") }
        if (basis.included.isNotEmpty()) {
            appendLine("优先复盘 · 按距离满分的分差与学分乘积排序")
            basis.included.sortedByDescending { (100-it.scoreValue!!) * it.credit!! }.distinctBy { it.courseName }.take(3).forEach {
                appendLine("${it.courseName} ${it.scoreValue} 分 · ${it.credit} 学分")
            }
            appendLine("先复做错题，次日闭卷回忆。历史成绩仅供复盘。")
        }
        val target = Regex("""(?:目标|均分|达到)\s*(\d+(?:\.\d+)?)""").find(question)?.groupValues?.get(1)?.toDoubleOrNull()
        val remaining = Regex("""(\d+(?:\.\d+)?)\s*学分""").find(question)?.groupValues?.get(1)?.toDoubleOrNull()
        if ("绩点" in question || "GPA" in question.uppercase()) {
            val g = Regex("""(?:绩点|GPA).*?(\d+(?:\.\d+)?)""",RegexOption.IGNORE_CASE).find(question)?.groupValues?.get(1)?.toDoubleOrNull()
            if (g != null && official != null) appendLine("距目标绩点 ${(g-official).coerceAtLeast(0.0).fmt()}。")
            append("不将百分制成绩换算为官方绩点。")
        } else when (val result = targetAverage(basis,target,remaining)) {
            is Projection.Needed -> append("试算未来加权均分需 ${result.score.coerceAtLeast(0.0).fmt()} 分" + if (result.score>100) "，超出百分制范围。" else "。")
            is Projection.Fixed -> append(if (result.achieved) "已达均分目标。" else "没有新增学分可调整。")
            else -> append("试算可问「目标均分85，还剩20学分」。")
        }
    },trend=trend)
}

internal fun examReview(rows: List<ExamItem>, today: LocalDate): Answer {
    val dates = rows.mapNotNull { exam -> examDay(exam)?.let { it to exam } }.filter { it.first >= today }.sortedBy { it.first }
    return Answer(buildString {
        appendLine("考试倒计时 · 当前学期")
        dates.take(10).forEach { (d,e) ->
            val n = ChronoUnit.DAYS.between(today,d)
            appendLine("${e.courseName} · $d ${e.startTime} · ${if (n==0L) "今天，核对场次" else "还有 $n 天"}")
            appendLine(when { n > 7 -> "梳理章节，每天自测一节"; n > 2 -> "限时练习，整理易错点"; else -> "回顾错题，核对考场和证件" })
        }
        if (dates.isEmpty()) appendLine("没有可确认日期的近期场次。")
        if (rows.any { examDay(it)==null }) appendLine("另有日期未定的考试，请核对教务。")
        append("问「明天复习计划」可安排复习时段。")
    })
}
