package com.hebeu.jw.ui

import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.ScheduleData

internal fun coursesForDay(schedule: ScheduleData?, week: Int, weekday: Int): List<CourseSession> =
    schedule?.let { (it.sessions + it.practical) }.orEmpty()
        .filter { it.weekday == weekday && it.startPeriod > 0 && week in it.weeks }
        .sortedBy { it.startPeriod }

internal fun hasOverlappingCourses(courses: List<CourseSession>): Boolean =
    courses.groupBy { it.weekday }.values.any { day ->
        day.sortedBy { it.startPeriod }.zipWithNext().any { (before, after) ->
            before.endPeriod >= after.startPeriod
        }
    }
