package com.hebeu.jw.ui

import com.hebeu.jw.assistant.RoomSemantics
import com.hebeu.jw.data.model.PeriodClock
import com.hebeu.jw.data.model.SCHOOL_ZONE
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** Candidate from the resolved schedule, never from a selected timetable week or a predicted week. */
internal data class StudyRoomGap(
    val date: LocalDate, val week: Int, val periods: List<Int>,
    val minutesUntilNext: Int, val preferredBuilding: String, val preferredCampus: String,
)

internal fun studyRoomGap(home: HomeUiState, exams: ExamsUiState, date: LocalDate, nowMin: Int): StudyRoomGap? {
    val week = home.currentWeek?.takeIf { it in 1..30 } ?: return null
    if (!home.courseConfirmed || home.weekEstimated || home.courseWarning != null || home.termWarning != null ||
        home.term == null || home.todayWeekday != date.dayOfWeek.value || nowMin !in 0..1439 ||
        exams.term != home.term || exams.error != null || exams.warning != null || exams.loading) return null
    fun stale(at: Long) = at <= 0 || Instant.ofEpochMilli(at).atZone(SCHOOL_ZONE).toLocalDate() != date
    if ((home.fromCache && stale(home.updatedAt)) || (exams.fromCache && stale(exams.updatedAt))) return null
    val day = home.todayCourses
    if (day.any { !PeriodClock.hasTimes(it.startPeriod, it.endPeriod) ||
                nowMin in PeriodClock.startMin(it.startPeriod) until PeriodClock.endMin(it.endPeriod) }) return null
    val next = day.filter { PeriodClock.startMin(it.startPeriod) > nowMin }.minByOrNull { it.startPeriod } ?: return null
    val nextStart = PeriodClock.startMin(next.startPeriod)
    fun minute(raw: String): Int? = runCatching { LocalTime.parse(raw).toSecondOfDay() / 60 }.getOrNull()
    val examsToday = mutableListOf<IntRange>()
    for (e in exams.exams) {
        val examDate = runCatching { LocalDate.parse(e.date) }.getOrNull() ?: return null
        if (examDate != date) continue
        val start = minute(e.startTime) ?: return null
        val end = minute(e.endTime) ?: return null
        if (end <= start || nowMin in start until end) return null
        examsToday += start until end
    }
    val free = (1..12).filter { p ->
        val s = PeriodClock.startMin(p); val e = PeriodClock.endMin(p)
        s >= nowMin && e <= nextStart && examsToday.none { s <= it.last && it.first < e }
    }
    val first = free.firstOrNull() ?: return null
    // Only suggest one contiguous block; never turn lunch or an exam during the break into study time.
    val second = (first + 1).takeIf { p -> p in free &&
        PeriodClock.startMin(p) - PeriodClock.endMin(first) <= 30 &&
        examsToday.none { PeriodClock.endMin(first) <= it.last && it.first < PeriodClock.startMin(p) } }
    val nextBuildings = day.filter { it.startPeriod == next.startPeriod }.map { course ->
        RoomSemantics.buildingIn(course.room).ifBlank {
            Regex("(?i)J[0-9]{2}[东西南北]?(?=[0-9]{3,4}(?![0-9]))").find(course.room)?.value?.uppercase().orEmpty()
        }
    }.distinct()
    return StudyRoomGap(date, week, listOfNotNull(first, second), nextStart - nowMin,
        nextBuildings.singleOrNull().orEmpty(), day.filter { it.startPeriod == next.startPeriod }
            .map { RoomSemantics.campus(it.campus) }.distinct().singleOrNull().orEmpty())
}