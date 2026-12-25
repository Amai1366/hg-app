package com.hebeu.jw

import com.hebeu.jw.changes.*
import com.hebeu.jw.data.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AcademicChangesTest {
    private val term = Term(2026, 1)
    private val mon = LocalDate.parse("2026-09-07")
    private val course = CourseSession("高数", "王老师", 3, 3, 4, setOf(1,2,3), room="A203", className="一班", courseCode="M1")
    private fun snap(vararg c: CourseSession) = ChangeSnapshots.schedule(ScheduleData(term,c.toList()),mon)!!
    private fun AcademicJournal.next(s: ChangeSnapshot, at: Long) = ChangeDiff.apply(this,s,at)
    @Test fun firstDuplicateRevertAndReadSurviveSerialization() {
        val a = snap(course); val b = snap(course.copy(room=" B305 "))
        val base = AcademicJournal().next(a,1)
        assertTrue(base.events.isEmpty())
        val changed = base.next(b,2)
        val event = changed.events.single()
        assertEquals("A203",event.before); assertEquals("B305",event.after)
        assertEquals(listOf("2026-09-09","2026-09-16","2026-09-23"),event.dates)
        val restored = JournalCodec.decode(JournalCodec.encode(changed.markRead(event.id)))
        assertTrue(restored.events.single().read)
        assertEquals(1, restored.next(b,3).events.size)
        assertEquals(2, restored.next(a,4).events.distinctBy { it.id }.size)
        assertEquals(changed, changed.next(a,1))
    }
    @Test fun incompleteCachedAmbiguousAndOtherTermAreNotRoomChanges() {
        assertNull(ChangeSnapshots.schedule(ScheduleData(term),mon))
        assertNull(ChangeSnapshots.schedule(ScheduleData(term,listOf(course.copy(weeks=emptySet()))),mon))
        assertFalse(reliableObservation(LoadResult.Ok(Unit,true,7,null,"/schedule"),false))
        assertFalse(reliableObservation(LoadResult.Ok(Unit,false,7,"回退","/schedule"),false))
        val amb = snap(course, course.copy(room="A204"))
        assertTrue(AcademicJournal().next(amb,1).next(snap(course.copy(room="B305")),2).events.isEmpty())
        val other = ChangeSnapshots.schedule(ScheduleData(Term(2026,2),listOf(course.copy(room="B305"))),mon)!!
        assertTrue(AcademicJournal().next(snap(course),1).next(other,2).events.isEmpty())
    }
    @Test fun absenceIsNotCancellationAndFreshSlotMayAnnounceLocation() {
        val base=AcademicJournal().next(snap(course.copy(room="")),1)
        val announced = base.next(snap(course),2)
        assertTrue("地点已公布" in announced.events.single().title)
        assertFalse(announced.next(snap(course.copy(room="")),3).events.any { "停课" in it.title })
    }
    @Test fun accountBucketsAndUntrustedCompletenessNeverCross() {
        assertNotEquals(ChangeStore.bucket("Aa",false),ChangeStore.bucket("BB",false))
        assertNotEquals(ChangeStore.bucket("示例",false),ChangeStore.bucket("示例",true))
        val partial=ScheduleData(term,listOf(course),partialForChanges=true)
        assertNull(ChangeSnapshots.schedule(partial,mon))
        val a=AcademicJournal().next(snap(course,course.copy(courseCode="E",name="英语",weekday=4)),1)
        val subset=snap(course)
        assertEquals(a,a.next(subset,2))
        val full=subset.copy(counted=true)
        assertEquals("课次待核对",a.next(full,3).events.single().kind)
    }
    @Test fun examAndGradeChangesAreScopedWithoutRevealingScoresInSummary() {
        val first=ExamItem("高数","M1",date="2026-09-09",startTime="10:00",endTime="10:45",room="A",examName="正考")
        fun ex(vararg items:ExamItem)=ChangeSnapshots.exams(term,items.toList())!!
        val init=AcademicJournal().next(ex(first),1)
        val changed=init.next(ex(first.copy(startTime="11:00",endTime="11:45",room="B"),first.copy(examName="补考")),2)
        assertEquals(setOf("考试公布","考试时间","考场"),changed.events.map { it.kind }.toSet())
        val g=GradeItem("高数","M1","80",termKey=term.key)
        fun gs(vararg items:GradeItem)=ChangeSnapshots.grades(items.toList())!!
        val published=AcademicJournal().next(gs(),1).next(gs(g),2)
        val corrected=published.next(gs(g.copy(score="85")),3)
        assertEquals(listOf("成绩更正","成绩公布"),corrected.events.map { it.kind })
        assertFalse(corrected.events.any { it.title.contains("80") || it.title.contains("85") })
        assertEquals("85",corrected.events.first().after)
    }
    @Test fun noticesOnlyUseOfficialIdsAndNeverInferPersonalRelevance() {
        val x=NoticeItem("generated","报到流程")
        assertNull(ChangeSnapshots.notices(listOf(x)))
        val n=x.copy(id="a",serverId=true)
        val m=x.copy(id="b",title="图书馆通知",serverId=true)
        fun snapN(vararg a:NoticeItem)=ChangeSnapshots.notices(a.toList())!!
        val j=AcademicJournal().next(snapN(n),1).next(snapN(m),2).next(snapN(n,m),3)
        assertEquals(listOf("新公告：图书馆通知"),j.events.map { it.title })
    }
    @Test fun conflictsUseSeparateActualPeriodsAndHonorLocalChoiceAfterRoomUpdate() {
        val date=mon.plusDays(2); val now=mon.atStartOfDay()
        val exam=ExamItem("英语",date=date.toString(),startTime="10:00",endTime="10:45")
        val sched=ScheduleData(term,listOf(course))
        fun hits(e:ExamItem,s:ScheduleData=sched,edits:List<com.hebeu.jw.schedule.ScheduleEdit> = emptyList()) =
            academicConflicts(s,listOf(e),edits,mon,1,now)
        assertEquals(1,hits(exam).size)
        assertTrue(hits(exam.copy(date=mon.toString())).isEmpty())
        assertTrue(hits(exam.copy(startTime="10:45",endTime="10:55")).isEmpty())
        assertTrue(hits(exam.copy(startTime="11:40",endTime="12:40")).isEmpty())
        assertTrue(hits(exam.copy(endTime="")).isEmpty())
        val occ=com.hebeu.jw.schedule.ScheduleResolver.occurrencesOn(sched,date,1,mon,emptyList()).single()
        val canceled=com.hebeu.jw.schedule.ScheduleResolver.cancelEdit(occ,1,"cancel").copy(termKey=term.key)
        val changed=sched.copy(sessions=listOf(course.copy(room="B305")))
        assertTrue(hits(exam,changed,listOf(canceled)).isEmpty())
        val move=com.hebeu.jw.schedule.ScheduleResolver.moveEdit(occ,date.plusDays(1),3,4,now=2,id="move").copy(termKey=term.key)
        assertTrue(hits(exam,changed,listOf(move)).isEmpty())
        assertEquals(1,hits(exam.copy(date=date.plusDays(1).toString()),changed,listOf(move)).size)
    }
    @Test fun courseTimeChangeRequiresUniqueClassAndWeek() {
        val changed = AcademicJournal().next(snap(course),1).next(snap(course.copy(startPeriod=5,endPeriod=6)),2)
        assertEquals("课程时间",changed.events.single().kind)
    }
}
