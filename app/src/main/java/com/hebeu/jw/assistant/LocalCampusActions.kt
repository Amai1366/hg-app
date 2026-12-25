// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.assistant

import com.hebeu.jw.changes.ChangeFeed
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.todo.TodoItem
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val stampFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private fun displayTime(at: Long) = Instant.ofEpochMilli(at).atZone(SCHOOL_ZONE).format(stampFormat)

/** No query is published for these personal facts; later online follow-ups never inherit this turn. */
internal fun localChanges(feed: ChangeFeed): Answer {
    val unread = feed.events.filterNot { it.read }.sortedWith(compareByDescending<com.hebeu.jw.changes.ChangeEvent> { it.detectedAt }.thenBy { it.id })
    val recent = unread.take(3)
    val sync = listOf("课程", "考试", "成绩").joinToString("；") { key ->
        key + "：" + (feed.checked[key]?.let { displayTime(it) } ?: "未核对")
    }
    val heading = when {
        unread.isNotEmpty() -> "${unread.size} 项未读教务变化"
        feed.checked.isEmpty() -> "尚无可比较的同步记录"
        else -> "本机没有未读变化"
    }
    val items = recent.map { e ->
        val text = when(e.kind) {
            "成绩公布" -> "有新成绩公布"
            "成绩更正" -> "已公布成绩有更正"
            else -> e.title
        }
        AnswerItem(text, "发现于 ${displayTime(e.detectedAt)}")
    }
    val caveat = listOfNotNull(feed.warning, "只依据成功同步留下的记录，不代表学校没有新安排。").joinToString(" ")
    val card = AnswerPresentation(heading, "最近核对 · $sync", items, caution = caveat)
    val body = (listOf(heading, sync) + items.map { it.title } + caveat).joinToString("\n")
    return Answer(heading, facts = listOf(Fact(Source.SERVICES, body, status = "本机记录", presentation = card)), localAction = "查看教务变化" to "changes")
}

internal fun localDeadlines(todos: List<TodoItem>, term: String?, now: LocalDateTime): Answer {
    val at = now.atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
    val linked = todos.filter { it.isHomework && !it.done && it.lesson != null && it.lesson.term == term }
    val upcoming = linked.filter { (it.dueAt ?: Long.MIN_VALUE) >= at }.sortedWith(compareBy<TodoItem> { it.dueAt }.thenBy { it.id })
    val heading = when {
        term == null -> "尚未核对当前学期"
        upcoming.isNotEmpty() -> "最近一次课前截止 · ${displayTime(requireNotNull(upcoming.first().dueAt))}"
        else -> "没有已记录的未来课前截止"
    }
    val items = upcoming.take(4).map { AnswerItem(it.title, it.lesson!!.course.name, displayTime(it.dueAt!!)) }
    val note = when {
        term == null -> "请先同步课表，或到待办查看你保存的日期。"
        upcoming.isEmpty() && linked.any { (it.dueAt ?: Long.MAX_VALUE) < at } -> "有未完成的关联作业已过截止时间，请到待办核对。"
        else -> "仅统计已关联课次的未完成作业；这是你保存的截止时间，不是老师发布的通知。调课后请到待办核对。"
    }
    val body = (listOf(heading) + items.map { "${it.title} · ${it.detail} · ${it.value}" } + note).joinToString("\n")
    return Answer(heading, facts = listOf(Fact(Source.TASKS, body, status = "本机记录", presentation = AnswerPresentation(heading, items = items, caution = note))),
        localAction = "打开作业待办" to "todos")
}
