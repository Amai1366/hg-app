package com.hebeu.jw.ui

import com.hebeu.jw.assistant.RoomSemantics
import com.hebeu.jw.data.model.FreeRoom
import com.hebeu.jw.data.model.PeriodClock
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.todo.TodoItem
import java.time.Instant
import java.time.LocalDateTime

internal data class GapAction(val room: FreeRoom, val task: TodoItem, val start: Int, val end: Int)

/** Show a suggestion only after a complete live lookup for this gap. No extra request, persistence or access. */
internal fun suggestGapAction(
    gap: StudyRoomGap, ranked: List<FreeRoom>, todos: List<TodoItem>, now: LocalDateTime,
    state: RoomsUiState, termKey: String
): GapAction? {
    val q = state.query ?: return null
    if (state.loading || state.fromCache || state.error != null || state.warning != null ||
        q.term.key != termKey || q.week != gap.week || q.weekday != gap.date.dayOfWeek.value ||
        q.periods != gap.periods || now.toLocalDate() != gap.date || gap.preferredCampus.isBlank()) return null
    val epoch = now.atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
    if (state.updatedAt <= 0 || epoch - state.updatedAt !in 0L..15 * 60_000L) return null
    val room = ranked.firstOrNull { it.name.isNotBlank() && RoomSemantics.campus(it.campus) == gap.preferredCampus } ?: return null
    val nowMinute = now.hour * 60 + now.minute
    val deadlines = todos.filter { it.isHomework && !it.done && it.title.isNotBlank() && it.studyMinutes <= 0 && (it.dueAt ?: Long.MAX_VALUE) > epoch }
        .sortedWith(compareBy<TodoItem> { it.dueAt ?: Long.MAX_VALUE }.thenByDescending { it.priority }.thenBy { it.id })
    val scheduled = todos.filter { !it.done && it.studyMinutes > 0 && it.dueAt != null }
    val base = gap.date.atStartOfDay(SCHOOL_ZONE).toInstant().toEpochMilli()
    for (period in gap.periods.filter { PeriodClock.hasTimes(it,it) }) {
        val start = maxOf(PeriodClock.startMin(period), nowMinute + 5)
        if (start > nowMinute + 120) continue
        // Never bridge breaks, reserve 10 minutes before the next class, and do not imply travel time is known.
        val windowEnd = minOf(PeriodClock.endMin(period), nowMinute + gap.minutesUntilNext - 10, start + 25)
        for (task in deadlines) {
            val due = task.dueAt
            val sameDayDue = due?.let { Instant.ofEpochMilli(it).atZone(SCHOOL_ZONE) }?.takeIf { it.toLocalDate() == gap.date }
            val end = minOf(windowEnd, sameDayDue?.let { it.hour * 60 + it.minute } ?: windowEnd)
            if (end - start < 10) continue
            val from = base + start * 60_000L
            val until = base + end * 60_000L
            if (scheduled.any { item -> item.dueAt?.let { it < until && it + item.studyMinutes * 60_000L > from } == true }) continue
            return GapAction(room, task, start, end)
        }
    }
    return null
}
