package com.hebeu.jw.ui

import com.hebeu.jw.changes.ChangeEvent
import com.hebeu.jw.changes.ChangeFeed
import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.todo.TodoItem
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class HomePetCuesTest {
    private val today = LocalDate.of(2026,12,23)
    private val now = today.atTime(7,50).atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
    private val term = Term(2026,1)
    private val home = HomeUiState(loading = false, term = term, currentWeek = 12, weekEstimated = false,
        todayWeekday = today.dayOfWeek.value, updatedAt = now, courseConfirmed = true,
        todayCourses = listOf(CourseSession("高数",weekday=3,startPeriod=1,endPeriod=2)))
    private val change = ChangeEvent("e", "教室变更", "高数", "高数换教室", "A203", "B305", listOf(today.toString()), now, term.key,start=1,end=2)
    private val feed = ChangeFeed(listOf(change), mapOf("课程" to now))
    private val task = TodoItem("t", "私人标题", kind = TodoItem.KIND_HOMEWORK, dueAt = now + 900000)

    @Test fun roomThenTaskWithoutLeakingDetailsOrMarkingRead() {
        val first = choosePetCue(home,feed,listOf(task),now,emptySet())!!
        assertEquals("changes",first.route); assertEquals("e",first.id)
        val second = choosePetCue(home,feed,listOf(task),now,setOf(first.key))!!
        assertEquals("todos",second.route); assertFalse(second.text.contains(task.title)); assertEquals(1,feed.unreadCount)
    }
    @Test fun uncertainWeekAndStaleSnapshotsDoNotSpeakAsFacts() {
        assertNull(choosePetCue(home.copy(weekEstimated=true),feed,emptyList(),now,emptySet()))
        assertNull(choosePetCue(home.copy(updatedAt=now-90_000_000),feed,emptyList(),now,emptySet()))
        assertEquals("todos", choosePetCue(home.copy(fromCache=true),feed,listOf(task),now,emptySet())?.route)
    }
    @Test fun noDeadlineNoFabricatedTaskAndNoReadChange() {
        val wrong = change.copy(dates=listOf(today.minusDays(1).toString()))
        val h = home.copy(todayCourses=emptyList())
        assertNull(choosePetCue(h,feed.copy(events=listOf(wrong)),listOf(task.copy(done=true)),now,emptySet()))
        assertNull(choosePetCue(h,feed.copy(events=listOf(change.copy(read=true))),emptyList(),now,emptySet()))
    }
    @Test fun imminentRoomComesBeforeANewerGradeAndGradesNeverLeak() {
        val grade = change.copy(id="g",kind="成绩更正",title="分数99分",dates=emptyList(),detectedAt=now+1)
        assertEquals(listOf("e","g"),homeChangeOrder(listOf(grade,change),today).map { it.id })
        assertFalse(homeChangeLabel(grade).contains("99"))
        assertEquals("周三 高数 · 原 A203，现 B305",homeChangeLabel(change))
    }
}
