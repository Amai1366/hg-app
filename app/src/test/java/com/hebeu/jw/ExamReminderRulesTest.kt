package com.hebeu.jw

import com.hebeu.jw.changes.*
import com.hebeu.jw.data.model.*
import com.hebeu.jw.todo.*
import kotlin.collections.listOf
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ExamReminderRulesTest {
    private val term=Term(2026,1)
    private val e=ExamItem("高等数学",courseCode="A-01",examName="期末",date="2027-01-06",startTime="09:00",endTime="11:00",time="2027-01-06 09:00–11:00",room="A102",seat="12")
    private val original=ExamReminderRules.link(term.key,e)!!
    private val t=TodoItem("t","考试 · 高等数学",original.note,courseName=e.courseName,dueAt=original.due,remindMinutes=120,systemReminder=true,examLink=original)
    private val moved=e.copy(date="2027-01-07",startTime="14:00",endTime="16:00",time="2027-01-07 14:00–16:00",room="B203")
    private val revised=ExamReminderRules.link(term.key,moved)!!
    private fun match(e: ExamItem=moved, items: List<ExamItem> = listOf(e), tasks: List<TodoItem> = listOf(t), journal: List<ChangeEvent> = emptyList()) =
        ExamReminderRules.match(term.key,e,items,tasks,journal)

    @Test fun changeRequiresConfirmAndKeepsOneRecordAndOptIn() {
        assertEquals(ExamMatch.Found(t),match())
        assertTrue(ExamReminderRules.changed(t,revised))
        val updated=ExamReminderRules.adopt(t,revised,0)!!
        assertEquals(t.id,updated.id)
        assertEquals(120,updated.remindMinutes)
        assertTrue(updated.systemReminder)
        assertEquals(revised.due,updated.dueAt)
        assertEquals(original.due,t.dueAt)
        assertFalse(ExamReminderRules.changed(updated,revised))
        assertEquals(setOf(t.id),taskAlarmPlan(listOf(updated),0).keys)
        assertEquals(revised.due-120*60000L,taskAlarmPlan(listOf(updated),0).getValue(t.id).at)
    }
    @Test fun roomOnlyChangeAndEditedPersonalNoteArePreserved() {
        val link=ExamReminderRules.link(term.key,e.copy(room="B201"))!!
        val custom=t.copy(note="带学生证")
        assertTrue(ExamReminderRules.changed(custom,link))
        val updated=ExamReminderRules.adopt(custom,link,0)!!
        assertEquals("带学生证",updated.note)
        assertEquals("B201",updated.examLink?.room)
        assertFalse(ExamReminderRules.changed(updated,link))
    }
    @Test fun noGuessIfDuplicateTermOrNoDate() {
        assertEquals(ExamMatch.Ambiguous,match(items=listOf(moved,moved.copy(room="other"))))
        assertEquals(ExamMatch.Ambiguous,match(tasks=listOf(t,t.copy(id="another"))))
        assertEquals(ExamMatch.Missing,match(tasks=listOf(t.copy(examLink=original.copy(term="old term")))))
        assertNull(ExamReminderRules.link(term.key,e.copy(startTime="")))
        assertNull(ExamReminderRules.adopt(t,revised,revised.due))
        assertNull(ExamReminderRules.adopt(t.copy(done=true),revised,0))
    }
    @Test fun v10LegacyOnlyWhenExactOrOfficialBeforeAndAfterProveMatch() {
        val old=t.copy(examLink=null)
        val before=ChangeSnapshots.exams(term,listOf(e))!!
        val after=ChangeSnapshots.exams(term,listOf(moved))!!
        val events=ChangeDiff.apply(ChangeDiff.apply(AcademicJournal(),before,1L),after,2L).events
        assertEquals(ExamMatch.Found(old),match(e,tasks=listOf(old)))
        assertEquals(ExamMatch.Ambiguous,match(tasks=listOf(old)))
        assertEquals(ExamMatch.Found(old),match(tasks=listOf(old),journal=events))
        assertEquals(ExamMatch.Ambiguous,match(tasks=listOf(old),journal=events.map { it.copy(term="X") }))
        assertEquals(ExamMatch.Ambiguous,match(tasks=listOf(old),journal=events.map { it.copy(sourceGroup="different") }))
    }
    @Test fun oldJsonAndOldJournalReadWithoutNewLinks() {
        assertNull(Json.decodeFromString<TodoItem>("""{"id":"old","title":"考试 · 高等数学"}""").examLink)
        assertEquals("",Json.decodeFromString<ChangeEvent>("""{"id":"x","kind":"考场","subject":"高数","title":"变更","before":"A","after":"B","dates":[],"detectedAt":123,"term":"2026"}""").sourceGroup)
    }
}
