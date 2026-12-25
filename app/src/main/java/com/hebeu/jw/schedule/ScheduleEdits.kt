package com.hebeu.jw.schedule

import android.content.SharedPreferences
import androidx.core.content.edit
import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.model.monday
import com.hebeu.jw.data.model.termEstimatedStart
import com.hebeu.jw.todo.accountKey
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 本地调课、停课、补课记录。只影响本机，不写回教务。 */
@Serializable
data class ScheduleEdit(
    val id: String,
    val termKey: String,
    val op: String,
    val sourceKey: String = "",
    val originalDate: Long = 0L,
    val originalStart: Int = 0,
    val originalEnd: Int = 0,
    /** MOVE / ADD 的目标日期（epochDay）。 */
    val date: Long = 0L,
    val startPeriod: Int = 0,
    val endPeriod: Int = 0,
    val room: String = "",
    val name: String = "",
    val teacher: String = "",
    val courseCode: String = "",
    val className: String = "",
    val credit: String = "",
    val campus: String = "",
    val createdAt: Long = 0L,
    val undone: Boolean = false,
) {
    companion object {
        const val MOVE = "MOVE"
        const val CANCEL = "CANCEL"
        const val ADD = "ADD"
    }
}

data class Occurrence(
    val key: String,
    val date: LocalDate,
    val startPeriod: Int,
    val endPeriod: Int,
    val name: String,
    val teacher: String = "",
    val room: String = "",
    val campus: String = "",
    val courseCode: String = "",
    val className: String = "",
    val credit: String = "",
    val source: String = SOURCE_OFFICIAL,
    val editId: String? = null,
) {
    val weekday: Int get() = date.dayOfWeek.value
    val periodText: String get() = when {
        startPeriod <= 0 -> "节次待定"
        startPeriod == endPeriod -> "第${startPeriod}节"
        else -> "第${startPeriod}-${endPeriod}节"
    }

    fun toSession(week: Int): CourseSession = CourseSession(
        name = name, teacher = teacher, weekday = weekday, startPeriod = startPeriod, endPeriod = endPeriod,
        weeks = setOf(week), weeksRaw = if (source == SOURCE_OFFICIAL) "" else "本地调整",
        room = room, campus = campus, className = className, courseCode = courseCode, credit = credit,
    )

    companion object {
        const val SOURCE_OFFICIAL = "official"
        const val SOURCE_MOVED = "moved"
        const val SOURCE_MAKEUP = "makeup"
    }
}

/** 无稳定上游标识时用课程代码、名称、教学班、分组、教师与原时段组合成可重匹配的键。 */
fun sessionKey(c: CourseSession): String =
    listOf(c.courseCode, c.name, c.className, c.groupName, c.teacher, c.weekday, c.startPeriod, c.endPeriod, c.room)
        .joinToString("\u001f")

fun occurrenceKey(c: CourseSession, date: LocalDate): String = sessionKey(c) + "@" + date.toEpochDay()

object ScheduleResolver {
    fun active(edits: List<ScheduleEdit>, termKey: String): List<ScheduleEdit> =
        edits.filter { !it.undone && it.termKey == termKey }

    fun occurrencesForWeek(
        schedule: ScheduleData,
        week: Int,
        monday: LocalDate,
        edits: List<ScheduleEdit>,
    ): List<Occurrence> {
        val active = active(edits, schedule.term.key)
        val moves = active.filter { it.op == ScheduleEdit.MOVE }.associateBy { it.sourceKey }
        val cancels = active.filter { it.op == ScheduleEdit.CANCEL }.map { it.sourceKey }.toSet()
        val sunday = monday.plusDays(6)
        fun inWeek(epochDay: Long): Boolean {
            val d = LocalDate.ofEpochDay(epochDay)
            return !d.isBefore(monday) && !d.isAfter(sunday)
        }
        // Existing edits include the old room in their key. Only rematch an otherwise
        // identical, uniquely identifiable session on this date; never edit the stored choice.
        fun withoutRoom(key: String): Pair<String,String>? {
            val at=key.lastIndexOf('@')
            if(at<=0 || key.substring(at+1).toLongOrNull()==null) return null
            val session=key.substring(0,at)
            if(session.count { it=='\u001f' }!=8) return null
            return session.substringBeforeLast('\u001f') to key.substring(at+1)
        }
        val sessions=(schedule.sessions+schedule.practical).filter {
            it.weekday in 1..7 && it.startPeriod>0 && it.endPeriod>=it.startPeriod && week in it.weeks
        }
        val oldShapes=(moves.keys+cancels).mapNotNull(::withoutRoom).groupingBy { it }.eachCount()
        val newShapes=sessions.mapNotNull { withoutRoom(occurrenceKey(it,monday.plusDays(it.weekday-1L))) }
            .groupingBy { it }.eachCount()
        val out = ArrayList<Occurrence>()
        for (c in sessions) {
            if (c.weekday !in 1..7 || c.startPeriod <= 0 || c.endPeriod < c.startPeriod) continue
            if (week !in c.weeks) continue
            val date = monday.plusDays((c.weekday - 1).toLong())
            val key = occurrenceKey(c, date)
            val shape=withoutRoom(key)
            if (key in cancels || key in moves || (shape!=null && oldShapes[shape]==1 && newShapes[shape]==1)) continue
            out += Occurrence(
                key = key, date = date, startPeriod = c.startPeriod, endPeriod = c.endPeriod, name = c.name,
                teacher = c.teacher, room = c.room, campus = c.campus, courseCode = c.courseCode,
                className = c.className, credit = c.credit, source = Occurrence.SOURCE_OFFICIAL,
            )
        }
        for (m in moves.values) {
            if (m.sourceKey in cancels || !inWeek(m.date)) continue
            out += Occurrence(
                key = m.sourceKey, date = LocalDate.ofEpochDay(m.date), startPeriod = m.startPeriod, endPeriod = m.endPeriod,
                name = m.name, teacher = m.teacher, room = m.room, campus = m.campus, courseCode = m.courseCode,
                className = m.className, credit = m.credit, source = Occurrence.SOURCE_MOVED, editId = m.id,
            )
        }
        for (a in active.filter { it.op == ScheduleEdit.ADD && inWeek(it.date) }) {
            out += Occurrence(
                key = "add:" + a.id, date = LocalDate.ofEpochDay(a.date), startPeriod = a.startPeriod, endPeriod = a.endPeriod,
                name = a.name, teacher = a.teacher, room = a.room, campus = a.campus, courseCode = a.courseCode,
                className = a.className, credit = a.credit, source = Occurrence.SOURCE_MAKEUP, editId = a.id,
            )
        }
        return out.sortedWith(compareBy<Occurrence> { it.date }.thenBy { it.startPeriod }.thenBy { it.name })
    }

    /** 生成某一周实际生效的课表，供周网格、列表、导出与提醒共同消费。 */
    fun effectiveSchedule(schedule: ScheduleData, week: Int, monday: LocalDate, edits: List<ScheduleEdit>): ScheduleData {
        val occurrences = occurrencesForWeek(schedule, week, monday, edits)
        val pending = (schedule.sessions + schedule.practical).filter { it.weeks.isEmpty() || it.weekday !in 1..7 || it.startPeriod <= 0 }
        return schedule.copy(sessions = occurrences.map { it.toSession(week) }, practical = pending)
    }

    fun weekOf(term: Term, date: LocalDate, currentWeek: Int?, today: LocalDate = LocalDate.now(SCHOOL_ZONE)): Int =
        if (currentWeek != null) {
            currentWeek + ChronoUnit.WEEKS.between(today.monday(), date.monday()).toInt()
        } else {
            (ChronoUnit.WEEKS.between(termEstimatedStart(term), date.monday()).toInt() + 1)
        }

    fun occurrencesOn(
        schedule: ScheduleData,
        date: LocalDate,
        currentWeek: Int?,
        today: LocalDate,
        edits: List<ScheduleEdit>,
    ): List<Occurrence> {
        val week = weekOf(schedule.term, date, currentWeek, today)
        if (week < 1 || week > 30) return emptyList()
        return occurrencesForWeek(schedule, week, date.monday(), edits).filter { it.date == date }
    }

    fun datedOccurrences(
        schedule: ScheduleData,
        from: LocalDate,
        days: Int,
        currentWeek: Int?,
        today: LocalDate,
        edits: List<ScheduleEdit>,
    ): List<Occurrence> {
        val out = ArrayList<Occurrence>()
        for (i in 0 until days) {
            val date = from.plusDays(i.toLong())
            val week = weekOf(schedule.term, date, currentWeek, today)
            if (week < 1 || week > 30) continue
            out += occurrencesForWeek(schedule, week, date.monday(), edits).filter { it.date == date }
        }
        return out
    }

    fun moveEdit(
        occ: Occurrence,
        newDate: LocalDate,
        newStart: Int,
        newEnd: Int,
        room: String? = null,
        now: Long,
        id: String,
    ): ScheduleEdit = ScheduleEdit(
        id = id, termKey = "", op = ScheduleEdit.MOVE, sourceKey = occ.key,
        originalDate = occ.date.toEpochDay(), originalStart = occ.startPeriod, originalEnd = occ.endPeriod,
        date = newDate.toEpochDay(), startPeriod = newStart, endPeriod = newEnd,
        room = room ?: occ.room, name = occ.name, teacher = occ.teacher, courseCode = occ.courseCode,
        className = occ.className, credit = occ.credit, campus = occ.campus, createdAt = now,
    )

    fun cancelEdit(occ: Occurrence, now: Long, id: String): ScheduleEdit = ScheduleEdit(
        id = id, termKey = "", op = ScheduleEdit.CANCEL, sourceKey = occ.key,
        originalDate = occ.date.toEpochDay(), originalStart = occ.startPeriod, originalEnd = occ.endPeriod,
        name = occ.name, teacher = occ.teacher, room = occ.room, courseCode = occ.courseCode,
        className = occ.className, credit = occ.credit, campus = occ.campus, createdAt = now,
    )

    fun addEdit(
        name: String,
        teacher: String,
        room: String,
        date: LocalDate,
        start: Int,
        end: Int,
        now: Long,
        id: String,
    ): ScheduleEdit = ScheduleEdit(
        id = id, termKey = "", op = ScheduleEdit.ADD, date = date.toEpochDay(), startPeriod = start, endPeriod = end,
        room = room, name = name, teacher = teacher, createdAt = now,
    )

    /** 校验日期与节次；返回 null 表示可保存。 */
    fun validate(schedule: ScheduleData, currentWeek: Int?, today: LocalDate, date: LocalDate, start: Int, end: Int): String? {
        if (start !in 1..12 || end !in 1..12 || end < start) return "节次超出作息表（第 1-12 节）"
        val week = weekOf(schedule.term, date, currentWeek, today)
        if (week < 1 || week > schedule.maxWeek.coerceAtLeast(20)) return "日期超出本学期有效周次"
        return null
    }

    fun describe(edit: ScheduleEdit): String {
        val date = LocalDate.ofEpochDay(edit.date)
        val whenText = "${date.monthValue}月${date.dayOfMonth}日 第${edit.startPeriod}-${edit.endPeriod}节"
        return when (edit.op) {
            ScheduleEdit.MOVE -> "${edit.name} 调至 $whenText"
            ScheduleEdit.CANCEL -> "${edit.name} 停课（${LocalDate.ofEpochDay(edit.originalDate).let { "${it.monthValue}月${it.dayOfMonth}日" }}）"
            ScheduleEdit.ADD -> "补课 ${edit.name} · $whenText"
            else -> edit.name
        }
    }
}

class ScheduleEditStore(
    private val prefs: SharedPreferences,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private fun key(account: String) = "schedule_edits_" + accountKey(account)

    fun load(account: String): List<ScheduleEdit> {
        val raw = prefs.getString(key(account), null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ScheduleEdit>>(raw) }.getOrDefault(emptyList())
    }

    fun save(account: String, edits: List<ScheduleEdit>) {
        prefs.edit { putString(key(account), json.encodeToString(edits)) }
    }

    internal fun commitRestore(account: String, edits: List<ScheduleEdit>): Boolean =
        prefs.edit().putString(key(account), json.encodeToString(edits)).commit()

    fun clear(account: String) {
        prefs.edit { remove(key(account)) }
    }

    fun now(): Long = clock()
}
