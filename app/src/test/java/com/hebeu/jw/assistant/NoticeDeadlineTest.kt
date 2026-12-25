// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.assistant

import com.hebeu.jw.todo.LessonLink
import com.hebeu.jw.todo.TaskCourse
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class NoticeDeadlineTest {
    private val base = LocalDate.of(2026,12,24)
    private val now = base.atTime(14,0)
    private fun draft(raw: String) = AssistantRules.noticeDraft(raw,base)
    @Test fun dateWithWeekdayIsOneDeadline() {
        val x=draft("12月25日（周五）提交作业")
        assertEquals(base.plusDays(1),x.date)
        assertEquals("提交作业",x.title)
        assertNull(x.validate(now))
        assertNull(x.remindMinutes)
    }
    @Test fun explicitDateWithWeekdayCanBeMoreThanAWeekAway() {
        assertEquals(LocalDate.of(2027,1,8),draft("2027-01-08（星期五）交作业").date)
    }
    @Test fun contradictoryWeekdayAndImpossibleDatesRequireUserChoice() {
        for (raw in listOf("12月25日（周四）交作业","2月30日交作业","明天或后天交作业")) {
            val x=draft(raw)
            assertNull(raw,x.date)
            assertNotNull(raw,x.validate(now))
            assertNull(raw,x.copy(date=base.plusDays(1)).validate(now))
        }
    }
    @Test fun handlesQuarterAndChineseMinutes() {
        assertEquals(LocalTime.of(15,15),draft("明天下午三点一刻提交作业").time)
        assertEquals(LocalTime.of(15,45),draft("明天下午三点三刻提交作业").time)
        assertEquals(LocalTime.of(15,25),draft("明天下午三点二十五分提交作业").time)
        assertEquals(LocalTime.of(20,0),draft("下周三晚上八点前交作业").time)
    }
    @Test fun timeRangesAndVagueTimesDoNotBecomeEndOfDay() {
        for (raw in listOf("明天下午三点到四点提交作业","明天三到四点交作业","明天三点左右提交","明天差一刻三点交作业","明天下午提交作业","明天25:99提交作业")) {
            val x=draft(raw)
            assertNull(raw,x.time)
            assertNull(raw,x.dueAt)
            assertNotNull(raw,x.validate(now))
            assertNull(raw,x.copy(time=LocalTime.of(16,0)).validate(now))
        }
    }
    @Test fun yearBoundaryRequiresConfirmationUnlessExplicit() {
        val x=draft("1月4日提交作业")
        assertNull(x.date)
        assertNotNull(x.validate(now))
        assertEquals(LocalDate.of(2027,1,4), draft("2027年1月4日提交作业").date)
    }
    @Test fun undatedTodoAndDateOnlyRemainLegalWithoutAlarm() {
        assertNull(draft("带实验手册").validate(now))
        assertNull(draft("明天交作业").validate(now))
        assertNotNull(draft("明天交作业").copy(remindMinutes=10).validate(now))
    }
    @Test fun nightTwelveRequiresManualDateAndClockReview() {
        for (raw in listOf("明天晚十二点提交","明天晚上12:00交作业","明天傍晚十二点半提交","今晚12点提交","明晚12:15交作业")) {
            val x=draft(raw)
            assertNull(raw,x.time)
            assertNull(raw,x.dueAt)
            assertNotNull(raw,x.validate(now))
            assertNull(raw,x.copy(time=LocalTime.of(23,50)).validate(now))
        }
        assertEquals(LocalTime.NOON,draft("明天12:00提交").time)
        assertEquals(LocalTime.MIDNIGHT,draft("明天凌晨十二点提交").time)
        assertEquals(LocalTime.of(20,0),draft("明晚八点提交").time)
    }

    private val syntheticLesson = LessonLink("synthetic-term",TaskCourse("高数","A","班级","","教师"),
        "synthetic-lesson",base.plusDays(3).toEpochDay(),3,4)

    @Test fun qualifiedNextLessonNeverConsultsTimetableOrDuplicatesDraft() {
        for (raw in listOf("下次课下午三点提交作业","下次课下午提交作业","下次课12月25日带纸质版",
            "下次课1月4日交作业","下节课前10分钟交作业","下次课结束后交作业","下次课第三节交作业")) {
            val x=NoticeDeadline.resolveNextLesson(draft(raw)) { error("额外时段不应调用课表：$raw") }
            assertNull(raw,x.lesson)
            assertNull(raw,x.date)
            assertNull(raw,x.time)
            assertTrue(raw,x.note.contains("待核对"))
            assertTrue(raw,x.note.contains(raw))
            assertNotNull(raw,x.validate(now))
            assertNotNull(raw,x.copy(date=base.plusDays(1)).validate(now))
            assertNull(raw,x.copy(date=base.plusDays(1),time=LocalTime.of(15,0)).validate(now))
        }
    }

    @Test fun unqualifiedNextLessonMayUseUniqueLinkOrRequireCompleteManualEntry() {
        val original = draft("高数下次课带纸质版")
        var calls=0
        val linked=NoticeDeadline.resolveNextLesson(original) { calls++; syntheticLesson }
        assertEquals(1,calls)
        assertEquals(syntheticLesson,linked.lesson)
        assertEquals(syntheticLesson.date,linked.date)
        assertEquals(syntheticLesson.due,linked.dueAt)
        assertNull(linked.validate(now))
        val unresolved=NoticeDeadline.resolveNextLesson(original) { null }
        assertNull(unresolved.lesson)
        assertNotNull(unresolved.copy(date=base.plusDays(1)).validate(now))
        assertNull(unresolved.copy(date=base.plusDays(1),time=LocalTime.of(15,0)).validate(now))
        val ordinary=draft("明天15:00提交作业")
        assertEquals(ordinary,NoticeDeadline.resolveNextLesson(ordinary) { error("普通通知不应查询课表") })
    }

    @Test fun alarmExplicitAndFutureOnly() {
        val x=draft("今天15:00交作业")
        assertTrue(x.notice)
        assertNull(x.remindMinutes)
        assertNull(x.copy(remindMinutes=10).validate(now))
        assertNotNull(x.copy(remindMinutes=120).validate(now))
        assertNotNull(x.copy(remindMinutes=-1).validate(now))
    }
}
