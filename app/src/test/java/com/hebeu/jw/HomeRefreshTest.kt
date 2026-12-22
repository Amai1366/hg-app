package com.hebeu.jw

import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.EvaluationItem
import com.hebeu.jw.data.model.GradeItem
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.parse.computeStats
import com.hebeu.jw.data.parse.parseExams
import com.hebeu.jw.data.parse.parseNotices
import com.hebeu.jw.data.parse.parseSchedule
import com.hebeu.jw.data.parse.parseTermInfo
import com.hebeu.jw.data.repo.schoolDate
import com.hebeu.jw.ui.coursesForDay
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime

class HomeRefreshTest {
    @Test fun schoolMidnightAndWeekChangeUseNextDaysCourses() {
        val sunday = Instant.parse("2026-12-13T15:59:59Z").toEpochMilli()
        val monday = sunday + 1_000
        assertEquals("2026-12-13", schoolDate(sunday).toString())
        assertEquals("2026-12-14", schoolDate(monday).toString())
        val term = Term(2026, 1)
        val before = CourseSession("周日课程", weekday = 7, startPeriod = 1, endPeriod = 2, weeks = setOf(14))
        val after = CourseSession("周一课程", weekday = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(15))
        val unknown = before.copy(weekday = 1, weeks = emptySet())
        val schedule = ScheduleData(term, listOf(before, after, unknown))
        assertEquals(listOf(before), coursesForDay(schedule, 14, 7))
        assertEquals(listOf(after), coursesForDay(schedule, 15, 1))
        assertTrue(coursesForDay(null, 15, 1).isEmpty())
    }

    @Test fun incompleteTermPracticeAndScoresKeepTheirUncertainty() {
        val info = parseTermInfo("""<select name="xnm"><option value="2026">2026</option></select>
            <select name="xqm"><option value="3">一</option></select>""")!!
        assertTrue(info.termEstimated)
        assertNull(info.currentWeek)
        val practice = parseSchedule("""{"kbList":[],"sjkList":[{"kcmc":"实习","qsjsz":"4-6周"}]}""", Term(2026, 1))
        assertEquals(setOf(4, 5, 6), practice.practical.single().weeks)
        val pending = GradeItem("缓考课程", score = "缓考", credit = 2.0, gpa = 0.0)
        assertEquals(0, computeStats(listOf(pending)).failCount)
        assertNull(computeStats(listOf(pending)).avgGpa)
        assertFalse(EvaluationItem("试验课", status = "未完成").done)
    }

    @Test fun examsUseEndTimeAndSameTitleNoticesKeepBothIds() {
        val exam = parseExams("""{"items":[{"kcmc":"测试","kssj":"2026-12-20 10:00-11:30"}]}""").single()
        assertEquals("11:30", exam.endTime)
        assertFalse(exam.isPast(LocalDateTime.parse("2026-12-20T10:01")))
        assertTrue(exam.isPast(LocalDateTime.parse("2026-12-20T11:45")))
        val notices = parseNotices("""{"items":[{"id":"1","bt":"同标题"},{"id":"2","bt":"同标题"}]}""", null)
        assertEquals(listOf("1", "2"), notices.map { it.id })
    }
}
