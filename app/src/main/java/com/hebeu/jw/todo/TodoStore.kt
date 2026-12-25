package com.hebeu.jw.todo

import android.content.SharedPreferences
import androidx.core.content.edit
import com.hebeu.jw.data.model.SCHOOL_ZONE
import java.time.Instant
import java.time.LocalTime
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * 个人作业与待办：按本地账号隔离，保存在独立偏好文件（hg_personal）中。
 * 清除教务查询缓存不会删除这里的记录；退出登录后记录保留在所属账号的私有空间。
 */
class TodoStore(
    private val prefs: SharedPreferences,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun key(account: String) = "todos_v2_" + android.util.Base64.encodeToString(account.toByteArray(Charsets.UTF_8), android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP)
    private fun legacy(account: String) = "todos_" + accountKey(account)
    private fun ownedIds(account: String) = key(account) + "_edited"

    /** Legacy buckets lacked an exact owner. Offline never imports them or treats an unedited row as proven. */
    fun offlineTitles(account: String): List<String> {
        val raw = prefs.getString(key(account), null) ?: return emptyList()
        val ids = prefs.getStringSet(ownedIds(account), emptySet()).orEmpty()
        return runCatching { json.decodeFromString<List<TodoItem>>(raw) }.getOrDefault(emptyList())
            .filter { !it.done && it.id in ids }.map { it.title }
    }

    fun load(account: String): List<TodoItem> {
        val raw = prefs.getString(key(account), null) ?: prefs.getString(legacy(account), null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<TodoItem>>(raw) }.getOrDefault(emptyList())
    }

    fun save(account: String, items: List<TodoItem>) { editorFor(account, items).apply() }

    internal fun commitRestore(account: String, items: List<TodoItem>) = editorFor(account, items).commit()

    private fun editorFor(account: String, items: List<TodoItem>): SharedPreferences.Editor {
        val before = load(account).associateBy { it.id }
        val known = prefs.getStringSet(ownedIds(account), emptySet()).orEmpty()
        val next = items.filter { it.id in known || before[it.id] != it }.mapTo(mutableSetOf()) { it.id }
        return prefs.edit().putString(key(account), json.encodeToString(items)).putStringSet(ownedIds(account), next)
    }

    fun deleteAll(account: String) {
        prefs.edit { putString(key(account), "[]"); remove(ownedIds(account)); remove("todos_demo_seeded_" + accountKey(account)) }
    }

    fun count(account: String): Int = load(account).count { !it.done }

    /** 演示账号首次使用时写入两条虚构作业，便于离线走查「今天要做」。 */
    fun seedDemoIfNeeded(account: String) {
        if (account != "demo") return
        val flag = "todos_demo_seeded_" + accountKey(account)
        if (prefs.getBoolean(flag, false)) return
        val now = clock()
        val today = Instant.ofEpochMilli(now).atZone(SCHOOL_ZONE).toLocalDate()
        val report = todoDueDateTime(today, 18, 0)
        val drawing = todoDueDateTime(today.plusDays(1), 20, 0)
        val items = listOf(
            TodoItem(
                id = "demo-todo-report",
                title = "交实验报告",
                note = "大学物理实验报告，交到实验楼 302。",
                kind = TodoItem.KIND_HOMEWORK,
                courseName = "大学物理实验",
                dueAt = report,
                createdAt = now - 86_400_000L,
                updatedAt = now - 86_400_000L,
            ),
            TodoItem(
                id = "demo-todo-drawing",
                title = "完成机械制图作业",
                note = "第三周习题：三视图与剖视图。",
                kind = TodoItem.KIND_HOMEWORK,
                courseName = "机械制图与CAD",
                dueAt = drawing,
                createdAt = now - 3_600_000L,
                updatedAt = now - 3_600_000L,
            ),
        )
        prefs.edit(commit = true) {
            putString(key(account), json.encodeToString(items))
            putBoolean(flag, true)
        }
    }

    fun newId(): String = "todo-" + UUID.randomUUID().toString().take(12)
}

/** 账号标识转成偏好键片段，避免学号等明文直接出现在键名里。 */
internal fun accountKey(account: String): String = Integer.toHexString(account.hashCode())

/** 今天 18:00 是否已经过去；用于测试与演示数据。 */
internal fun atLocalTime(epochDay: Long, hour: Int, minute: Int): Long =
    java.time.LocalDate.ofEpochDay(epochDay).atTime(LocalTime.of(hour, minute))
        .atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
