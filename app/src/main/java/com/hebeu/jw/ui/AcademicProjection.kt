package com.hebeu.jw.ui

import com.hebeu.jw.data.model.GradeItem

/** Only planning math. Never produces an inferred GPA or a graduation / scholarship decision. */
internal data class ProjectionBasis(val included: List<GradeItem>, val excluded: List<Pair<GradeItem, String>>) {
    val credits = included.sumOf { requireNotNull(it.credit) }
    val points = included.sumOf { requireNotNull(it.scoreValue) * requireNotNull(it.credit) }
    val average = if (credits > 0.0) points / credits else null
}

internal fun projectionBasis(grades: List<GradeItem>): ProjectionBasis {
    fun identity(g: GradeItem) = if (g.courseCode.isNotBlank()) "code:${g.courseCode.trim()}" else "name:${g.courseName.trim()}"
    val repeats = grades.groupingBy(::identity).eachCount().filterValues { it > 1 }.keys
    val included = mutableListOf<GradeItem>()
    val excluded = mutableListOf<Pair<GradeItem, String>>()
    for (g in grades) {
        val score = g.scoreValue
        val credit = g.credit
        val reason = when {
            identity(g) in repeats || listOf(g.examType, g.nature, g.raw["ksxzmc"].orEmpty()).any { "补考" in it || "重修" in it } ||
                g.raw["cxbj"]?.trim() in setOf("1", "是") -> "多次修读或补考，计分规则待核实"
            score == null || !score.isFinite() || score !in 0.0..100.0 -> "无有效百分制成绩"
            credit == null || !credit.isFinite() || credit <= 0.0 -> "无有效学分"
            else -> null
        }
        if (reason == null) included += g else excluded += g to reason
    }
    return ProjectionBasis(included, excluded)
}

internal sealed interface Projection {
    object Missing : Projection
    data class Fixed(val achieved: Boolean) : Projection
    data class Needed(val score: Double) : Projection
}

internal fun targetAverage(basis: ProjectionBasis, target: Double?, remaining: Double?): Projection {
    if (target == null || !target.isFinite() || target !in 0.0..100.0 || remaining == null ||
        !remaining.isFinite() || remaining < 0.0 || basis.average == null) return Projection.Missing
    if (remaining == 0.0) return Projection.Fixed(basis.average >= target)
    return Projection.Needed(target + (target * basis.credits - basis.points) / remaining)
}

internal fun finalExamNeeded(target: Double?, usual: Double?, usualPercent: Double?): Projection {
    if (listOf(target, usual, usualPercent).any { it == null || !it.isFinite() || it !in 0.0..100.0 }) return Projection.Missing
    val t = requireNotNull(target); val u = requireNotNull(usual); val w = requireNotNull(usualPercent)
    if (w == 100.0) return Projection.Fixed(u >= t)
    return Projection.Needed((t * 100.0 - u * w) / (100.0 - w))
}