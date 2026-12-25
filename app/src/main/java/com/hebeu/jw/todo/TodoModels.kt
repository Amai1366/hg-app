package com.hebeu.jw.todo

import com.hebeu.jw.data.model.SCHOOL_ZONE
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.Serializable

@Serializable
data class TodoItem(
    val id: String,
    val title: String,
    val note: String = "",
    val kind: String = KIND_TODO,
    val courseName: String = "",
    val dueAt: Long? = null,
    val done: Boolean = false,
    val doneAt: Long? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val remindMinutes: Int? = null,
    val priority: Int = 0,
    /** Null means a fixed/manual deadline, including every legacy record. */
    val lesson: LessonLink? = null,
    /** Explicit opt-in per task; legacy and newly-created tasks never request notifications by default. */
    val systemReminder: Boolean = false,
    val studyMinutes: Int = 0,
    val examLink: ExamLink? = null,
) {
    val isHomework: Boolean get() = kind == KIND_HOMEWORK

    companion object {
        const val KIND_HOMEWORK = "homework"
        const val KIND_TODO = "todo"
        const val KIND_BRING = "bring"
    }
}

enum class TodoBucket(val label: String) {
    OVERDUE("已逾期"),
    TODAY("今天"),
    UPCOMING("近期"),
    NO_DATE("无日期"),
    DONE("已完成"),
}

fun todoBucket(item: TodoItem, now: Long, zone: java.time.ZoneId = SCHOOL_ZONE): TodoBucket {
    if (item.done) return TodoBucket.DONE
    val due = item.dueAt ?: return TodoBucket.NO_DATE
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val dueDate = Instant.ofEpochMilli(due).atZone(zone).toLocalDate()
    return when {
        due < now -> TodoBucket.OVERDUE
        dueDate == today -> TodoBucket.TODAY
        else -> TodoBucket.UPCOMING
    }
}

/** 逾期、今天、近期按截止时间升序；无日期按创建时间倒序；已完成按完成时间倒序。 */
fun groupTodos(items: List<TodoItem>, now: Long, zone: java.time.ZoneId = SCHOOL_ZONE): List<Pair<TodoBucket, List<TodoItem>>> {
    val grouped = items.groupBy { todoBucket(it, now, zone) }
    return TodoBucket.entries.mapNotNull { bucket ->
        val list = grouped[bucket] ?: return@mapNotNull null
        val sorted = when (bucket) {
            TodoBucket.OVERDUE, TodoBucket.TODAY, TodoBucket.UPCOMING -> list.sortedWith(compareBy<TodoItem> { it.dueAt ?: Long.MAX_VALUE }.thenBy { it.createdAt })
            TodoBucket.NO_DATE -> list.sortedByDescending { it.createdAt }
            TodoBucket.DONE -> list.sortedByDescending { it.doneAt ?: it.updatedAt }
        }
        bucket to sorted
    }
}

/** 首页有限空间优先留给今天的下一项截止，不让过去的积压挤走今天。 */
fun dueTodayOrOverdue(items: List<TodoItem>, now: Long, zone: java.time.ZoneId = SCHOOL_ZONE, limit: Int = 2): List<TodoItem> {
    val buckets = groupTodos(items, now, zone).toMap()
    val today = buckets[TodoBucket.TODAY].orEmpty()
    val overdue = buckets[TodoBucket.OVERDUE].orEmpty()
    return (today + overdue).take(limit.coerceAtLeast(0))
}

internal data class DeadlineSummary(val today: Int, val overdue: Int)

internal fun deadlineSummary(items: List<TodoItem>, now: Long, zone: java.time.ZoneId = SCHOOL_ZONE): DeadlineSummary {
    val day = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val deadlines = items.filterNot { it.done }.mapNotNull { it.dueAt }
    return DeadlineSummary(
        today = deadlines.count { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() == day },
        overdue = deadlines.count { it < now },
    )
}

fun todoDueLabel(item: TodoItem, now: Long, zone: java.time.ZoneId = SCHOOL_ZONE): String {
    val due = item.dueAt ?: return "无截止时间"
    val nowDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val dueTime = Instant.ofEpochMilli(due).atZone(zone)
    val dueDate = dueTime.toLocalDate()
    val clock = dueTime.format(DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA))
    val day = when {
        dueDate == nowDate -> "今天"
        dueDate == nowDate.plusDays(1) -> "明天"
        dueDate == nowDate.minusDays(1) -> "昨天"
        dueDate.year == nowDate.year -> "${dueDate.monthValue}月${dueDate.dayOfMonth}日"
        else -> "${dueDate.year}年${dueDate.monthValue}月${dueDate.dayOfMonth}日"
    }
    val overdue = !item.done && due < now
    return if (overdue) "已逾期 · $day $clock" else "$day $clock"
}

fun todoDueDateTime(date: LocalDate, hour: Int, minute: Int, zone: java.time.ZoneId = SCHOOL_ZONE): Long =
    date.atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()

fun formatTodoDateTime(millis: Long, zone: java.time.ZoneId = SCHOOL_ZONE): String =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone).format(DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA))
