package com.hebeu.jw

import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.todo.TodoBucket
import com.hebeu.jw.todo.TodoItem
import com.hebeu.jw.todo.dueTodayOrOverdue
import com.hebeu.jw.todo.groupTodos
import com.hebeu.jw.todo.todoBucket
import com.hebeu.jw.todo.todoDueDateTime
import com.hebeu.jw.todo.todoDueLabel
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoRulesTest {
    private val zone = SCHOOL_ZONE
    private val today = LocalDate.of(2026, 12, 21)
    private val now = today.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()

    private fun todo(id: String, dueAt: Long?, done: Boolean = false, createdAt: Long = 0, kind: String = TodoItem.KIND_TODO) =
        TodoItem(id = id, title = "任务$id", dueAt = dueAt, done = done, doneAt = if (done) now else null, createdAt = createdAt, kind = kind)

    @Test fun bucketsFollowDueTimeAndCompletion() {
        val overdue = todo("a", today.minusDays(1).atTime(18, 0).atZone(zone).toInstant().toEpochMilli())
        val dueToday = todo("b", todoDueDateTime(today, 18, 0))
        val upcoming = todo("c", todoDueDateTime(today.plusDays(2), 9, 0))
        val noDate = todo("d", null)
        val done = todo("e", todoDueDateTime(today, 12, 0), done = true)
        assertEquals(TodoBucket.OVERDUE, todoBucket(overdue, now))
        assertEquals(TodoBucket.TODAY, todoBucket(dueToday, now))
        assertEquals(TodoBucket.UPCOMING, todoBucket(upcoming, now))
        assertEquals(TodoBucket.NO_DATE, todoBucket(noDate, now))
        assertEquals(TodoBucket.DONE, todoBucket(done, now))
        assertTrue(todoDueLabel(overdue, now).startsWith("已逾期"))
        assertTrue(todoDueLabel(dueToday, now).contains("今天 18:00"))
        assertEquals("明天 09:00", todoDueLabel(todo("f", todoDueDateTime(today.plusDays(1), 9, 0)), now))
    }

    @Test fun groupingOrdersBucketsAndLimitsTodayList() {
        val items = listOf(
            todo("done", null, done = true),
            todo("nodate", null, createdAt = 5),
            todo("later", todoDueDateTime(today.plusDays(3), 10, 0)),
            todo("today-late", todoDueDateTime(today, 20, 0)),
            todo("today-early", todoDueDateTime(today, 16, 0)),
            todo("overdue-2", todoDueDateTime(today.minusDays(1), 10, 0)),
            todo("overdue-1", todoDueDateTime(today.minusDays(2), 10, 0)),
        )
        val groups = groupTodos(items, now)
        assertEquals(
            listOf(TodoBucket.OVERDUE, TodoBucket.TODAY, TodoBucket.UPCOMING, TodoBucket.NO_DATE, TodoBucket.DONE),
            groups.map { it.first },
        )
        assertEquals(listOf("overdue-1", "overdue-2"), groups.first { it.first == TodoBucket.OVERDUE }.second.map { it.id })
        assertEquals(listOf("today-early", "today-late"), groups.first { it.first == TodoBucket.TODAY }.second.map { it.id })
        val top = dueTodayOrOverdue(items, now, limit = 2)
        assertEquals(listOf("today-early", "today-late"), top.map { it.id })
        assertEquals(4, dueTodayOrOverdue(items, now, limit = 10).size)
        assertFalse(dueTodayOrOverdue(items, now, limit = 10).any { it.id == "later" || it.id == "nodate" || it.id == "done" })
    }

    @Test fun dueDateTimeUsesSchoolZone() {
        val due = todoDueDateTime(today, 18, 0)
        val expected = today.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, due)
        assertEquals(Instant.ofEpochMilli(due).atZone(zone).toLocalTime().hour, 18)
    }
}
