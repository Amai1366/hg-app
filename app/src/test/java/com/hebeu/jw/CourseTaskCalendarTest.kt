package com.hebeu.jw

import com.hebeu.jw.data.model.*
import com.hebeu.jw.schedule.*
import com.hebeu.jw.todo.*
import java.time.LocalDate
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class CourseTaskCalendarTest {
    private val monday = LocalDate.of(2026, 9, 7)
    private val now = monday.atStartOfDay(SCHOOL_ZONE).toInstant().toEpochMilli()
    private val term = Term(2026, 1)
    private fun row(day: Int, weeks: Set<Int>, group: String = "甲", p: Int = 3) = CourseSession(
        "高数", "王", day, p, p + 1, weeks, room = "A203", className = "一班", courseCode = "M1", groupName = group)
    private fun calendar(s: ScheduleData, edits: List<ScheduleEdit> = emptyList()) =
        CourseTaskCalendar.build(s, 1, monday, edits)
    private fun occurrences(s: ScheduleData, w: Int = 1, edits: List<ScheduleEdit> = emptyList()) =
        ScheduleResolver.occurrencesForWeek(s, w, monday.plusWeeks((w - 1).toLong()), edits)
    private fun task(lesson: LessonLink) =
        TodoItem("local", "交报告", kind = TodoItem.KIND_HOMEWORK, dueAt = lesson.due, lesson = lesson, remindMinutes = 1440)

    @Test fun cancellationSkipsWeekAndUsesSchoolClock() {
        val s = ScheduleData(term, listOf(row(1, setOf(1, 2)), row(3, setOf(1))))
        val (mon, wed) = occurrences(s)
        val cancel = ScheduleResolver.cancelEdit(wed, now, "停课").copy(termKey = term.key)
        val found = calendar(s, listOf(cancel)).next(mon, now)!!
        assertEquals(monday.plusWeeks(1), found.date)
        assertEquals(monday.plusWeeks(1).atTime(10, 0).atZone(SCHOOL_ZONE).toInstant().toEpochMilli(), found.due)
        assertNull(calendar(s, listOf(cancel)).next(mon, found.due))
    }

    @Test fun followsOnlyTheSelectedGroupAndEffectiveMakeups() {
        val s = ScheduleData(term, listOf(row(1, setOf(1, 3)), row(2, setOf(1), "乙")))
        val selected = occurrences(s).first()
        assertEquals(monday.plusWeeks(2), calendar(s).next(selected, now)!!.date)
        val makeup = ScheduleResolver.addEdit("高数", "王", "B101", monday.plusDays(2), 1, 2, now, "补课").copy(termKey = term.key)
        // Unknown group in a same-name make-up is not assumed to be 甲.
        assertNull(calendar(s, listOf(makeup)).next(selected, now))
        val one = ScheduleData(term, listOf(row(1, setOf(1, 3))))
        val next = calendar(one, listOf(makeup)).next(occurrences(one).first(), now)!!
        assertEquals(monday.plusDays(2), next.date)
        assertEquals(1, next.start)
    }

    @Test fun moveIsAProposalNeverAnAutomaticDeadlineMutation() {
        val s = ScheduleData(term, listOf(row(1, setOf(1, 2))))
        val old = calendar(s).next(occurrences(s).first(), now)!!
        val stored = task(old)
        val target = occurrences(s, 2).first()
        val moved = ScheduleResolver.moveEdit(target, target.date.plusDays(1), 5, 6, null, now, "调课").copy(termKey = term.key)
        val c = calendar(s, listOf(moved))
        val suggestion = c.review(stored)!!.proposed!!
        assertEquals(monday.plusDays(8), suggestion.date)
        assertEquals(old.due, stored.dueAt)
        assertNull(c.review(stored.copy(lesson = null)))
        assertNull(c.review(stored.copy(done = true)))
        assertNull(c.review(stored.copy(lesson = suggestion, dueAt = suggestion.due)))
        assertNull(c.review(stored.copy(lesson = old.copy(term = "other"))))
    }

    @Test fun officialMoveOnlyProposedWhenAllOtherPeriodsStillMatch() {
        val s = ScheduleData(term, listOf(row(1, setOf(1, 2)), row(3, setOf(2))))
        val old = calendar(s).next(occurrences(s).first(), now)!!
        val changed = ScheduleData(term, listOf(row(1,setOf(1)), row(2,setOf(2)), row(3,setOf(2))))
        assertEquals(monday.plusDays(8), calendar(changed).review(task(old))!!.proposed!!.date)
        val ambiguous = changed.copy(sessions = changed.sessions + row(4,setOf(2)))
        assertNull(calendar(ambiguous).review(task(old))!!.proposed)
    }

    @Test fun cancelledTargetRequiresReselectionAndRoomOnlyChangeIsNotAMovedDeadline() {
        val s = ScheduleData(term, listOf(row(1, setOf(1, 2, 3))))
        val old = calendar(s).next(occurrences(s).first(), now)!!
        val target = occurrences(s, 2).first()
        val cancel = ScheduleResolver.cancelEdit(target, now, "cancel").copy(termKey = term.key)
        val c = calendar(s, listOf(cancel))
        assertNotNull(c.review(task(old)))
        assertNull(c.review(task(old))!!.proposed)
        val differentRoom = ScheduleData(term, s.sessions.map { it.copy(room = "B305") })
        assertNull(calendar(differentRoom).review(task(old)))
    }

    @Test fun incompleteAmbiguousOrTermEndFallsBackToManual() {
        val s = ScheduleData(term, listOf(row(1, setOf(1, 3)), row(2, emptySet())))
        assertNull(calendar(s).next(occurrences(s).first(), now))
        val truncated = ScheduleData(term, listOf(row(1, setOf(1, 2))), partialForChanges = true)
        assertNull(calendar(truncated).next(occurrences(truncated).first(),now))
        val end = ScheduleData(term, listOf(row(1, setOf(1))))
        assertNull(calendar(end).next(occurrences(end).first(), now))
        val ambiguous = ScheduleData(term, listOf(row(1,setOf(1,3)), row(2,setOf(1))).map {
            it.copy(courseCode = "", className = "", groupName = "", teacher = "")
        })
        assertNull(calendar(ambiguous).next(occurrences(ambiguous).first(), now))
    }

    @Test fun oldRowsRemainFixedAndBringIsNotHomework() {
        val oldJson = """{"id":"t","title":"老任务","dueAt":123456,"done":true,"courseName":"高数"}"""
        val old = Json.decodeFromString<TodoItem>(oldJson)
        assertEquals(123456L, old.dueAt)
        assertEquals("老任务", old.title)
        assertTrue(old.done)
        assertNull(old.lesson)
        assertFalse(old.systemReminder)
        assertFalse(old.copy(kind=TodoItem.KIND_BRING).isHomework)
    }

    @Test fun systemAlarmNeedsExplicitOptInAndDistinctIdAndUnexpiredDue() {
        val task = TodoItem("one", "带书", dueAt = now + 120_000L, remindMinutes = 1)
        val opted = task.copy(systemReminder = true)
        val spec = taskAlarmPlan(listOf(opted), now).getValue("one")
        assertEquals(now + 60_000L, spec.at)
        assertTrue(taskAlarmPlan(listOf(task),now).isEmpty())
        assertTrue(taskAlarmPlan(listOf(opted,opted.copy(title="另一个")),now).isEmpty())
        assertTrue(taskAlarmPlan(listOf(opted.copy(done=true)),now).isEmpty())
        assertTrue(taskAlarmPlan(listOf(opted.copy(remindMinutes=null)),now).isEmpty())
        assertTrue(taskAlarmPlan(emptyList(),now).isEmpty())
        assertTrue(taskAlarmPlan(listOf(opted),now+120_000L).isEmpty())
        assertNotEquals(spec.signature,taskAlarmPlan(listOf(opted.copy(dueAt=now+240_000L)),now).getValue("one").signature)
        assertNotEquals(spec.signature,taskAlarmPlan(listOf(opted.copy(remindMinutes=2)),now).getValue("one").signature)
    }

    @Test fun expiredSessionsAndAccountSwitchesCannotRestoreSomeoneElsesNotifications() {
        assertTrue(taskOwnerMatches("a",false,false,"a",false,false))
        assertFalse(taskOwnerMatches("a",false,false,"b",false,false))
        assertFalse(taskOwnerMatches("a",false,false,"a",true,false))
        assertFalse(taskOwnerMatches("a",false,false,"a",false,true))
        assertFalse(taskOwnerMatches("a",false,false,null,false,false))
        assertFalse(taskOwnerMatches("demo",true,false,"demo",false,false))
        assertTrue(taskOwnerMatches("demo",true,true,null,false,false))
    }

    @Test fun reminderDoesNotChangeDeadlineOrClaimSystemDelivery() {
        val s = ScheduleData(term, listOf(row(1, setOf(1, 2))))
        val item = task(calendar(s).next(occurrences(s).first(), now)!!)
        val due = item.dueAt!!
        assertFalse(inAppReminderActive(item, due - 86_400_001))
        assertTrue(inAppReminderActive(item, due - 86_400_000))
        assertFalse(inAppReminderActive(item, due))
        assertFalse(inAppReminderActive(item.copy(done = true), due - 100))
        assertFalse(inAppReminderActive(item.copy(remindMinutes = null), due - 100))
        assertEquals(due, item.dueAt)
    }
}
