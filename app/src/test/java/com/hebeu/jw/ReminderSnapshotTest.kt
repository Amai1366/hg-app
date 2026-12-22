package com.hebeu.jw

import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.PeriodClock
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.notify.ScheduleSnapshotStore
import com.hebeu.jw.notify.classNotificationText
import com.hebeu.jw.notify.planClassReminders
import com.hebeu.jw.widget.nextWidgetRefresh
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.hebeu.jw.notify.ReminderSnapshot
import java.time.LocalDate
import org.junit.Assert.assertTrue

class ReminderSnapshotTest {
    @Test fun snapshotSurvivesSerialization() {
        val term = Term(2026, 1)
        val course = CourseSession("实验课", weekday = 5, startPeriod = 3, endPeriod = 4, weeks = setOf(12))
        val snapshot = ScheduleSnapshotStore.fromSchedule(ScheduleData(term, practical = listOf(course)), term, 12)
        assertEquals(snapshot, Json.decodeFromString<ReminderSnapshot>(Json.encodeToString(snapshot)))
    }

    @Test fun legacyWeeklySnapshotStillWorksWithoutCoverageFields() {
        val raw = """{"termKey":"2026-1","currentWeek":1,"anchorEpochDay":20725,
            "sessions":[{"name":"课","weekday":1,"startPeriod":1,"endPeriod":2,"weeks":[1]}]}"""
        val monday = LocalDate.of(2026, 12, 21)
        val snapshot = Json.decodeFromString<ReminderSnapshot>(raw).copy(anchorEpochDay = monday.toEpochDay())
        assertEquals("课", ScheduleSnapshotStore.sessionsOn(snapshot, monday).single().name)
    }

    @Test fun periodClockMatchesCommonTimetable() {
        assertEquals(8 * 60, PeriodClock.startMin(1))
        assertEquals(8 * 60 + 45, PeriodClock.endMin(1))
        assertEquals(19 * 60, PeriodClock.startMin(9))
        assertEquals(22 * 60 + 30, PeriodClock.endMin(12))
        assertEquals(0, PeriodClock.startMin(13))
        assertEquals(24 * 60, PeriodClock.endMin(13))
        assertEquals("08:00", PeriodClock.timeText(8 * 60))
        assertEquals("", PeriodClock.timeText(0))
    }

    @Test fun snapshotKeepsSchedulableSessionsAndTracksWeeks() {
        val term = Term(2026, 1)
        val valid = CourseSession(
            name = "高等数学",
            teacher = "张老师",
            weekday = 1,
            startPeriod = 1,
            endPeriod = 2,
            weeks = setOf(12, 11, 13),
            weeksRaw = "11-13周",
            room = "教1-101",
        )
        val schedule = ScheduleData(
            term,
            listOf(
                valid,
                valid.copy(name = "星期待定", weekday = 0),
                valid.copy(name = "周次待定", weeks = emptySet()),
                valid.copy(name = "节次待定", startPeriod = 0),
            ),
        )
        val wednesday = LocalDate.of(2026, 12, 16)
        val snapshot = ScheduleSnapshotStore.fromSchedule(schedule, term, currentWeek = 16, now = wednesday)

        assertEquals("2026-1", snapshot.termKey)
        assertEquals(16, snapshot.currentWeek)
        assertEquals(LocalDate.of(2026, 12, 14).toEpochDay(), snapshot.anchorEpochDay)
        val session = snapshot.sessions.single()
        assertEquals("高等数学", session.name)
        assertEquals("张老师", session.teacher)
        assertEquals(listOf(11, 12, 13), session.weeks)
        assertEquals("教1-101", session.room)

        // 同一周周日仍为第 16 周，下周一进入第 17 周，前一周为第 15 周
        assertEquals(16, ScheduleSnapshotStore.weekOn(snapshot, LocalDate.of(2026, 12, 20)))
        assertEquals(17, ScheduleSnapshotStore.weekOn(snapshot, LocalDate.of(2026, 12, 21)))
        assertEquals(15, ScheduleSnapshotStore.weekOn(snapshot, LocalDate.of(2026, 12, 11)))
    }

    @Test fun replanningDuringReminderWindowRecoversUndeliveredClass() {
        val monday = LocalDate.of(2026, 12, 21)
        val term = Term(2026, 1)
        val course = CourseSession("高等数学", weekday = 1, startPeriod = 1, endPeriod = 2,
            weeks = setOf(17), room = "教1-101")
        val snapshot = ScheduleSnapshotStore.fromSchedule(
            ScheduleData(term, listOf(course, course)), term, 17, now = monday,
        )
        val before = monday.atTime(7, 44, 58).atZone(SCHOOL_ZONE)
        val due = monday.atTime(7, 45).atZone(SCHOOL_ZONE)
        val late = monday.atTime(7, 52).atZone(SCHOOL_ZONE)
        val start = monday.atTime(8, 0).atZone(SCHOOL_ZONE)

        val planned = planClassReminders(snapshot, before, 15).single()
        assertEquals(due.toInstant().toEpochMilli(), planned.triggerAtMillis)
        val recovery = planClassReminders(snapshot, late, 15).single()
        assertEquals(planned.key, recovery.key)
        assertEquals(late.toInstant().toEpochMilli(), recovery.triggerAtMillis)
        assertEquals(start.toInstant().toEpochMilli(), recovery.startAtMillis)
        assertTrue(planClassReminders(snapshot, start, 15).isEmpty())
    }

    @Test fun notificationPrioritizesCourseAndRoomAndShowsActualRemainingTime() {
        val text = classNotificationText(
            name = "高等数学", room = "教1-101", teacher = "张老师", startPeriod = 1,
            endPeriod = 2, startMin = 480, startAtMillis = 600_000, nowMillis = 120_000,
        )
        assertEquals("高等数学", text.title)
        assertEquals("教室：教1-101 · 08:00 开始", text.summary)
        assertTrue(text.expanded.startsWith("教室：教1-101"))
        assertTrue(text.expanded.contains("还有 8 分钟上课"))
        assertTrue(text.expanded.contains("第 1-2 节"))
        val unknownRoom = classNotificationText("实验课", "", "", 1, 1, 480, 600_000, 0)
        assertTrue(unknownRoom.summary.startsWith("教室：待定"))
    }

    @Test fun widgetRefreshesWithinFiveMinutesAndAtClassBoundariesAndMidnight() {
        val monday = LocalDate.of(2026, 12, 21)
        val term = Term(2026, 1)
        val course = CourseSession("高等数学", weekday = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(17))
        val snapshot = ScheduleSnapshotStore.fromSchedule(
            ScheduleData(term, listOf(course)), term, 17, now = monday,
        )
        fun millis(hour: Int, minute: Int) = monday.atTime(hour, minute).atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
        assertEquals(millis(7, 35), nextWidgetRefresh(snapshot, monday.atTime(7, 30).atZone(SCHOOL_ZONE)))
        assertEquals(millis(8, 0), nextWidgetRefresh(snapshot, monday.atTime(7, 58).atZone(SCHOOL_ZONE)))
        assertEquals(millis(9, 40), nextWidgetRefresh(snapshot, monday.atTime(9, 37).atZone(SCHOOL_ZONE)))
        assertEquals(millis(10, 5), nextWidgetRefresh(null, monday.atTime(10, 0).atZone(SCHOOL_ZONE)))
        assertEquals(monday.plusDays(1).atStartOfDay(SCHOOL_ZONE).toInstant().toEpochMilli(),
            nextWidgetRefresh(snapshot, monday.atTime(23, 58).atZone(SCHOOL_ZONE)))
    }
}
