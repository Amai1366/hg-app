package com.hebeu.jw.ui

import com.hebeu.jw.data.HomeLayout
import com.hebeu.jw.data.HomeModule
import com.hebeu.jw.data.HomeModule.*
import com.hebeu.jw.todo.TodoItem
import com.hebeu.jw.assistant.StudyNote
import org.junit.Assert.*
import org.junit.Test

class DailyPreviewTest {
    private val all = HomeModule.entries.toList()
    @Test fun lessonFirstWhenNear() {
        assertEquals(COURSE,todayOrder(all,600,15,40,0).first())
    }
    @Test fun imminentTaskBeforeTomorrow() {
        assertEquals(TASKS,todayOrder(all,1080,null,170,1).first())
    }
    @Test fun examBeforeNormalRoutine() {
        assertEquals(UPCOMING,todayOrder(all,500,90,180,0).first())
    }
    @Test fun noResurrectionOrDuplicateCards() {
        val cards = listOf(POWER,TASKS,QUICK)
        assertEquals(listOf(TASKS,POWER,QUICK),todayOrder(cards,1200,10,-5,0))
    }
    @Test fun normalOrderPreserved() {
        assertEquals(all,todayOrder(all,500,70,null,5))
    }
    @Test fun joinAndSplitOnlyWhenRequested() {
        assertEquals(listOf("交作业 格式：PDF","带实验服"),groupNotice("1、交作业\n格式：PDF；2、带实验服"))
        assertEquals(listOf("今天数学","明天英语"),groupNotice("今天数学\n明天英语"))
    }
    @Test fun separateDatedCarryRequirementWithoutGuessingCourse() {
        val original = "下周三晚上八点提交机械制图作业，PDF 格式，周四上课携带纸质版"
        val rows = splitCarry(original)
        assertEquals(2,rows.size)
        assertEquals("机械制图",matchCourse(original,listOf("机械制图","大学英语")))
        assertEquals("",matchCourse("数学与英语",listOf("数学","英语")))
        val draft = com.hebeu.jw.assistant.AssistantRules.noticeDraft(rows[0],java.time.LocalDate.of(2026,12,21))
        assertEquals(java.time.LocalDate.of(2026,12,30), draft.date)
        assertEquals(java.time.LocalTime.of(20,0), draft.time)
    }
    @Test fun examTimesMustBeExplicit() {
        val exam = com.hebeu.jw.data.model.ExamItem("合成考试",date="2026-12-31",startTime="09:00")
        assertEquals(java.time.Instant.parse("2026-12-31T01:00:00Z").toEpochMilli(),examStartMillis(exam))
        assertNull(examStartMillis(exam.copy(startTime="待定")))
    }
    private val data = PersonalArchive("demo",true,tasks=listOf(TodoItem("test","作业")),
        layout=HomeLayout(smartOrder=false),notes=listOf(StudyNote("数学","资料")))
    @Test fun encryptedRoundTripAndOwnerIsolation() {
        val password = "test-password"
        val bytes = ArchiveCodec.seal(data,password)
        assertFalse(bytes.decodeToString().contains("作业"))
        assertEquals(data,ArchiveCodec.open(bytes,password,"demo",true))
        assertTrue(runCatching { ArchiveCodec.open(bytes,password,"other",true) }.isFailure)
        assertTrue(runCatching { ArchiveCodec.open(bytes,"wrong-password","demo",true) }.isFailure)
        bytes[37] = (bytes[37].toInt() xor 1).toByte()
        assertTrue(runCatching { ArchiveCodec.open(bytes,password,"demo",true) }.isFailure)
    }
    @Test fun rejectBrokenFilesAndDuplicateIDs() {
        assertTrue(runCatching { ArchiveCodec.open(ByteArray(3),"test-password","demo",true) }.isFailure)
        assertTrue(runCatching { data.copy(tasks=data.tasks!! + data.tasks).verify("demo",true) }.isFailure)
        assertTrue(runCatching { data.verify("demo",false) }.isFailure)
    }
}
