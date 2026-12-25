package com.hebeu.jw.todo

internal data class TaskAlarmPlan(val due: Long, val at: Long) {
    val signature get() = "$due:$at"
}

/** Duplicated legacy IDs are ambiguous: never alert for either. */
internal fun taskAlarmPlan(tasks: List<TodoItem>, now: Long): Map<String, TaskAlarmPlan> {
    val duplicates = tasks.groupingBy { it.id }.eachCount()
    return buildMap {
        for (t in tasks) {
            if (t.id.isBlank() || t.id.length > 160 || duplicates[t.id] != 1 || !t.systemReminder || t.done) continue
            val due = t.dueAt?.takeIf { it > now } ?: continue
            val minutes = t.remindMinutes?.takeIf { it in 1..10_080 } ?: continue
            put(t.id, TaskAlarmPlan(due, due - minutes * 60_000L))
        }
    }
}

internal fun taskOwnerMatches(owner: String, demo: Boolean, liveDemo: Boolean, sessionOwner: String?, exited: Boolean, blocked: Boolean): Boolean =
    if (demo) owner == "demo" && liveDemo else owner.isNotBlank() && owner == sessionOwner && !exited && !blocked
