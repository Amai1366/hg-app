package com.hebeu.jw.notify

import android.content.SharedPreferences
import androidx.core.content.edit
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.schedule.ScheduleEdit
import com.hebeu.jw.schedule.ScheduleResolver
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 提醒 / 桌面小组件共用的精简课表快照（只保存排课所需字段）。 */
@Serializable
data class ReminderSession(
    val name: String,
    val teacher: String = "",
    val weekday: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weeks: List<Int> = emptyList(),
    val weeksRaw: String = "",
    val room: String = "",
)

/** v2 快照按实际日期保存生效课次（含本地调课 / 停课 / 补课），用于提醒与桌面组件。 */
@Serializable
data class DatedReminderSession(
    val epochDay: Long,
    val name: String,
    val teacher: String = "",
    val startPeriod: Int,
    val endPeriod: Int,
    val room: String = "",
    val key: String = "",
)

@Serializable
data class ReminderSnapshot(
    val termKey: String = "",
    val termTitle: String = "",
    val currentWeek: Int = 1,
    /** 快照生成当周周一的 epochDay，用于跨周推算。 */
    val anchorEpochDay: Long = 0,
    val sessions: List<ReminderSession> = emptyList(),
    val updatedAt: Long = 0,
    val estimated: Boolean = true,
    val version: Int = 1,
    val dated: List<DatedReminderSession> = emptyList(),
    val editsApplied: Boolean = false,
    val coverageStart: Long? = null,
    val coverageEnd: Long? = null,
    val studyDays: List<Long> = emptyList(),
)

object ScheduleSnapshotStore {
    private const val KEY_SNAPSHOT = "schedule_snapshot_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun load(prefs: SharedPreferences): ReminderSnapshot? {
        val raw = prefs.getString(KEY_SNAPSHOT, null) ?: return null
        return runCatching { json.decodeFromString<ReminderSnapshot>(raw) }.getOrNull()
            ?.takeIf { it.currentWeek in 1..30 && it.anchorEpochDay in 1..100_000L && it.termKey.isNotBlank() }
    }

    fun save(prefs: SharedPreferences, snapshot: ReminderSnapshot) {
        prefs.edit { putString(KEY_SNAPSHOT, json.encodeToString(snapshot)) }
    }

    fun clear(prefs: SharedPreferences) {
        prefs.edit { remove(KEY_SNAPSHOT) }
    }

    fun fromSchedule(
        schedule: ScheduleData,
        term: Term,
        currentWeek: Int,
        now: LocalDate = LocalDate.now(SCHOOL_ZONE),
        updatedAt: Long = System.currentTimeMillis(),
        estimated: Boolean = false,
        edits: List<ScheduleEdit> = emptyList(),
    ): ReminderSnapshot {
        val monday = mondayOf(now)
        val sessions = (schedule.sessions + schedule.practical)
            .filter {
                it.weekday in 1..7 && it.startPeriod > 0 && it.endPeriod >= it.startPeriod && it.weeks.isNotEmpty()
            }
            .map {
                ReminderSession(
                    name = it.name,
                    teacher = it.teacher,
                    weekday = it.weekday,
                    startPeriod = it.startPeriod,
                    endPeriod = it.endPeriod,
                    weeks = it.weeks.sorted(),
                    weeksRaw = it.weeksRaw,
                    room = it.room,
                )
            }
        val active = ScheduleResolver.active(edits, schedule.term.key)
        val start = monday.minusWeeks(currentWeek - 1L)
        val dated = if (active.isEmpty()) emptyList() else (1..schedule.maxWeek).flatMap { week ->
            ScheduleResolver.occurrencesForWeek(schedule, week, start.plusWeeks(week - 1L), active).map {
                DatedReminderSession(
                    epochDay = it.date.toEpochDay(), name = it.name, teacher = it.teacher,
                    startPeriod = it.startPeriod, endPeriod = it.endPeriod, room = it.room, key = it.key,
                )
            }
        }
        return ReminderSnapshot(
            termKey = term.key,
            termTitle = term.shortTitle,
            currentWeek = currentWeek,
            anchorEpochDay = monday.toEpochDay(),
            sessions = sessions,
            updatedAt = updatedAt,
            estimated = estimated || (schedule.sessions + schedule.practical).any {
                it.weeks.isEmpty() || it.weekday !in 1..7 || it.startPeriod <= 0
            },
            version = 3,
            editsApplied = active.isNotEmpty(),
            coverageStart = start.toEpochDay(),
            coverageEnd = start.plusWeeks(schedule.maxWeek.toLong()).minusDays(1).toEpochDay(),
            dated = dated,
        )
    }

    /** 覆盖期内的空列表代表确实无课，覆盖期外按原排课计算。 */
    fun sessionsOn(snapshot: ReminderSnapshot, date: LocalDate): List<ReminderSession> {
        if (!inTerm(snapshot, date)) return emptyList()
        val week = weekOn(snapshot, date)
        if (week < 1) return emptyList()
        val day = date.toEpochDay()
        val covered = when (snapshot.version) {
            1 -> false
            2 -> {
                // v2 未保存生成日。优先采用锚点周内的同步日，兼容缓存时间早于生成日的快照。
                val syncDay = Instant.ofEpochMilli(snapshot.updatedAt).atZone(SCHOOL_ZONE).toLocalDate().toEpochDay()
                val anchor = snapshot.anchorEpochDay
                val start = syncDay.takeIf { it in anchor..(anchor + 6) } ?: anchor
                day in start..(start + 13) || snapshot.dated.any { it.epochDay == day }
            }
            else -> snapshot.editsApplied && snapshot.coverageStart != null && snapshot.coverageEnd != null &&
                day in snapshot.coverageStart..snapshot.coverageEnd
        }
        val sessions = if (covered) {
            snapshot.dated.filter { it.epochDay == day }.map {
                ReminderSession(
                    name = it.name, teacher = it.teacher, weekday = date.dayOfWeek.value,
                    startPeriod = it.startPeriod, endPeriod = it.endPeriod, weeks = listOf(week), room = it.room,
                )
            }
        } else {
            snapshot.sessions.filter { it.weekday == date.dayOfWeek.value && week in it.weeks }
        }
        return sessions.filter { it.name.isNotBlank() }.sortedBy { it.startPeriod }
    }

    /** Never claim a holiday or later term is an empty school day. */
    fun inTerm(snapshot: ReminderSnapshot, date: LocalDate): Boolean {
        val day = date.toEpochDay()
        val start = snapshot.coverageStart
        val end = snapshot.coverageEnd
        if (start != null && end != null) return day in start..end
        if (snapshot.version == 2 && snapshot.dated.any { it.epochDay == day }) return true
        // Older snapshots do not encode semester bounds.
        return weekOn(snapshot, date) in 1..maxOf(20, snapshot.sessions.maxOfOrNull { it.weeks.maxOrNull() ?: 0 } ?: 0)
    }

    /** 给定日期对应的教学周（按快照锚点周推算）。 */
    fun weekOn(snapshot: ReminderSnapshot, date: LocalDate): Int {
        val anchor = LocalDate.ofEpochDay(snapshot.anchorEpochDay)
        val monday = mondayOf(date)
        return snapshot.currentWeek + ChronoUnit.WEEKS.between(anchor, monday).toInt()
    }

    private fun mondayOf(date: LocalDate): LocalDate =
        date.minusDays((date.dayOfWeek.value - 1).toLong())
}
