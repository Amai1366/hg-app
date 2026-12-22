package com.hebeu.jw

import com.hebeu.jw.data.demo.DemoData
import com.hebeu.jw.data.parse.computeStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoCrossPageConsistencyTest {
    @Test fun selectedCoursesAndTimetableAgreeWithTranscriptCredits() {
        val grades = DemoData.grades.filter { it.termKey == DemoData.currentTerm.key }.associateBy { it.courseName }
        val sessions = DemoData.schedule(DemoData.currentTerm).sessions.groupBy { it.name }
        for (selected in DemoData.selectedCourses) {
            val credit = requireNotNull(grades.getValue(selected.name).credit)
            assertEquals(selected.name, credit, selected.credit.toDouble(), 0.0)
            val occurrences = sessions.getValue(selected.name)
            assertTrue(occurrences.isNotEmpty())
            for (row in occurrences) assertEquals(selected.name, credit, row.credit.toDouble(), 0.0)
        }
    }

    @Test fun demoProgressMatchesWeightedTranscriptNotSimpleAverage() {
        val grades = DemoData.grades
        val gpa = requireNotNull(computeStats(grades).avgGpa)
        assertEquals(3.56, gpa, 0.005)
        assertEquals(gpa, requireNotNull(DemoData.progress.gpa), 0.005)
        assertEquals("3.56", DemoData.progress.gpa.toString())
        assertTrue(kotlin.math.abs(grades.mapNotNull { it.gpa }.average() - gpa) > 0.005)
    }
}
