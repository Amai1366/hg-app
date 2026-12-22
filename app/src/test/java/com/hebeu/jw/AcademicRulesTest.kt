package com.hebeu.jw

import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.model.weekMonday
import com.hebeu.jw.data.model.weekdayName
import com.hebeu.jw.data.parse.HtmlUtil
import com.hebeu.jw.data.parse.WeekParser
import com.hebeu.jw.data.parse.computeStats
import com.hebeu.jw.data.parse.parseCurrentWeek
import com.hebeu.jw.data.parse.parseExams
import com.hebeu.jw.data.parse.parseGrades
import com.hebeu.jw.ui.hasOverlappingCourses
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class AcademicRulesTest {
    @Test fun calendarUsesSchoolWeekInsteadOfEstimatedSemesterStart() {
        val sunday = LocalDate.parse("2026-12-20")
        val term = Term(2026, 1)
        assertEquals("2026-12-14", weekMonday(term, 12, 12, sunday).toString())
        assertEquals("2026-12-21", weekMonday(term, 13, 12, sunday).toString())
        assertEquals("2026-08-31", weekMonday(term, 1, null, sunday).toString())
        assertEquals("周四", weekdayName(4))
        assertEquals("周日", weekdayName(7))
        assertEquals("星期待定", weekdayName(0))
    }

    @Test fun unknownPeriodsDoNotRenderAsPeriodZero() {
        assertEquals("节次待定", CourseSession("实习", weekday = 0, startPeriod = 0, endPeriod = 0).periodText)
        assertNull(WeekParser.parsePeriods("1-999999"))
        assertTrue(WeekParser.parse("1-2147483647周").isEmpty())
        assertEquals(setOf(2, 3, 4), WeekParser.parse("4-2周"))
    }

    @Test fun weekFieldCanPrecedeItsName() {
        assertEquals(15, parseCurrentWeek("""<INPUT value=15 name="dqzc">"""))
        assertEquals(8, parseCurrentWeek("let dqzc = 8"))
        assertNull(parseCurrentWeek("var dqzc = 123"))
    }

    @Test fun malformedEntitiesArePreservedWithoutCrashing() {
        assertEquals("&#9999999; &#xD800; 一", HtmlUtil.decodeEntities("&#9999999; &#xD800; &#x4E00;"))
    }

    @Test fun gradeAliasesCannotMistakeStudentForTeacherOrPoisonAverages() {
        val rows = parseGrades("""{"items":[
            {"kcmc":"甲","xm":"学生","cj":"NaN","xf":"-1","jd":"Infinity"},
            {"kcmc":"乙","jsxm":"教师","cj":"86","xf":"2","jd":"3.5"}
        ]}""")
        assertEquals("", rows.first().teacher)
        assertEquals("教师", rows.last().teacher)
        val stats = computeStats(rows)
        assertEquals(2.0, stats.totalCredits, 0.0)
        assertEquals(86.0, stats.weightedAvg)
        assertEquals(3.5, stats.avgGpa)
    }

    @Test fun examTimesAreNormalizedAndValidated() {
        val exam = parseExams("""[{"kcmc":"课程","kssj":"2026年9月1日8：00–9：30"}]""").single()
        assertEquals("08:00", exam.startTime)
        assertEquals("09:30", exam.endTime)
        assertTrue(exam.isPast(LocalDateTime.parse("2026-09-01T09:30")))
        val invalid = parseExams("""[{"kcmc":"待定","kssj":"2026-02-31 27:00"}]""").single()
        assertEquals("", invalid.date)
        assertEquals("", invalid.startTime)
        assertFalse(invalid.isPast())
    }

    @Test fun onlyIntersectingPeriodsOnTheSameDayConflict() {
        val first = CourseSession("甲", weekday = 1, startPeriod = 1, endPeriod = 2)
        val second = first.copy(name = "乙", startPeriod = 2, endPeriod = 3)
        assertTrue(hasOverlappingCourses(listOf(second, first)))
        assertFalse(hasOverlappingCourses(listOf(first, second.copy(weekday = 2))))
        assertFalse(hasOverlappingCourses(listOf(first, second.copy(startPeriod = 3))))
    }
}
