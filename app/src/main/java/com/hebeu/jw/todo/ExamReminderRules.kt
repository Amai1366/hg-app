package com.hebeu.jw.todo

import com.hebeu.jw.changes.ChangeEvent
import com.hebeu.jw.changes.ChangeSnapshots
import com.hebeu.jw.data.model.ExamItem
import com.hebeu.jw.data.model.SCHOOL_ZONE
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalTime

/** Snapshot of the official sitting last accepted by this user; no raw school response. */
@Serializable
data class ExamLink(val term: String, val group: String, val due: Long, val time: String, val room: String, val seat: String) {
    val note get() = listOf(time, room, seat).filter(String::isNotBlank).joinToString(" · ").take(500)
}

internal sealed interface ExamMatch {
    data object Missing : ExamMatch
    data object Ambiguous : ExamMatch
    data class Found(val task: TodoItem) : ExamMatch
}

internal object ExamReminderRules {
    fun title(e: ExamItem) = "考试 · ${e.courseName}".take(80)
    fun start(e: ExamItem): Long? = runCatching { LocalDate.parse(e.date).atTime(LocalTime.parse(e.startTime))
        .atZone(SCHOOL_ZONE).toInstant().toEpochMilli() }.getOrNull()
    fun link(term: String, e: ExamItem): ExamLink? {
        if(term.isBlank() || e.courseName.isBlank()) return null
        return ExamLink(term, ChangeSnapshots.examGroup(e),start(e) ?: return null,
            e.time.trim().take(300),e.room.trim().take(120),e.seat.trim().take(60))
    }
    /** Only one matching school row and one eligible personal record. Never infer identity from room/date. */
    fun match(term: String, e: ExamItem, exams: List<ExamItem>, tasks: List<TodoItem>, changes: List<ChangeEvent>): ExamMatch {
        val target = link(term,e) ?: return ExamMatch.Ambiguous
        if (exams.filter { ChangeSnapshots.examGroup(it) == target.group }.singleOrNull() != e) return ExamMatch.Ambiguous
        val active = tasks.filterNot { it.done }
        val linked = active.filter { it.examLink?.term == term && it.examLink.group == target.group }
        val legacy = active.filter { it.examLink == null && it.title == title(e) && it.courseName == e.courseName.trim().take(60) && it.kind == TodoItem.KIND_TODO }
        if (linked.size>1 || linked.size==1 && legacy.any { it.dueAt == target.due }) return ExamMatch.Ambiguous
        linked.singleOrNull()?.let { return ExamMatch.Found(it) }
        if (legacy.isEmpty()) return ExamMatch.Missing
        if (exams.count { it.courseName == e.courseName } != 1 || legacy.size != 1) return ExamMatch.Ambiguous
        val old = legacy.single()
        // v10 had no stable link. Accept only the exact current start, or one evidenced by the
        // school's before/after comparison for this same term and currently unique sitting.
        val matchedPast = changes.any { event ->
            event.term==term && event.kind=="考试时间" && event.subject==e.courseName &&
                (event.sourceGroup.isEmpty() || event.sourceGroup == target.group) &&
                journalTime(event.before)==old.dueAt && journalTime(event.after)==target.due && old.dueAt!=null
        }
        return if (old.dueAt == target.due || matchedPast) ExamMatch.Found(old) else ExamMatch.Ambiguous
    }
    private fun journalTime(value: String): Long? = runCatching {
        val date = value.substringBefore(' ')
        val clock = value.substringAfter(' ').substringBefore('–')
        LocalDate.parse(date).atTime(LocalTime.parse(clock)).atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
    }.getOrNull()
    fun changed(task: TodoItem, link: ExamLink): Boolean {
        val prev = task.examLink
        return task.dueAt != link.due || if (prev == null) task.note != link.note else
            prev.room != link.room || prev.seat != link.seat || prev.time != link.time
    }
    fun adopt(task: TodoItem, link: ExamLink, now: Long): TodoItem? {
        if (task.done || link.due <= now) return null
        // Personal notes may have been edited. Preserve them instead of replacing them as school text.
        val old = task.examLink
        val keepNotes = old != null && task.note != old.note
        return task.copy(dueAt=link.due, examLink=link, note=if(keepNotes) task.note else link.note, updatedAt=now)
    }
}
