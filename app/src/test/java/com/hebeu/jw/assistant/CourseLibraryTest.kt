// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.ExamItem
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.schedule.ScheduleResolver
import com.hebeu.jw.ui.PersonalArchive
import java.time.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class CourseLibraryTest {
    private val term = Term(2026,1)
    private val course = CourseSession("测试力学","示例教师",1,1,2,setOf(1),
        room="A101",className="教学班1",courseCode="M001")
    private val schedule = ScheduleData(term, listOf(course, course.copy(weekday=2)))
    private val ref = studyCourses(schedule).single()
    private val monday = LocalDate.of(2026,9,7)
    private val occ = ScheduleResolver.occurrencesForWeek(schedule,1,monday,emptyList()).first()

    @Test fun twoChaptersLinkToSameCourseWithoutReplacingEachOther() {
        val a = StudyNote("第一章","力学是研究物体运动的科学。",ref)
        val b = StudyNote("第二章","动量是质量与速度的乘积。",ref)
        val desk = StudyDesk(notes=listOf(a))
        assertNull(desk.noteIssue(b))
        assertNotNull(desk.noteIssue(a.copy(text="禁止覆盖")))
        assertEquals(ref,courseForOccurrence(schedule,occ))
        assertEquals(2,desk.copy(notes=desk.notes+b).notes.count { it.binding==ref })
    }
    @Test fun oldAndNewFilesKeepWireCompatibilityForUpgrade() {
        val old = Json.decodeFromString<StudyDesk>("""{"notes":[{"course":"测试力学","text":"旧正文"}]}""")
        val n = old.notes.single()
        assertEquals("测试力学",n.title)
        assertNull(n.binding)
        assertNull(n.reviewedAt)
        assertNull(old.noteIssue(n.copy(binding=ref),n))
        val archive = PersonalArchive("synthetic",true,notes=listOf(n.copy(binding=ref,reviewedAt=100)))
        assertEquals(archive,Json.decodeFromString<PersonalArchive>(Json.encodeToString(archive)))
        val oldArchive = Json.decodeFromString<PersonalArchive>("""{"owner":"synthetic","demo":true,"notes":[{"course":"力学","text":"摘要"}]}""")
        assertNull(oldArchive.notes!!.single().binding)
    }
    @Test fun sameTitleDifferentSemesterOrSectionIsNotTheSameDocument() {
        val later = studyCourses(schedule.copy(term=Term(2026,2))).single()
        val section = studyCourses(schedule.copy(sessions=listOf(course.copy(className="2")))).single()
        val desk=StudyDesk(notes=listOf(StudyNote("概论","测试正文",ref)))
        for (other in listOf(later,section)) {
            assertNotEquals(ref,other)
            assertNull(desk.noteIssue(StudyNote("概论","测试正文",other)))
            assertFalse(desk.notes.any { it.binding==other })
        }
    }
    @Test fun ambiguousMakeupOrPartialScheduleNeverInheritsNotesByName() {
        val a=course.copy(groupName="A")
        val b=course.copy(groupName="B")
        val split=schedule.copy(sessions=listOf(a,b))
        assertEquals(2,studyCourses(split).size)
        assertNull(courseForOccurrence(split,occ.copy(key="add:test")))
        assertNull(courseForOccurrence(schedule.copy(partialForChanges=true),occ))
        assertTrue(studyCourses(schedule.copy(sessions=listOf(course.copy(courseCode="",className="")))).isEmpty())
        val correct = ScheduleResolver.occurrencesForWeek(split,1,monday,emptyList()).first()
        assertEquals("A",courseForOccurrence(split,correct)?.course?.group)
    }
    @Test fun examsRequireSameTermAndAnUnambiguousCourse() {
        val exam=ExamItem("测试力学",courseCode="M001")
        assertTrue(ref.examMatches(exam,term.key,listOf(ref)))
        assertFalse(ref.examMatches(exam,"2025-1",listOf(ref)))
        assertFalse(ref.examMatches(exam.copy(courseCode="M002"),term.key,listOf(ref)))
        val another=ref.copy(course=ref.course.copy(className="其他班"))
        assertFalse(ref.examMatches(exam,term.key,listOf(ref,another)))
    }
    @Test fun reviewStampAndExplicitRelinkDoNotAlterContentOrEvictFiles() {
        val n=StudyNote("第一章","资料正文",ref)
        val stamp=n.copy(reviewedAt=42L)
        val desk=StudyDesk(notes=(1..8).map { if(it==1)n else StudyNote("章节$it","资料正文",ref) })
        assertNull(desk.noteIssue(stamp,n))
        assertEquals(n.text,stamp.text)
        assertNotNull(desk.noteIssue(StudyNote("新资料","正文",ref)))
        assertNotNull(desk.noteIssue(n.copy(title="章节2"),n))
    }
}
