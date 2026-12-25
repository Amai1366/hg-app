package com.hebeu.jw.assistant

import com.hebeu.jw.changes.ChangeEvent
import com.hebeu.jw.changes.ChangeFeed
import com.hebeu.jw.todo.LessonLink
import com.hebeu.jw.todo.TaskCourse
import com.hebeu.jw.todo.TodoItem
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class LocalCampusActionsTest {
    private val now = LocalDateTime.of(2026,12,23,8,30)
    @Test fun directLocalQuestionsDoNotInterceptAWritingRequest() {
        assertEquals(CampusAction.CHANGES,campusAction("最近有什么变化？"))
        assertEquals(CampusAction.COURSE_DUE,campusAction("下次课什么时候交"))
        assertEquals(CampusAction.GAP_ROOMS,campusAction("这两节哪里能自习？"))
        assertNull(campusAction("添加待办：下次课什么时候交"))
    }
    @Test fun noBaselineDoesNotClaimNoChanges() {
        val a = localChanges(ChangeFeed())
        assertTrue(a.text.contains("尚无")); assertEquals("changes",a.localAction?.second)
        assertTrue(a.queries.isEmpty())
    }
    @Test fun sensitiveGradeValueIsNotExposedAndReadingDoesNotMutate() {
        val e = ChangeEvent("g","成绩更正","期末","原分数75现分数89","75","89",emptyList(),1,"term")
        val f = ChangeFeed(listOf(e))
        val a = localChanges(f)
        assertFalse(a.facts.single().body.contains("89")); assertTrue(a.queries.isEmpty()); assertEquals(1,f.unreadCount)
    }
    @Test fun onlyPendingCurrentTermLinkedHomeworkUsesSavedDeadline() {
        val lesson = LessonLink("term",TaskCourse("高数","001","","",""),"id",now.toLocalDate().plusDays(1).toEpochDay(),1,2)
        val todo = TodoItem("t","交报告",kind=TodoItem.KIND_HOMEWORK,lesson=lesson,dueAt=lesson.due)
        val a = localDeadlines(listOf(todo,todo.copy(id="y",title="旧学期",lesson=lesson.copy(term="old")),todo.copy(id="z",done=true),todo.copy(id="f",lesson=null)), "term",now)
        assertEquals(listOf("交报告"),a.facts.single().presentation!!.items.map { it.title })
        assertTrue(a.queries.isEmpty()); assertEquals("todos",a.localAction?.second)
        assertTrue(localDeadlines(listOf(todo),null,now).text.contains("尚未"))
    }
}
