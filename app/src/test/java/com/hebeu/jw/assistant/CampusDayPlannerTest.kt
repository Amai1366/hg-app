// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.*
import com.hebeu.jw.schedule.ScheduleEdit
import com.hebeu.jw.schedule.occurrenceKey
import com.hebeu.jw.todo.TodoItem
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class CampusDayPlannerTest {
    private val now = LocalDateTime.of(2026,12,23,10,10)
    private val tomorrow = now.toLocalDate().plusDays(1)
    private val term = Term(2026,1)
    private val info = TermInfo(listOf(term),term,17,weekEstimated=false)
    private val course = CourseSession("微积分",weekday=4,startPeriod=1,endPeriod=2,weeks=setOf(17),room="A101")
    private val schedule = ScheduleData(term,listOf(course))
    private val exam = ExamItem("生态学",date=tomorrow.toString(),startTime="10:00",endTime="11:40",room="B102")
    private val homework = TodoItem("h","提交实验报告",kind=TodoItem.KIND_HOMEWORK,
        dueAt=tomorrow.atTime(17,0).atZone(SCHOOL_ZONE).toInstant().toEpochMilli())
    private val data=PlanInputs(LoadResult.Ok(info), LoadResult.Ok(schedule),LoadResult.Ok(listOf(exam)),emptyList(),listOf(homework))
    private val query = DayPlanRequest(tomorrow)

    @Test fun routesNaturalQuestionsAndProtectsExplicitWritersAndUnrelatedQueries() {
        listOf("帮我规划一下明天","明天怎么安排？","如何安排明天","安排下明天的时间","安排一下明天")
            .forEach { assertEquals(it,query,AssistantRules.dayPlan(it,now.toLocalDate())) }
        assertEquals(now.toLocalDate(),AssistantRules.dayPlan("今天复习计划",now.toLocalDate())?.day)
        assertEquals(tomorrow,AssistantRules.dayPlan("规划2026-12-24的安排",now.toLocalDate())?.day)
        assertNull(AssistantRules.dayPlan("想查看培养计划",now.toLocalDate()))
        assertNull(AssistantRules.dayPlan("把明天下午的复习计划加到待办",now.toLocalDate()))
        assertNull(AssistantRules.dayPlan("明天要交什么作业",now.toLocalDate(),query))
        assertNull(AssistantRules.dayPlan("安排一下明天下午3点开会",now.toLocalDate()))
        assertNull(AssistantRules.dayPlan("做明天到后天的学习计划",now.toLocalDate()))
        assertEquals(query.copy(part=DayPart.AFTERNOON),AssistantRules.dayPlan("只看下午",now.toLocalDate(),query))
        assertEquals(query.copy(day=tomorrow.plusDays(1)),AssistantRules.dayPlan("那后天呢",now.toLocalDate(),query))
    }
    @Test fun sameEntryAsChatShowsActualArrangementsAndActionableGapsNotAnImplicitWrite() {
        val q="帮我规划一下明天"
        val a=buildDayPlan(AssistantRules.dayPlan(q,now.toLocalDate())!!,data,now)
        val card=a.presentation(q)
        assertTrue(card.items.any { it.title=="微积分" && it.detail!!.contains("A101") })
        assertTrue(card.items.any { it.title=="生态学" && it.detail!!.contains("考试") })
        assertTrue(card.items.any { it.title==homework.title && it.value=="17:00" })
        assertTrue(card.items.any { it.title=="推进「提交实验报告」" && it.value=="建议 14:00–14:25" })
        assertFalse(card.items.any { it.title=="复习「生态学」" && it.value!!.startsWith("建议 14:") })
        assertTrue(a.query==null && a.queries.isEmpty() && a.draft==null && a.calls==0)
        assertEquals(query,a.dayPlan)
    }
    @Test fun adjustedClassesOverrideCanceledClassAndCompletedHomeworkDoesNotAppear() {
        val edits=listOf(ScheduleEdit("cancel",term.key,ScheduleEdit.CANCEL,
            sourceKey=occurrenceKey(course,tomorrow)),ScheduleEdit("add",term.key,ScheduleEdit.ADD,
            date=tomorrow.toEpochDay(),startPeriod=5,endPeriod=6,name="实验补课",room="C201"))
        val a=buildDayPlan(query,data.copy(edits=edits,todos=listOf(homework.copy(done=true))),now)
        val rows=a.facts.single().presentation!!.items
        assertTrue(rows.none { it.title.contains("微积分") || it.title.contains("实验报告") })
        assertTrue(rows.any { it.title=="实验补课" && it.detail!!.contains("本地调整") })
    }
    @Test fun missingExamOrUnknownWeekOrUnscheduledCourseNeverCertifiesTime() {
        listOf(data.copy(exams=LoadResult.Err("offline")),data.copy(terms=LoadResult.Ok(info.copy(weekEstimated=true))),
            data.copy(exams=LoadResult.Ok(listOf(exam.copy(endTime="")))),
            data.copy(courses=LoadResult.Ok(schedule.copy(practical=listOf(course.copy(name="实践",weeks=emptySet()))))))
            .forEach { input ->
                val card=buildDayPlan(query,input,now).facts.single().presentation!!
                assertTrue(card.items.filter { it.value.orEmpty().startsWith("建议") }.all { it.value!!.contains("不指定时间") })
                assertTrue(card.caution!!.contains("不推算空档"))
            }
    }
    @Test fun availableButEmptySourcesDoNotClaimFreeAndCacheStaysVisible() {
        val a=buildDayPlan(query,data.copy(courses=LoadResult.Ok(ScheduleData(term),fromCache=true),
            exams=LoadResult.Ok(emptyList()),todos=emptyList()),now)
        assertTrue(a.facts.single().body.contains("缓存"))
        assertTrue(a.facts.single().body.contains("留一段机动时间"))
        assertFalse(a.facts.single().body.contains("全天空闲"))
    }
    @Test fun lateTodayDoesNotOfferPastTimesOrTomorrowAsToday() {
        val late=now.withHour(22)
        val card=buildDayPlan(DayPlanRequest(late.toLocalDate()),data,late).facts.single().presentation!!
        assertTrue(card.items.none { it.value.orEmpty().matches(Regex("建议 [0-9].*")) })
        assertTrue(card.caution!!.contains("不强塞时间"))
    }
}
