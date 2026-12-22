package com.hebeu.jw

import com.hebeu.jw.data.model.*
import com.hebeu.jw.data.parse.*
import com.hebeu.jw.notify.ScheduleSnapshotStore
import com.hebeu.jw.schedule.*
import com.hebeu.jw.ui.isCourseSelectionWebPath
import com.hebeu.jw.ui.overlappingWith
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AcademicUserJourneyRegressionTest {
    private val term = Term(2026, 1)
    private val monday = LocalDate.of(2026, 8, 31)
    private val c = CourseSession("实验", weekday = 1, startPeriod = 1, endPeriod = 2, weeks = setOf(1))

    @Test fun normalCourseWithUnknownWeeksIsPendingNotAbsent() {
        val raw = parseSchedule("""{"kbList":[{"kcmc":"实验","xqj":"1","jcs":"1-2","zcd":"待定"}]}""", term)
        val projected = ScheduleResolver.effectiveSchedule(raw, 1, monday, emptyList())
        assertTrue(projected.sessions.isEmpty())
        assertEquals("实验", projected.practical.single().name)
        val snap = ScheduleSnapshotStore.fromSchedule(raw, term, 1, monday)
        assertTrue(snap.estimated)
        assertTrue(ScheduleSnapshotStore.sessionsOn(snap, monday).isEmpty())
    }

    @Test fun overnightAndMondayAdvanceTheSchoolAnchorNotTheGuessedStart() {
        assertEquals(8, advanceTeachingWeek(8, monday, monday.plusDays(1)))
        assertEquals(9, advanceTeachingWeek(8, monday.plusDays(6), monday.plusDays(7)))
        assertNull(advanceTeachingWeek(30, monday, monday.plusDays(7)))
    }

    @Test fun noSchoolWeekBeforeEstimatedStartOrAfterRange() {
        assertNull(estimatedTeachingWeek(term, monday.minusWeeks(3)))
        assertEquals(1, estimatedTeachingWeek(term, monday))
        assertEquals(20, estimatedTeachingWeek(term, monday.plusWeeks(19)))
        assertNull(estimatedTeachingWeek(term, monday.plusWeeks(20)))
        assertNull(estimatedTeachingWeek(Term(2026, 3), monday))
    }

    @Test fun staleWidgetDiffersFromAnEmptyDayWithinItsTerm() {
        val snapshot = ScheduleSnapshotStore.fromSchedule(ScheduleData(term, listOf(c)), term, 1, monday)
        assertTrue(ScheduleSnapshotStore.inTerm(snapshot, monday.plusDays(1)))
        assertTrue(ScheduleSnapshotStore.sessionsOn(snapshot, monday.plusDays(1)).isEmpty())
        assertFalse(ScheduleSnapshotStore.inTerm(snapshot, monday.plusWeeks(24)))
        assertFalse(ScheduleSnapshotStore.inTerm(snapshot, monday.minusDays(1)))
    }

    @Test fun calendarExportReportsExactlyTheEventsItWrites() {
        val regular = Occurrence("a", monday, 1, 2, "数学")
        val late = regular.copy(key = "b", startPeriod = 13, endPeriod = 14)
        val report = IcsExport.generate(listOf(regular, regular, late), 0)
        assertEquals(1, report.written)
        assertEquals(2, report.omitted)
        assertEquals(report.written, report.content.lines().count { it == "BEGIN:VEVENT" })
        assertFalse(PeriodClock.hasTimes(13, 14))
        assertEquals(0, IcsExport.generate(listOf(late), 0).written)
    }

    @Test fun missingCreditsAreNeverPresentedAsAWeightedAverage() {
        val a = GradeItem("A", scoreValue = 80.0, gpa = 3.0)
        val b = GradeItem("B", scoreValue = 100.0, gpa = 4.0)
        val missing = computeStats(listOf(a,b))
        assertNull(missing.weightedAvg)
        assertNull(missing.avgGpa)
        val partial = computeStats(listOf(a, b.copy(credit = 1.0)))
        assertEquals(100.0, partial.weightedAvg!!, 0.0)
        assertEquals(1, partial.weightedCount)
        assertEquals(2, partial.scoredCount)
        assertEquals(1, partial.weightedGpaCount)
    }

    @Test fun overlappingGridCellExposesAllSameDayChoices() {
        val a = Occurrence("a", monday, 1, 4, "实训")
        val b = Occurrence("b", monday, 2, 3, "讲座")
        val c = b.copy(key = "c", date = monday.plusDays(1))
        assertEquals(listOf(a,b), overlappingWith(listOf(a,b,c),b))
    }

    @Test fun returningFromActualSelectionPortalAlsoInvalidatesSchedule() {
        assertTrue(isCourseSelectionWebPath("/xsxk/xsxk_index.html?gnmkdm=N253512"))
        assertTrue(isCourseSelectionWebPath("/xkcx/results"))
        assertFalse(isCourseSelectionWebPath("/other/page?next=/xsxk/"))
    }
}
