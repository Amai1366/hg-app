// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.*
import com.hebeu.jw.todo.TodoItem
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class StudyDeskTest {
    private val now = LocalDateTime.of(2026,12,23,10,0)
    private val today = now.toLocalDate()
    private val day = today.plusDays(1)
    private val term = Term(2026,1)
    private val data = PlanInputs(LoadResult.Ok(TermInfo(listOf(term),term,17,weekEstimated=false)),
        LoadResult.Ok(ScheduleData(term,emptyList())),LoadResult.Ok(emptyList()),emptyList(),emptyList())
    private val request = DayPlanRequest(day)

    @Test fun cumulativeConstraintsPersistWithinDateOnly() {
        val a = AssistantRules.dayPlan("上午想睡懒觉",today,request)!!
        val b = AssistantRules.dayPlan("晚上六点到九点有事",today,a)!!
        assertEquals(listOf(0 until 720,1080 until 1260),b.reserved)
        assertEquals(LocalTime.of(14,0),buildDayPlan(b,data,now).proposals.single().time)
        assertEquals(request,AssistantRules.dayPlan("取消避让",today,b))
        assertTrue(AssistantRules.dayPlan("那后天呢",today,b)!!.reserved.isEmpty())
    }
    @Test fun memoryChangesTimeAndTopic() {
        val plan=buildDayPlan(request,data.copy(memory="早上八点半起床，准备四级"),now)
        assertEquals(LocalTime.of(9,0),plan.proposals.single().time)
        assertTrue("四级" in plan.proposals.first().title)
        assertNull(plan.draft)
    }
    @Test fun adoptedStudySlotIsBlocked() {
        val task=TodoItem("a","学习",studyMinutes=25,dueAt=day.atTime(8,0).atZone(SCHOOL_ZONE).toInstant().toEpochMilli())
        val answer=buildDayPlan(request,data.copy(todos=listOf(task)),now)
        assertEquals(LocalTime.of(8,35),answer.proposals.single().time)
        assertFalse("推进" in answer.proposals.single().title)
        assertTrue(buildDayPlan(request,data.copy(exams=LoadResult.Err("未同步")),now).proposals.isEmpty())
    }
    @Test fun overlappingStudySlotOffersMoveInsteadOfSecondCopy() {
        val old=TodoItem("x","学习 · 高数",studyMinutes=25,dueAt=day.atTime(8,0).atZone(SCHOOL_ZONE).toInstant().toEpochMilli())
        val blocked=request.copy(reserved=listOf(0 until 720))
        val answer=buildDayPlan(blocked,data.copy(todos=listOf(old)),now)
        assertEquals(old,answer.proposals.first().reschedule)
        assertEquals(LocalTime.of(14,0),answer.proposals.first().time)
    }
    @Test fun noticeUnderstandsDatesAndKeepsSource() {
        val draft = AssistantRules.noticeDraft("各位同学，工程制图作业请于下周三晚八点前提交，在A102",today)
        assertEquals(today.plusDays(7),draft.date)
        assertEquals(LocalTime.of(20,0),draft.time)
        assertTrue(draft.homework && "A102" in draft.note)
        assertNull(AssistantRules.noticeDraft("明天或后天提交",today).date)
        assertNull(AssistantRules.noticeDraft("下次课带上纸质版",today).dueAt)
    }
    @Test fun historyRequiresOptInAndExcludesPrivateData() {
        val turns = listOf(Turn("查学籍",Answer("个人信息",Query(listOf(Source.PROFILE)))),
            Turn("记住高数薄弱",Answer("已记住")),Turn("查课件",Answer("课件正文")),
            Turn("规划明天",buildDayPlan(request,data,now)))
        assertTrue(StudyDesk().record("1",turns).history.isEmpty())
        val desk=StudyDesk(keep=true).record("1",turns)
        val line=desk.history.single().lines.single()
        assertEquals(request,line.restore().answer.dayPlan)
        assertTrue(line.restore().answer.proposals.isEmpty())
    }
    @Test fun deskPersistenceIsAccountScoped() {
        val values = mutableMapOf<String,String>()
        val store = ModelStore(values::get,{k,v-> values[k]=v; true },{ values.remove(it) })
        val desk = StudyDesk("高数薄弱",notes=listOf(StudyNote("高数","函数是特殊的映射")))
        assertTrue(store.saveDesk("a",desk))
        assertEquals(desk,store.desk("a"))
        assertEquals(StudyDesk(),store.desk("b"))
        assertNull(store.load("a"))
    }
    @Test fun notesProduceTraceableQuestions() {
        val note=StudyNote("物理","动量是质量和速度的乘积。能量是物体做功的能力。")
        assertEquals("动量",note.drills().first().answer)
        assertTrue("质量" in note.review("动量"))
        assertFalse("能量" in note.review("动量"))
    }
    @Test fun weightedProjectionKeepsOfficialGpaSeparate() {
        val rows=listOf(GradeItem("数学",scoreValue=80.0,credit=2.0),GradeItem("体育",scoreValue=99.0))
        val result=gradeReview(rows,3.1,"目标均分85，还剩2学分").text
        assertTrue("3.1" in result && "90.00" in result)
        assertTrue("未取得" in gradeReview(rows,null,"绩点达到3.5").text)
    }
    @Test fun weeklyReportSeparatesCompletedAndDue() {
        val at=now.atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
        val rows=listOf(TodoItem("1","作业",dueAt=at,doneAt=at,done=true),
            TodoItem("2","本周任务",dueAt=at),TodoItem("3","下周任务",dueAt=at+7*86400000L))
        val text=periodReport(rows,today,true).text
        assertTrue("50%" in text && "下周任务" in text && "本周任务" in text)
    }
    @Test fun pendingExamNeverCreatesCountdown() {
        val result=examReview(listOf(ExamItem("数学",date=day.toString()),ExamItem("待定")),today)
        assertTrue("还有 1 天" in result.text && "日期未定" in result.text)
    }
}
