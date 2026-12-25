// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui

import com.hebeu.jw.changes.ChangeEvent
import com.hebeu.jw.changes.ChangeFeed
import com.hebeu.jw.data.model.PeriodClock
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.todo.TodoItem
import java.time.Instant
import java.time.LocalDate

internal const val PET_SPEECH_KEY = "home_pet_speech_enabled"
private const val DAY_MS = 86_400_000L

/** The bubble deliberately contains no record text, locations, grades or private task names. */
internal data class PetCue(val key: String, val text: String, val route: String, val id: String? = null)

internal fun choosePetCue(
    home: HomeUiState, feed: ChangeFeed, todos: List<TodoItem>, now: Long, seen: Set<String>,
): PetCue? {
    val moment = Instant.ofEpochMilli(now).atZone(SCHOOL_ZONE)
    val today = moment.toLocalDate()
    val minute = moment.hour * 60 + moment.minute
    val reliable = home.courseConfirmed && !home.fromCache && !home.weekEstimated &&
        home.term != null && home.currentWeek != null && home.termWarning == null && home.courseWarning == null &&
        home.todayWeekday == today.dayOfWeek.value && home.updatedAt > 0 && now-home.updatedAt in 0..DAY_MS
    if (reliable && feed.warning == null && feed.checked["课程"]?.let { now-it in 0..DAY_MS } == true) {
        feed.events.asSequence().filter {
            !it.read && it.term == home.term?.key && now-it.detectedAt in 0..DAY_MS && "change:${it.id}" !in seen &&
                it.kind in setOf("教室变更", "地点已公布", "课程时间") &&
                it.dates.any { date ->
                    (date == today.toString() && PeriodClock.hasTimes(it.start, it.end) && PeriodClock.endMin(it.end) > minute) ||
                        date == today.plusDays(1).toString()
                }
        }.sortedWith(compareBy<ChangeEvent> { e -> e.dates.filter { it >= today.toString() }.minOrNull() }
            .thenBy { it.start }.thenByDescending { it.detectedAt }.thenBy { it.id })
            .firstOrNull()?.let {
                return PetCue("change:${it.id}", when(it.kind) {
                    "课程时间" -> "上课时间变啦"; "地点已公布" -> "教室有消息"; else -> "教室换啦"
                }, "changes", it.id)
            }
    }
    todos.asSequence().filter { t -> !t.done && t.dueAt?.let { it-now in 0..6*3_600_000L } == true &&
        "todo:${t.id}:${t.dueAt}" !in seen }.sortedWith(compareBy<TodoItem> { it.dueAt }.thenBy { it.id })
        .firstOrNull()?.let { return PetCue("todo:${it.id}:${it.dueAt}", if (it.isHomework) "作业快截止啦" else "待办快到点啦", "todos", it.id) }
    if (reliable) {
        home.todayCourses.filter { PeriodClock.hasTimes(it.startPeriod, it.endPeriod) &&
            PeriodClock.startMin(it.startPeriod)-minute in 1..30 }.sortedBy { it.startPeriod }.firstOrNull()?.let {
            val key = "class:$today:${it.startPeriod}:${it.endPeriod}"
            if (key !in seen) return PetCue(key, "下节课快到了", "timetable")
        }
    }
    return null
}


// Stable priority within the user's chosen course module, not a reordering of their dashboard.
internal fun homeChangeOrder(events: List<ChangeEvent>, today: LocalDate): List<ChangeEvent> {
    val day = today.toString()
    val tomorrow = today.plusDays(1).toString()
    fun next(e: ChangeEvent) = e.dates.filter { it >= day }.minOrNull()
    fun urgency(e: ChangeEvent): Int {
        val date = next(e)
        return when {
            date != null && date <= tomorrow && e.kind in setOf("教室变更", "课程时间", "地点已公布", "考试时间", "考场") -> 0
            date != null -> 1
            else -> 2
        }
    }
    return events.filterNot { it.read }.sortedWith(compareBy<ChangeEvent> { urgency(it) }
        .thenBy { next(it) ?: "~" }.thenBy { it.start }.thenByDescending { it.detectedAt }.thenBy { it.id })
}

/** Grade is never disclosed from the home feed; room names are official, not locally edited. */
internal fun homeChangeLabel(event: ChangeEvent): String {
    val day = event.dates.firstNotNullOfOrNull { runCatching { LocalDate.parse(it) }.getOrNull() }
        ?.let { "周" + "一二三四五六日"[it.dayOfWeek.value-1] + " " }.orEmpty()
    return when(event.kind) {
        "教室变更" -> "${day}${event.subject} · 原 ${event.before}，现 ${event.after}"
        "成绩公布" -> "新成绩已公布"
        "成绩更正" -> "已发布成绩有更正"
        else -> event.title
    }
}
