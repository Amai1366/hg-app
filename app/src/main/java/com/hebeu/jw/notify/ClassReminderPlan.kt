package com.hebeu.jw.notify

import com.hebeu.jw.data.model.PeriodClock
import com.hebeu.jw.data.model.SCHOOL_ZONE
import java.time.ZonedDateTime
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class ClassReminderOccurrence(
    val key: String,
    val session: ReminderSession,
    val startAtMillis: Long,
    val triggerAtMillis: Long,
)

/** 已进入提醒时间但尚未上课的课程也需要补排，避免刷新或重启时丢失提醒。 */
internal fun planClassReminders(
    snapshot: ReminderSnapshot,
    now: ZonedDateTime,
    leadMinutes: Int,
): List<ClassReminderOccurrence> {
    val schoolNow = now.withZoneSameInstant(SCHOOL_ZONE)
    val nowMillis = schoolNow.toInstant().toEpochMilli()
    val today = schoolNow.toLocalDate()
    val occurrences = mutableListOf<ClassReminderOccurrence>()

    for (offset in 0..7) {
        val date = today.plusDays(offset.toLong())
        val sessions = ScheduleSnapshotStore.sessionsOn(snapshot, date)
        for (session in sessions) {
            val startMin = PeriodClock.startMin(session.startPeriod)
            if (startMin <= 0) continue
            val startAt = date.atTime(startMin / 60, startMin % 60).atZone(SCHOOL_ZONE)
            val startMillis = startAt.toInstant().toEpochMilli()
            if (startMillis <= nowMillis) continue
            val key = Json.encodeToString(listOf(
                snapshot.termKey, startMillis.toString(), session.name, session.room,
                session.teacher, session.endPeriod.toString(),
            ))
            val triggerMillis = startAt.minusMinutes(leadMinutes.toLong()).toInstant().toEpochMilli()
            occurrences += ClassReminderOccurrence(key, session, startMillis, maxOf(triggerMillis, nowMillis))
        }
    }
    return occurrences.distinctBy { it.key }.sortedBy { it.triggerAtMillis }
}

internal data class ClassNotificationText(val title: String, val summary: String, val expanded: String)

internal fun classNotificationText(
    name: String,
    room: String,
    teacher: String,
    startPeriod: Int,
    endPeriod: Int,
    startMin: Int,
    startAtMillis: Long,
    nowMillis: Long,
): ClassNotificationText {
    val place = "教室：${room.ifBlank { "待定" }}"
    val start = PeriodClock.timeText(startMin)
    val time = if (start.isEmpty()) "上课时间待定" else "$start 开始"
    val period = if (endPeriod > startPeriod) "第 $startPeriod-$endPeriod 节" else "第 $startPeriod 节"
    val remaining = ((startAtMillis - nowMillis + 59_999L) / 60_000L).coerceAtLeast(1)
    val details = listOfNotNull(
        place,
        "还有 $remaining 分钟上课 · $time · $period",
        teacher.takeIf { it.isNotBlank() }?.let { "教师：$it" },
    ).joinToString("\n")
    return ClassNotificationText(name, "$place · $time", details)
}
