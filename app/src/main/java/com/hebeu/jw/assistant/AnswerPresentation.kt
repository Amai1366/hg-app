package com.hebeu.jw.assistant

import java.time.LocalDateTime

/** A display-only projection of checked evidence. It never changes the original answer or its records. */
internal data class AnswerItem(
    val title: String,
    val detail: String? = null,
    val value: String? = null,
)

internal data class AnswerPresentation(
    val title: String,
    val summary: String? = null,
    val items: List<AnswerItem> = emptyList(),
    val secondary: List<String> = emptyList(),
    val caution: String? = null,
)

private fun joinParts(vararg values: String?) = values.mapNotNull { it?.trim()?.takeIf(String::isNotBlank) }
    .distinct().joinToString(" · ").ifBlank { null }

private val estimate = Regex("估算|待核实|待确认|未核对")
private val cache = Regex("缓存")
private val missing = Regex("^(暂无符合条件|未找到|暂无余额|请先|没有匹配)")
private val rowCount = Regex("^(?:[^\\d]{0,12})?(\\d+) 条(?:，.*)?$")
private val classPeriod = Regex("^(?:\\d{4}-\\d{1,2}-\\d{1,2}\\s+\\S+\\s+)?第\\d+(?:[-–]\\d+)?节\\s+\\d{1,2}:\\d{2}.*")

private fun Fact.uncertainty(): String? = joinParts(
    "学期或周次为估算；请核对实际安排。".takeIf { estimate.containsMatchIn(status) },
    "数据来自缓存，可能不是最新。".takeIf { cache.containsMatchIn(status) },
    "存在未核对范围或不完整记录，详见依据。".takeIf {
        Regex("待核实|待确认|未核对|未排定|无法核对|日期未识别|本页已超出").containsMatchIn(status + body)
    },
)

/** Compact fallback for sources without a dedicated typed record projection. */
private fun Fact.display(): AnswerPresentation {
    presentation?.let { return it.copy(caution = joinParts(it.caution, uncertainty())) }
    if (!available) return AnswerPresentation(source.label, "暂未取得可核对的数据。", caution = body.take(180))
    val lines = body.lines().map(String::trim).filter(String::isNotBlank)
    val empty = lines.firstOrNull { missing.containsMatchIn(it) }
    if (empty != null) {
        // Never turn sample rows offered after a failed match into actual results.
        val text = if (source == Source.CLASSES && estimate.containsMatchIn(status))
            "估算周次内未检出符合条件的课程；不能确认没有课。"
        else empty.take(160)
        return AnswerPresentation(source.label, text, caution = uncertainty())
    }

    val countIndex = lines.indexOfFirst { rowCount.matches(it) }
    val count = lines.getOrNull(countIndex)?.let { rowCount.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }
    val rows = if (countIndex >= 0) lines.drop(countIndex + 1)
        .takeWhile { !Regex("^(未排定|另有|符合条件的上课时段|仅代表|只核对|有 \\d+ 条成绩)").containsMatchIn(it) } else emptyList()
    val items = if (source == Source.CLASSES) {
        rows.zipWithNext().filter { (time, course) -> classPeriod.matches(time) && !classPeriod.matches(course) }
            .map { (time, course) -> AnswerItem(course, time) }
    } else if (source == Source.NOTICES) {
        // Notice bodies are long; the scoped model answer stays primary, never paste the full text here.
        emptyList()
    } else if (countIndex >= 0) {
        rows.take(count ?: 0).map { AnswerItem(it.take(180)) }
    } else emptyList()
    val scope = lines.take(countIndex.coerceAtLeast(0)).joinToString(" · ").take(140).ifBlank { null }
    val concise = if (items.isNotEmpty()) scope else lines.firstOrNull()?.take(180)
    val caution = joinParts(uncertainty(), "返回结果为节选；完整已读数据见依据。".takeIf { "其余未返回" in body || "（节选）" in body })
    return AnswerPresentation(source.label + if (count != null) " · ${count}项" else "", concise, items, caution = caution)
}

private val suggestionStart = Regex("(?m)(?:^|(?<=[。；\\n]))\\s*(?:建议[:：]?|可考虑|可以安排|可以选择|推荐[:：])")

private fun splitSuggestions(text: String): Pair<String, List<String>> {
    val marker = suggestionStart.find(text) ?: return text.trim() to emptyList()
    // A single recommendation-only reply must remain visible as the direct result.
    if (marker.range.first == 0) return text.trim() to emptyList()
    val main = text.substring(0, marker.range.first).trim()
    val suggestions = text.substring(marker.range.first).trim().takeIf(String::isNotEmpty)
    return main to listOfNotNull(suggestions)
}

internal fun Answer.presentation(question: String): AnswerPresentation {
    if (draft != null) return AnswerPresentation("待确认", text)
    if (facts.isEmpty()) return AnswerPresentation(if (notice.isNullOrBlank() || notice.startsWith("历史记录") || notice.contains("缓存") || notice.startsWith("本机分析")) "答复" else "暂未完成查询",
        text.takeIf(String::isNotBlank), secondary = suggestions, caution = notice)

    val reference = queries.firstNotNullOfOrNull { it.date }?.atStartOfDay() ?: LocalDateTime.now(com.hebeu.jw.data.model.SCHOOL_ZONE)
    val asked = (AssistantRules.parse(question, reference) as? Intent.Read)
        ?.query?.sources.orEmpty().toSet()
    val cited = if (synthesized && evidenceIds.isNotEmpty()) facts.filter { it.recordId in evidenceIds } else emptyList()
    val relevant = (cited.ifEmpty { facts }).filter { it.source in asked }.ifEmpty { cited.ifEmpty { facts } }
    val selected = if (cited.isNotEmpty()) relevant else relevant.groupBy { it.source }.values.map { sameSource ->
        // A successful structured match beats broad/no-match attempts when local fallback is shown.
        sameSource.maxByOrNull {
            (if (it.available) 100 else 0) + (if (it.presentation?.items?.isNotEmpty() == true) 50 else 0) +
                (if (it.body.lines().none { row -> missing.containsMatchIn(row) }) 10 else 0) +
                (if ("楼" in it.scope) 1 else 0)
        }!!
    }
    val projections = selected.map { it.display() }
    val first = projections.singleOrNull()
    val failed = selected.any { !it.available }
    val (rawDirect, embedded) = if (synthesized) splitSuggestions(text) else "" to emptyList()
    val uncertainSchedule = selected.any { it.source == Source.CLASSES && estimate.containsMatchIn(it.status) &&
        it.body.lines().any { row -> missing.containsMatchIn(row) } }
    val direct = if (uncertainSchedule) rawDirect.replace(
        Regex("(?<!确认)(?<!断言)(?<!是否)(?:课表无课|没有课程|没有课|无课|没课|全天空闲|一定空闲)"),
        "按估算周次未检出匹配课程（实际仍待核对）",
    ) else rawDirect
    val advice = (suggestions + embedded.filter { AssistantTools.groundedSuggestion(it, selected, question) } +
        projections.flatMap { it.secondary }).distinct().take(4)
    // An explicitly requested study plan is the result, not an optional tip hidden in the disclosure.
    val planRequested = AssistantRules.studyPlan(question)
    val secondary = if (planRequested) emptyList() else advice
    val items = if (first != null) first.items else projections.flatMap { p ->
        if (p.items.isNotEmpty()) p.items else listOfNotNull(p.summary?.let { AnswerItem(p.title, it) })
    }
    val planItems = if (planRequested) advice.mapIndexed { index, adviceText ->
        AnswerItem("复习建议 " + (index + 1), adviceText)
    } else emptyList()
    val visibleItems = planItems + items
    val cap = if (first != null) 16 else 12
    val caution = joinParts(
        notice?.let {
            // The original long fallback copy stays in detail; show a short, truthful status near results.
            if ("未给出可核对" in it || "未取得模型" in it || "不可用" in it) "未能完成模型归纳，显示已核对的数据。" else it.take(140)
        },
        projections.mapNotNull { it.caution }.distinct().joinToString(" · "),
        "另有 ${visibleItems.size - cap} 项已读结果，见回答详情。".takeIf { visibleItems.size > cap },
        "部分所需数据未取得。".takeIf { failed },
    )
    // Structured direct lists already contain the answer; avoid repeating the same paragraph above every row.
    val structuredRoom = first != null && selected.single().source == Source.ROOMS && first.items.isNotEmpty()
    val conciseDirect = if (items.isNotEmpty() && direct.length > 150) {
        val boundary = direct.take(150).indexOfLast { it in "。！？；\n" }
        if (boundary in 20..149) direct.take(boundary + 1) else direct.take(149).trimEnd() + "…"
    } else direct
    val summary = when {
        structuredRoom -> first?.summary
        synthesized && conciseDirect.isNotBlank() -> conciseDirect
        first != null -> first.summary
        else -> "按本次问题汇总已取得的记录。"
    }
    return AnswerPresentation(first?.title ?: "查询结果", summary,
        visibleItems.distinct().take(cap), secondary, caution)
}
