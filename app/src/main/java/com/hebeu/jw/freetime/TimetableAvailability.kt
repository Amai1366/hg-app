package com.hebeu.jw.freetime

import com.hebeu.jw.data.model.PeriodClock
import com.hebeu.jw.data.model.monday
import com.hebeu.jw.schedule.ScheduleResolver
import com.hebeu.jw.ui.TimetableUiState
import java.time.LocalDate

internal fun timetableAvailability(
    state: TimetableUiState,
    monday: LocalDate,
    start: Int,
    end: Int,
    now: Long,
): FreeWeek {
    val schedule = requireNotNull(state.schedule) { "当前还没有可核对的课表。" }
    val info = requireNotNull(state.termInfo) { "学期信息未确认，请先刷新课表。" }
    val current = requireNotNull(state.currentWeek) { "教学周次不明，请先刷新课表。" }
    require(info.current == state.term && schedule.term == state.term && !state.weekEstimated && !info.termEstimated &&
        !info.weekEstimated && state.date.monday() == FreeTime.weekOf(now)) { "请先选择当前学期并同步校方周次。" }
    require(state.error == null && state.warning.isNullOrBlank() && !state.loading && state.updatedAt > 0 &&
        now - state.updatedAt / 1000L in -120L..86_400L) { "课表不完整或超过一天未核对，请先刷新。" }
    require(monday == state.date.monday() || monday == state.date.monday().plusWeeks(1)) { "只能选择本周或下周。" }
    val week = current + if (monday == state.date.monday()) 0 else 1
    require(week in 1..schedule.maxWeek && (schedule.sessions.isNotEmpty() || schedule.practical.isNotEmpty())) {
        "当前没有完整的学期课表，不能把未知当成空闲。"
    }
    val busy = mutableListOf<MinuteSpan>()
    val unknown = mutableListOf<MinuteSpan>()
    fun span(day: Int, first: Int, last: Int): MinuteSpan {
        val base = (day - 1) * 1440
        return if (PeriodClock.hasTimes(first, last)) MinuteSpan(base + PeriodClock.startMin(first), base + PeriodClock.endMin(last))
        else MinuteSpan(base, base + 1440)
    }
    for (occ in ScheduleResolver.occurrencesForWeek(schedule, week, monday, state.termEdits)) {
        (if (PeriodClock.hasTimes(occ.startPeriod, occ.endPeriod)) busy else unknown) += span(occ.weekday, occ.startPeriod, occ.endPeriod)
    }
    // ScheduleResolver intentionally omits unscheduled practices. Do not silently reinterpret them as free.
    for (course in schedule.sessions + schedule.practical) {
        if (course.weeks.isNotEmpty() && week !in course.weeks) continue
        if (course.weeks.isNotEmpty() && course.weekday in 1..7 && PeriodClock.hasTimes(course.startPeriod, course.endPeriod)) continue
        val days = if (course.weekday in 1..7) course.weekday..course.weekday else 1..7
        for (day in days) unknown += span(day, course.startPeriod, course.endPeriod)
    }
    return FreeTime.make(monday, start, end, now, busy, unknown)
}
