package com.hebeu.jw

import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.notify.ScheduleSnapshotStore
import com.hebeu.jw.notify.planClassReminders
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.schedule.Occurrence
import com.hebeu.jw.schedule.ScheduleEdit
import com.hebeu.jw.schedule.ScheduleResolver
import com.hebeu.jw.schedule.occurrenceKey
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleResolverTest {
    private val term = Term(2026, 1)
    private val monday = LocalDate.of(2026, 10, 5) // 第 12 周周一
    private val math = CourseSession("高等数学", teacher = "王老师", weekday = 1, startPeriod = 1, endPeriod = 2, weeks = (1..16).toSet(), room = "教1-101", courseCode = "MATH", className = "1班")
    private val english = CourseSession("大学英语", teacher = "李老师", weekday = 3, startPeriod = 3, endPeriod = 4, weeks = (1..16).toSet(), room = "教2-305", courseCode = "ENG", className = "2班")
    private val practice = CourseSession("金工实习", weekday = 0, startPeriod = 0, endPeriod = 0, weeks = (10..13).toSet(), room = "工程训练中心")
    private val schedule = ScheduleData(term, sessions = listOf(math, english), practical = listOf(practice))

    @Test fun baseOccurrencesMatchTimetable() {
        val occ = ScheduleResolver.occurrencesForWeek(schedule, 12, monday, emptyList())
        assertEquals(2, occ.size)
        assertEquals(LocalDate.of(2026, 10, 5), occ.first { it.name == "高等数学" }.date)
        assertEquals(LocalDate.of(2026, 10, 7), occ.first { it.name == "大学英语" }.date)
        assertTrue(occ.all { it.source == Occurrence.SOURCE_OFFICIAL })
        // 待定实践课保留在 effective 中，不当作已排课程
        val effective = ScheduleResolver.effectiveSchedule(schedule, 12, monday, emptyList())
        assertEquals(1, effective.practical.size)
        assertEquals(2, effective.sessions.size)
        assertTrue(effective.sessions.all { it.weeks == setOf(12) })
    }

    @Test fun moveAcrossWeeksLeavesOriginalAndAppearsAtTarget() {
        val base = ScheduleResolver.occurrencesForWeek(schedule, 12, monday, emptyList())
        val mathOcc = base.first { it.name == "高等数学" }
        val target = monday.plusWeeks(1) // 第 13 周周一
        val edit = ScheduleResolver.moveEdit(mathOcc, target, 3, 4, "教1-202", 1000L, "e1").copy(termKey = term.key)
        val week12 = ScheduleResolver.occurrencesForWeek(schedule, 12, monday, listOf(edit))
        assertTrue(week12.none { it.name == "高等数学" })
        assertEquals(1, week12.size)
        val week13 = ScheduleResolver.occurrencesForWeek(schedule, 13, target, listOf(edit))
        // 第 13 周周一原本也有一次高等数学（1-2 节），调来的这次是 3-4 节，两次并存而不是覆盖
        assertEquals(2, week13.count { it.name == "高等数学" })
        val moved = week13.single { it.name == "高等数学" && it.source == Occurrence.SOURCE_MOVED }
        assertEquals(target, moved.date)
        assertEquals(3, moved.startPeriod)
        assertEquals(4, moved.endPeriod)
        assertEquals("教1-202", moved.room)
        assertEquals(mathOcc.key, moved.key)
        // 原日期不再占用，目标日期可见
        val onOriginal = ScheduleResolver.occurrencesOn(schedule, monday, 12, monday, listOf(edit))
        assertTrue(onOriginal.none { it.name == "高等数学" })
        val onTarget = ScheduleResolver.occurrencesOn(schedule, target, 12, monday, listOf(edit))
        assertEquals(1, onTarget.count { it.source == Occurrence.SOURCE_MOVED && it.startPeriod == 3 })
    }

    @Test fun cancelIsPerOccurrenceAndUndoRestores() {
        val base = ScheduleResolver.occurrencesForWeek(schedule, 12, monday, emptyList())
        val engOcc = base.first { it.name == "大学英语" }
        val cancel = ScheduleResolver.cancelEdit(engOcc, 2000L, "e2").copy(termKey = term.key)
        assertTrue(ScheduleResolver.occurrencesForWeek(schedule, 12, monday, listOf(cancel)).none { it.name == "大学英语" })
        assertEquals(2, ScheduleResolver.occurrencesForWeek(schedule, 13, monday.plusWeeks(1), listOf(cancel)).size)
        val undone = cancel.copy(undone = true)
        assertEquals(2, ScheduleResolver.occurrencesForWeek(schedule, 12, monday, listOf(undone)).size)
    }

    @Test fun makeupIsAddedOnceAndCanBeUndone() {
        val add = ScheduleResolver.addEdit("补课·物理", "张老师", "教3-101", monday.plusDays(3), 5, 6, 3000L, "e3").copy(termKey = term.key)
        val week = ScheduleResolver.occurrencesForWeek(schedule, 12, monday, listOf(add))
        val makeup = week.single { it.source == Occurrence.SOURCE_MAKEUP }
        assertEquals("补课·物理", makeup.name)
        assertEquals(LocalDate.of(2026, 10, 8), makeup.date)
        assertEquals("add:e3", makeup.key)
        assertTrue(ScheduleResolver.occurrencesForWeek(schedule, 12, monday, listOf(add.copy(undone = true))).none { it.source == Occurrence.SOURCE_MAKEUP })
        assertTrue(ScheduleResolver.occurrencesForWeek(schedule, 13, monday.plusWeeks(1), listOf(add)).none { it.source == Occurrence.SOURCE_MAKEUP })
    }

    @Test fun datedOccurrencesSpanWeeksWithEdits() {
        val base = ScheduleResolver.occurrencesForWeek(schedule, 12, monday, emptyList())
        val mathOcc = base.first { it.name == "高等数学" }
        val target = monday.plusWeeks(1)
        val move = ScheduleResolver.moveEdit(mathOcc, target, 3, 4, null, 1000L, "e1").copy(termKey = term.key)
        val dated = ScheduleResolver.datedOccurrences(schedule, monday, 14, 12, monday, listOf(move))
        // 原周一（10/5）不再有高等数学；目标周一（10/12）有一次原课 + 一次调来的课
        assertTrue(dated.none { it.name == "高等数学" && it.date == monday })
        assertEquals(1, dated.count { it.name == "高等数学" && it.source == Occurrence.SOURCE_MOVED })
        assertEquals(target, dated.first { it.source == Occurrence.SOURCE_MOVED }.date)
        assertEquals(2, dated.count { it.name == "大学英语" })
    }

    @Test fun movedDayFourteenAndRegularDayFifteenSurviveTwoWeeksAway() {
        val sunday = monday.plusDays(13)
        val target = sunday.plusDays(1)
        val data = ScheduleData(term, listOf(math, english.copy(weekday = 7, weeks = setOf(13))))
        val occ = ScheduleResolver.occurrencesOn(data, sunday, 12, monday, emptyList()).single()
        val move = ScheduleResolver.moveEdit(occ, target, 3, 4, now = 1, id = "move").copy(termKey = term.key)
        val historical = ScheduleResolver.cancelEdit(occ, 2, "old").copy(termKey = "2025-1")
        val snap = ScheduleSnapshotStore.fromSchedule(data, term, 12, monday, edits = listOf(move, historical))
        assertTrue(ScheduleSnapshotStore.sessionsOn(snap, sunday).isEmpty())
        assertEquals(listOf(math.name, english.name), ScheduleSnapshotStore.sessionsOn(snap, target).map { it.name })
        val planned = planClassReminders(snap, target.atTime(7, 0).atZone(SCHOOL_ZONE), 15)
        assertEquals(listOf(math.name, english.name), planned.take(2).map { it.session.name })
        assertEquals(monday.minusWeeks(11).toEpochDay(), snap.coverageStart)
        assertEquals(monday.plusWeeks(9).minusDays(1).toEpochDay(), snap.coverageEnd)
    }

    @Test fun validateRejectsBadPeriodsAndOutOfTermDates() {
        assertNull(ScheduleResolver.validate(schedule, 12, monday, monday.plusDays(4), 1, 2))
        assertNotNull(ScheduleResolver.validate(schedule, 12, monday, monday, 0, 2))
        assertNotNull(ScheduleResolver.validate(schedule, 12, monday, monday, 3, 2))
        assertNotNull(ScheduleResolver.validate(schedule, 12, monday, monday, 1, 13))
        assertNotNull(ScheduleResolver.validate(schedule, 12, monday, monday.plusWeeks(40), 1, 2))
        val key = occurrenceKey(math, monday)
        assertEquals("MATH\u001f高等数学\u001f1班\u001f\u001f王老师\u001f1\u001f1\u001f2\u001f教1-101@${monday.toEpochDay()}", key)
        assertEquals(key, occurrenceKey(math.copy(), monday))
    }

    @Test fun describeSummarizesMoveCancelAndMakeup() {
        val occ = ScheduleResolver.occurrencesForWeek(schedule, 12, monday, emptyList()).first { it.name == "高等数学" }
        val move = ScheduleResolver.moveEdit(occ, monday.plusDays(5), 3, 4, null, 1000L, "e1")
        val cancel = ScheduleResolver.cancelEdit(occ, 1000L, "e2")
        val add = ScheduleResolver.addEdit("补课", "", "", monday, 1, 2, 1000L, "e3")
        assertTrue(ScheduleResolver.describe(move).startsWith("高等数学 调至"))
        assertTrue(ScheduleResolver.describe(cancel).contains("停课"))
        assertTrue(ScheduleResolver.describe(add).startsWith("补课 补课"))
    }
}
