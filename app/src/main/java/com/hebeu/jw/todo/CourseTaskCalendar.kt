package com.hebeu.jw.todo

import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.PeriodClock
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.monday
import com.hebeu.jw.schedule.Occurrence
import com.hebeu.jw.schedule.ScheduleEdit
import com.hebeu.jw.schedule.ScheduleResolver
import com.hebeu.jw.schedule.sessionKey
import java.time.LocalDate
import kotlinx.serialization.Serializable

@Serializable
data class TaskCourse(val name: String, val code: String, val className: String, val group: String, val teacher: String)

@Serializable
data class LessonLink(
    val term: String,
    val course: TaskCourse,
    val key: String,
    val day: Long,
    val start: Int,
    val end: Int,
    /** Other periods in the same teaching week when the user selected this lesson. */
    val siblingSlots: List<String>? = null,
) {
    val date: LocalDate get() = LocalDate.ofEpochDay(day)
    val due: Long get() = date.atStartOfDay(SCHOOL_ZONE).plusMinutes(PeriodClock.startMin(start).toLong()).toInstant().toEpochMilli()
}

private fun CourseSession.taskCourse() = TaskCourse(name.trim(), courseCode.trim(), className.trim(), groupName.trim(), teacher.trim())

/** A local, bounded semester index. Unresolved rows, collisions and uncertain dates are never guessed. */
internal class CourseTaskCalendar(
    val term: String,
    private val byCourse: Map<TaskCourse, List<LessonLink>>,
    private val identityByKey: Map<String, TaskCourse>,
    private val incomplete: Set<TaskCourse>,
) {
    fun future(course: TaskCourse, after: Long): List<LessonLink> =
        if (course in incomplete) emptyList() else byCourse[course].orEmpty().filter { it.due > after }

    fun fromNotice(text: String, now: Long): LessonLink? {
        val course = byCourse.keys.singleOrNull { it.name.length>=2 && it.name in text } ?: return null
        val rows = future(course,now)
        val first = rows.firstOrNull() ?: return null
        return first.takeIf { rows.count { it.due==first.due }==1 }
    }

    fun next(selected: Occurrence, now: Long): LessonLink? {
        val course = identityByKey[selected.key] ?: return null
        val source = byCourse[course].orEmpty().singleOrNull {
            it.key == selected.key && it.day == selected.date.toEpochDay() && it.start == selected.startPeriod
        } ?: return null
        // Exclude overlapping/same-time occurrences, not just an already-started candidate.
        val end = source.date.atStartOfDay(SCHOOL_ZONE).plusMinutes(PeriodClock.endMin(source.end).toLong()).toInstant().toEpochMilli()
        val candidates = future(course, maxOf(now, end - 1)).filter { it.key != source.key }
        val first = candidates.firstOrNull() ?: return null
        return first.takeIf { candidates.count { it.due == first.due } == 1 }
    }

    /** A changed period/date is followed only after an explicit UI choice; absence is never auto-cancelled. */
    fun review(item: TodoItem): LessonReview? {
        val old = item.lesson ?: return null
        if (item.done || old.term != term || old.course in incomplete) return null
        val rows = byCourse[old.course].orEmpty()
        val sameKey = rows.filter { it.key == old.key }
        val sameSlot = rows.singleOrNull { it.day == old.day && it.start == old.start && it.end == old.end }
        // An official timetable may publish no stable occurrence ID after a time change.
        // Propose (never apply) only one unmatched new period with every known sibling still present.
        val weekRows = rows.filter { it.date.monday() == old.date.monday() }
        val bySlot = weekRows.groupBy { "${it.day}:${it.start}:${it.end}" }
        val siblings = old.siblingSlots
        val inferred = if (siblings != null && siblings.size == siblings.distinct().size &&
            bySlot.values.all { it.size == 1 } && bySlot.keys.containsAll(siblings)) {
            (bySlot.keys - siblings.toSet()).singleOrNull()?.let { bySlot[it]?.singleOrNull() }
        } else null
        val match = sameKey.singleOrNull() ?: sameSlot ?: inferred
        return when {
            match == null -> LessonReview(null)
            match.day == old.day && match.start == old.start && match.end == old.end -> null
            else -> LessonReview(match)
        }
    }

    companion object {
        fun build(
            schedule: ScheduleData, week: Int, asOf: LocalDate, edits: List<ScheduleEdit>,
        ): CourseTaskCalendar {
            val rows = schedule.sessions + schedule.practical
            if (schedule.partialForChanges || rows.size > 1_200 || week !in 1..30) {
                return CourseTaskCalendar(schedule.term.key, emptyMap(), emptyMap(), rows.mapTo(mutableSetOf()) { it.taskCourse() })
            }
            val bySession = rows.groupBy(::sessionKey)
            val byTemplateIgnoringRoom = rows.groupBy { sessionKey(it).substringBeforeLast('\u001f') }
            val identities = rows.map { it.taskCourse() }.distinct()
            val incomplete = rows.filter { it.weeks.isEmpty() || it.weekday !in 1..7 || !PeriodClock.hasTimes(it.startPeriod, it.endPeriod) }
                .mapTo(mutableSetOf()) { it.taskCourse() }
            // Without a course code/teaching class/group/teacher there is no evidence that
            // two differently scheduled templates belong to the same teaching group.
            rows.groupBy { it.taskCourse() }.forEach { (id, templates) ->
                if (id.code.isBlank() && id.className.isBlank() && id.group.isBlank() && id.teacher.isBlank() &&
                    templates.map { sessionKey(it) }.distinct().size > 1) incomplete += id
            }
            val byCourse = mutableMapOf<TaskCourse, MutableList<LessonLink>>()
            val identityByKey = mutableMapOf<String, TaskCourse>()
            val firstMonday = asOf.monday().minusWeeks((week - 1).toLong())
            for (w in 1..schedule.maxWeek) {
                val occurrences = ScheduleResolver.occurrencesForWeek(schedule, w, firstMonday.plusWeeks((w - 1).toLong()), edits)
                for (occ in occurrences) {
                    val template = occ.key.substringBeforeLast('@')
                    val current = bySession[template] ?: if (occ.source == Occurrence.SOURCE_MOVED && template.count { it == '\u001f' } == 8)
                        byTemplateIgnoringRoom[template.substringBeforeLast('\u001f')]?.singleOrNull()?.let(::listOf)
                    else null
                    val origin = current.orEmpty().map { it.taskCourse() }.distinct()
                    val id = when {
                        origin.size == 1 -> origin.first()
                        occ.source != Occurrence.SOURCE_MAKEUP -> null
                        // A manual make-up with just a course name is safe only if it identifies one teaching group.
                        else -> identities.singleOrNull { it.name == occ.name.trim() &&
                            (occ.courseCode.isBlank() || it.code == occ.courseCode.trim()) &&
                            (occ.className.isBlank() || it.className == occ.className.trim()) &&
                            (occ.teacher.isBlank() || it.teacher == occ.teacher.trim()) }
                    }
                    if (id == null) {
                        // An ambiguous make-up might be the actual next lesson. Suppress all matching groups.
                        if (occ.source == Occurrence.SOURCE_MAKEUP) incomplete += identities.filter { it.name == occ.name.trim() }
                        continue
                    }
                    if (!PeriodClock.hasTimes(occ.startPeriod, occ.endPeriod)) { incomplete += id; continue }
                    identityByKey[occ.key] = id
                    byCourse.getOrPut(id) { mutableListOf() } += LessonLink(schedule.term.key, id, occ.key, occ.date.toEpochDay(), occ.startPeriod, occ.endPeriod)
                }
            }
            val linked = byCourse.mapValues { (_, values) ->
                values.distinct().groupBy { it.date.monday() }.values.flatMap { peers ->
                    peers.map { link -> link.copy(siblingSlots = peers.filter { it != link }.map { "${it.day}:${it.start}:${it.end}" }.sorted()) }
                }.sortedBy { it.due }
            }
            return CourseTaskCalendar(schedule.term.key, linked, identityByKey, incomplete)
        }
    }
}

internal data class LessonReview(val proposed: LessonLink?)

/** Only displayed while HUE is in the foreground. Never claims a device push was scheduled. */
internal fun inAppReminderActive(item: TodoItem, now: Long): Boolean {
    val due = item.dueAt ?: return false
    val lead = item.remindMinutes?.takeIf { it in 1..10_080 } ?: return false
    return !item.done && now < due && due - now <= lead * 60_000L
}
