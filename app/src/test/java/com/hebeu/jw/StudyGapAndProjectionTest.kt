package com.hebeu.jw

import com.hebeu.jw.data.model.*
import com.hebeu.jw.data.repo.verifiedPeriodIntersection
import com.hebeu.jw.ui.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class StudyGapAndProjectionTest {
    private val term = Term(2026, 1)
    private val date = LocalDate.of(2026, 12, 23)
    private val lesson = CourseSession("高数", weekday = 3, startPeriod = 7, endPeriod = 8, room = "J01西114")
    private val home = HomeUiState(loading = false, term = term, todayCourses = listOf(lesson),
        todayWeekday = 3, currentWeek = 13, weekEstimated = false, courseAvailable = true, courseConfirmed = true)
    private val exams = ExamsUiState(loading = false, term = term)

    @Test fun gapIncludesOnlyWholePeriodsOnOneSideOfLunch() {
        val morning = studyRoomGap(home, exams, date, 10 * 60 + 50)!!
        assertEquals(listOf(4), morning.periods)
        assertEquals("J01西", morning.preferredBuilding)
        val after = studyRoomGap(home, exams, date, 11 * 60 + 25)!!
        assertEquals(listOf(5,6), after.periods)
        assertEquals(275, after.minutesUntilNext)
    }
    @Test fun noHalfPeriodNoCurrentClassNoGuessedWeek() {
        assertNull(studyRoomGap(home, exams, date, 15 * 60 + 12))
        assertNull(studyRoomGap(home, exams, date, 16 * 60 + 2))
        assertNull(studyRoomGap(home.copy(todayCourses = emptyList()), exams, date, 8 * 60))
        assertNull(studyRoomGap(home.copy(weekEstimated = true), exams, date, 8 * 60))
        assertNull(studyRoomGap(home, exams.copy(term = Term(2025,1)), date, 8 * 60))
        assertNull(studyRoomGap(home, exams.copy(fromCache = true, updatedAt = 1), date, 8 * 60))
    }
    @Test fun scheduledExamRemovedAndAdjacentBoundaryAllowed() {
        fun e(from: String, to: String) = exams.copy(exams = listOf(ExamItem("实验", date = date.toString(), startTime = from, endTime = to)))
        assertEquals(listOf(6), studyRoomGap(home,e("14:00","14:55"),date,13 * 60)!!.periods)
        assertEquals(listOf(5,6), studyRoomGap(home,e("15:40","16:00"),date,13 * 60)!!.periods)
        assertNull(studyRoomGap(home,e("",""),date,13 * 60))
    }
    @Test fun onlySameRoomAcrossEveryPeriodAndFailureNotFree() {
        fun room(id:String, campus:String="A") = FreeRoom(id,id,campus,"教学楼")
        fun list(vararg rows: FreeRoom) = LoadResult.Ok(rows.toList(), updatedAt = 100)
        val first = list(room("101"),room("A105"), room("301","B"))
        val second = list(room("102"),room("A105"), room("301","A"))
        val ok = verifiedPeriodIntersection(listOf(3,4), listOf(first,second.copy(fromCache=true,updatedAt=70)), "A") as LoadResult.Ok
        assertEquals(listOf("A105"),ok.data.map { it.code })
        assertTrue(ok.fromCache); assertEquals(70L,ok.updatedAt)
        assertTrue(verifiedPeriodIntersection(listOf(3,4),listOf(first, LoadResult.Err("离线")),"A") is LoadResult.Err)
        assertEquals(emptyList<FreeRoom>(), (verifiedPeriodIntersection(listOf(3,4), listOf(list(room("101")),list(room("201"))), "A") as LoadResult.Ok).data)
        val anon = list(FreeRoom("101"))
        assertTrue((verifiedPeriodIntersection(listOf(1,2),listOf(anon,anon),"A") as LoadResult.Ok).data.isEmpty())
    }
    @Test fun goalsExcludeUnknownValuesAndAmbiguousAttempts() {
        fun row(name:String,v:Double?,c:Double?,code:String=name) = GradeItem(name,code,scoreValue=v,credit=c)
        val b = projectionBasis(listOf(row("A",80.0,20.0),row("B",null,0.5),row("C",70.0,null),row("D",50.0,1.0),row("D",88.0,1.0),row("E",101.0,1.0)))
        assertEquals(1,b.included.size); assertEquals(5,b.excluded.size)
        assertEquals(95.0,(targetAverage(b,85.0,10.0) as Projection.Needed).score,0.000001)
        assertEquals(Projection.Fixed(true),targetAverage(b,80.0,0.0))
        assertEquals(Projection.Fixed(false),targetAverage(b,81.0,0.0))
        assertTrue((targetAverage(b,100.0,1.0) as Projection.Needed).score > 100)
        assertEquals(Projection.Missing,targetAverage(projectionBasis(emptyList()),85.0,10.0))
        assertEquals(Projection.Missing,targetAverage(b,Double.NaN,10.0))
    }
    @Test fun finalExamIncludes100PercentUsualAndOutOfRange() {
        assertEquals(85.7142857,(finalExamNeeded(84.0,80.0,30.0) as Projection.Needed).score,0.00001)
        assertEquals(Projection.Fixed(true),finalExamNeeded(84.0,85.0,100.0))
        assertEquals(Projection.Missing,finalExamNeeded(84.0,105.0,30.0))
        assertTrue((finalExamNeeded(99.0,40.0,75.0) as Projection.Needed).score > 100)
    }
}