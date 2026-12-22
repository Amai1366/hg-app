package com.hebeu.jw.data.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Calendar

fun weekdayName(day: Int): String = WEEKDAY_NAMES.getOrNull(day - 1) ?: "星期待定"

fun LocalDate.monday(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

/** 未取得校方校历且缺少周次时的估算开学日；仅作兜底，不代表已核实学期长度。 */
fun termEstimatedStart(term: Term): LocalDate =
    (if (term.number == 1) LocalDate.of(term.year, 8, 31) else LocalDate.of(term.year + 1, 2, 15)).monday()

private fun Term.estimatedStart(): LocalDate = termEstimatedStart(this)

/** Unclamped guess; never label holidays as a teaching week. */
fun estimatedTeachingWeek(term: Term, today: LocalDate, lastWeek: Int = 20): Int? {
    if (term.number !in 1..2) return null
    val w = ChronoUnit.WEEKS.between(termEstimatedStart(term), today.monday()).toInt() + 1
    return w.takeIf { it in 1..lastWeek }
}

fun advanceTeachingWeek(week: Int?, from: LocalDate, to: LocalDate): Int? =
    week?.let { it + ChronoUnit.WEEKS.between(from.monday(), to.monday()).toInt() }?.takeIf { it in 1..30 }

fun estimateWeek(term: Term, now: Calendar = schoolCalendar()): Int {
    val today = now.toInstant().atZone(SCHOOL_ZONE).toLocalDate()
    return (ChronoUnit.WEEKS.between(term.estimatedStart(), today.monday()).toInt() + 1).coerceIn(1, 26)
}

/** 有校方周次时用本周一反推。其他学期只按估计开学日排布。 */
fun weekMonday(term: Term, selectedWeek: Int, reportedWeek: Int?, today: LocalDate): LocalDate =
    if (reportedWeek != null) today.monday().plusWeeks((selectedWeek - reportedWeek).toLong())
    else term.estimatedStart().plusWeeks(selectedWeek - 1L)
