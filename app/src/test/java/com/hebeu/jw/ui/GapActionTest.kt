package com.hebeu.jw.ui

import com.hebeu.jw.data.model.*
import com.hebeu.jw.todo.TodoItem
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime

class GapActionTest {
    private val now = LocalDateTime.of(2026,12,24,9,52)
    private val term = Term(2026,1)
    private val at = now.atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
    private val gap = StudyRoomGap(now.toLocalDate(),12,listOf(3,4),128,"J01西","新校区")
    private val room = FreeRoom("J01西114",campus="主校区")
    private val todo = TodoItem("a","实验报告",kind=TodoItem.KIND_HOMEWORK,dueAt=at+86400000L)
    private val state = RoomsUiState(query=RoomQuery(term,12,4,listOf(3,4)), updatedAt=at)
    private fun choice(s:RoomsUiState=state, rooms:List<FreeRoom> = listOf(room), tasks:List<TodoItem> = listOf(todo)) =
        suggestGapAction(gap,rooms,tasks,now,s,term.key)

    @Test fun verifiedWindowAndOwnHomeworkAgree() {
        val a = requireNotNull(choice())
        assertEquals(600,a.start); assertEquals(625,a.end)
        assertEquals(room,a.room); assertEquals(todo,a.task)
    }
    @Test fun incompleteOrOldQueryNeverMakesARecommendation() {
        assertNull(choice(state.copy(warning="仅部分节次")))
        assertNull(choice(state.copy(fromCache=true)))
        assertNull(choice(state.copy(updatedAt=at-16*60000L)))
        assertNull(choice(state.copy(query=RoomQuery(term,11,4,listOf(3,4)))))
        assertNull(choice(rooms=listOf(room.copy(campus="其他校区"))))
        assertNull(choice(tasks=listOf(todo.copy(done=true))))
    }
    @Test fun fitsDeadlineAndAvoidsPlannedStudy() {
        assertEquals(615,choice(tasks=listOf(todo.copy(dueAt=at+23*60000L)))?.end)
        val reserved=TodoItem("b","自习",dueAt=at+8*60000L,studyMinutes=45)
        assertEquals(655,choice(tasks=listOf(todo,reserved))?.start)
        assertNull(choice(tasks=listOf(todo.copy(dueAt=at+9*60000L))))
    }
}
