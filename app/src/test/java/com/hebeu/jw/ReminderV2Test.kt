package com.hebeu.jw

import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.notify.DatedReminderSession
import com.hebeu.jw.notify.ScheduleSnapshotStore
import com.hebeu.jw.notify.planClassReminders
import com.hebeu.jw.schedule.ScheduleResolver
import com.hebeu.jw.notify.ReminderSnapshot
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.hebeu.jw.widget.nextWidgetRefresh
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 提醒快照 v2：本地调课后按实际日期生成事件，旧 v1 快照仍可读。 */
class ReminderV2Test {
    private val monday = LocalDate.of(2026, 12, 21)
    private val term = Term(2026, 1)
    private val course = CourseSession("高等数学", weekday = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(17), room = "教1-101")
    private val schedule = ScheduleData(term, listOf(course))

    private fun legacy(dated: List<DatedReminderSession>, data: ScheduleData = schedule) =
        ScheduleSnapshotStore.fromSchedule(data, term, 17, now = monday, updatedAt = 0)
            .copy(version = 2, coverageStart = null, coverageEnd = null, dated = dated)

    @Test fun datedSnapshotPlansMovedOccurrenceInsteadOfOriginalWeekday() {
        val tuesday = monday.plusDays(1)
        val dated = listOf(
            DatedReminderSession(tuesday.toEpochDay(), "高等数学", "", 3, 4, "教1-202", "k1"),
        )
        val snapshot = legacy(dated)
        assertEquals(2, snapshot.version)
        assertEquals(dated, snapshot.dated)
        val now = monday.atTime(8, 0).atZone(SCHOOL_ZONE)
        val planned = planClassReminders(snapshot, now, 15).single()
        assertEquals(tuesday, java.time.Instant.ofEpochMilli(planned.startAtMillis).atZone(SCHOOL_ZONE).toLocalDate())
        assertEquals("教1-202", planned.session.room)
        assertEquals(3, planned.session.startPeriod)
    }

    @Test fun cancelledOccurrenceProducesNoReminderWhenDatedListIsEmpty() {
        val occurrence = ScheduleResolver.occurrencesForWeek(schedule, 17, monday, emptyList()).single()
        val cancel = ScheduleResolver.cancelEdit(occurrence, 1, "c").copy(termKey = term.key)
        fun build(undone: Boolean): ReminderSnapshot {
            val snap = ScheduleSnapshotStore.fromSchedule(schedule, term, 17, now = monday, edits = listOf(cancel.copy(undone = undone)))
            return Json.decodeFromString(Json.encodeToString(snap))
        }
        val snapshot = build(false)
        assertTrue(snapshot.editsApplied && snapshot.dated.isEmpty())
        assertTrue(ScheduleSnapshotStore.sessionsOn(snapshot, monday).isEmpty())
        val now = monday.atTime(7, 0).atZone(SCHOOL_ZONE)
        assertTrue(planClassReminders(snapshot, now, 15).isEmpty())
        val before = monday.atTime(7, 58).atZone(SCHOOL_ZONE)
        assertEquals(before.plusMinutes(5).toInstant().toEpochMilli(), nextWidgetRefresh(snapshot, before))
        val undone = build(true)
        assertEquals(1, planClassReminders(undone, now, 15).size)
        assertEquals(1, ScheduleSnapshotStore.sessionsOn(undone, monday).size)
    }

    @Test fun weekThreeIsStillScheduledBeyondDatedWindow() {
        val later = monday.plusDays(14)
        val dated = listOf(DatedReminderSession(monday.toEpochDay(), "补课", "", 5, 6))
        val snapshot = legacy(dated, ScheduleData(term, listOf(course.copy(weeks = setOf(19)))))
        val before = later.atTime(7, 58).atZone(SCHOOL_ZONE)
        assertEquals(listOf(course.name), planClassReminders(snapshot, before, 15).map { it.session.name })
        assertEquals(before.plusMinutes(2).toInstant().toEpochMilli(), nextWidgetRefresh(snapshot, before))
    }

    @Test fun widgetRefreshUsesDatedSessionsForToday() {
        val dated = listOf(DatedReminderSession(monday.toEpochDay(), "补课", "", 5, 6, "教3-101", "k3"))
        val snapshot = legacy(dated)
        val before = monday.atTime(13, 58).atZone(SCHOOL_ZONE)
        val expected = monday.atTime(14, 0).atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
        assertEquals(expected, nextWidgetRefresh(snapshot, before))
        assertTrue(snapshot.dated.any { it.name == "补课" })
    }
}
