package com.hebeu.jw.changes

import com.hebeu.jw.data.model.*
import com.hebeu.jw.schedule.ScheduleEdit
import com.hebeu.jw.schedule.ScheduleResolver
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

internal data class AcademicConflict(val date: LocalDate, val exam: String, val examTime: String,
                                    val course: String, val periods: String)
/** Positive evidence only. Between periods is not teaching time. Bell times are indicative, not official. */
internal fun academicConflicts(schedule: ScheduleData, exams: List<ExamItem>, edits: List<ScheduleEdit>,
                               asOf: LocalDate, week: Int, now: LocalDateTime): List<AcademicConflict> {
    if (week !in 1..30 || schedule.partialForChanges) return emptyList()
    val out=mutableListOf<AcademicConflict>()
    for (exam in exams) {
        val date=runCatching { LocalDate.parse(exam.date) }.getOrNull() ?: continue
        if (date.isBefore(now.toLocalDate())) continue
        val start=runCatching { LocalTime.parse(exam.startTime) }.getOrNull() ?: continue
        val end=runCatching { LocalTime.parse(exam.endTime) }.getOrNull() ?: continue
        if (!start.isBefore(end) || !LocalDateTime.of(date,end).isAfter(now)) continue
        for (occ in ScheduleResolver.occurrencesOn(schedule,date,week,asOf,edits)) {
            if(!PeriodClock.hasTimes(occ.startPeriod,occ.endPeriod)) continue
            if ((occ.startPeriod..occ.endPeriod).any { p ->
                    start.toSecondOfDay()<PeriodClock.endMin(p)*60 && PeriodClock.startMin(p)*60<end.toSecondOfDay()
                }) out += AcademicConflict(date,exam.courseName,"$start–$end",occ.name,occ.periodText)
        }
    }
    return out.distinct().sortedWith(compareBy({ it.date },{ it.examTime },{ it.course }))
}
