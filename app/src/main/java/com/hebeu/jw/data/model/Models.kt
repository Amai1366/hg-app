package com.hebeu.jw.data.model

import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Calendar
import java.util.TimeZone

val SCHOOL_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")
fun schoolCalendar(): Calendar = Calendar.getInstance(TimeZone.getTimeZone(SCHOOL_ZONE))

/** 正方教务的学年学期：year 为起始年份，number 为 1/2/3 学期。 */
data class Term(val year: Int, val number: Int) {
    val xnm: String get() = year.toString()
    val xqm: String get() = when (number) {
        1 -> "3"
        2 -> "12"
        else -> "16"
    }

    val key: String get() = "$year-$number"
    val title: String get() = "$year-${year + 1} 学年 · 第${cn(number)}学期"
    val shortTitle: String get() = "$year-${(year + 1) % 100} 第${cn(number)}学期"

    companion object {
        fun cn(n: Int): String = when (n) {
            1 -> "一"
            2 -> "二"
            3 -> "三"
            else -> n.toString()
        }

        fun from(xnm: String?, xqm: String?): Term? {
            val y = xnm?.trim()?.toIntOrNull() ?: return null
            val n = when (xqm?.trim()) {
                "3" -> 1
                "12" -> 2
                "16" -> 3
                else -> return null
            }
            if (y < 1990 || y > 2100) return null
            return Term(y, n)
        }

        /** 从 "2024-2025-1" / "2024-2025学年第一学期" 之类的文本解析学期。 */
        fun fromLabel(label: String?): Term? {
            val s = label?.trim().orEmpty()
            if (s.isEmpty()) return null
            val m = Regex("""(\d{4})\s*[-—~至]\s*(\d{4})\D{0,6}?([123一二三])""").find(s) ?: return null
            val y = m.groupValues[1].toIntOrNull() ?: return null
            val n = when (m.groupValues[3]) {
                "1", "一" -> 1
                "2", "二" -> 2
                "3", "三" -> 3
                else -> return null
            }
            return Term(y, n)
        }

        /** 无法从服务器拿到当前学期时的兜底估算（9 月开学 / 2 月下旬开学）。 */
        fun heuristic(now: Calendar = schoolCalendar()): Term {
            val y = now.get(Calendar.YEAR)
            val m = now.get(Calendar.MONTH) + 1
            return when {
                m >= 8 -> Term(y, 1)
                m >= 2 -> Term(y - 1, 2)
                else -> Term(y - 1, 1)
            }
        }
    }
}

/** 课程表里的一门课（一个上课时段）。 */
data class CourseSession(
    val name: String,
    val teacher: String = "",
    val weekday: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weeks: Set<Int> = emptySet(),
    val weeksRaw: String = "",
    val room: String = "",
    val campus: String = "",
    val className: String = "",
    val courseCode: String = "",
    val credit: String = "",
    val groupName: String = "",
) {
    val periodText: String get() = when {
        startPeriod <= 0 -> "节次待定"
        startPeriod == endPeriod -> "第${startPeriod}节"
        else -> "第${startPeriod}-${endPeriod}节"
    }
}

data class ScheduleData(
    val term: Term,
    val sessions: List<CourseSession> = emptyList(),
    val practical: List<CourseSession> = emptyList(),
    val rawJson: String = "",
    val partialForChanges: Boolean = false,
    val officialRowCountChecked: Boolean = false,
) {
    val maxPeriod: Int get() = ((sessions + practical).maxOfOrNull { it.endPeriod } ?: 12).coerceAtLeast(12)
    val maxWeek: Int get() = ((sessions + practical).maxOfOrNull { it.weeks.maxOrNull() ?: 0 } ?: 0).coerceIn(20, 30)
}

data class GradeItem(
    val courseName: String,
    val courseCode: String = "",
    val score: String = "",
    val scoreValue: Double? = null,
    val gpa: Double? = null,
    val credit: Double? = null,
    val termLabel: String = "",
    val termKey: String = "",
    val nature: String = "",
    val category: String = "",
    val examType: String = "",
    val teacher: String = "",
    val hours: String = "",
    val raw: Map<String, String> = emptyMap(),
    val order: Int = 0,
) {
    val failed: Boolean
        get() {
            val v = scoreValue
            if (v != null) return v < 60.0
            if (score.contains("不及格") || score.contains("不合格")) return true
            return score in setOf("未通过", "不通过")
        }

    val passed: Boolean get() = scoreValue?.let { it >= 60 } ?: (score.trim() in
        setOf("优秀", "良好", "中等", "及格", "合格", "通过", "已通过", "优", "良", "中"))
}

data class GradeStats(
    val weightedAvg: Double? = null,
    val avgGpa: Double? = null,
    val totalCredits: Double = 0.0,
    val passedCredits: Double = 0.0,
    val courseCount: Int = 0,
    val failCount: Int = 0,
    val scoredCount: Int = 0,
    val weightedCount: Int = 0,
    val gpaCount: Int = 0,
    val weightedGpaCount: Int = 0,
)

data class ExamItem(
    val courseName: String,
    val courseCode: String = "",
    val time: String = "",
    val date: String = "",
    val startTime: String = "",
    val room: String = "",
    val seat: String = "",
    val examName: String = "",
    val campus: String = "",
    val teacher: String = "",
    val raw: Map<String, String> = emptyMap(),
    val order: Int = 0,
    val endTime: String = "",
) {
    fun isPast(now: LocalDateTime = LocalDateTime.now(SCHOOL_ZONE)): Boolean {
        if (date.isBlank()) return false
        val currentDate = now.toLocalDate().toString()
        return date < currentDate || (date == currentDate && endTime.isNotBlank() &&
            runCatching { LocalTime.parse(endTime) <= now.toLocalTime() }.getOrDefault(false))
    }
}

data class ProfileField(val label: String, val value: String)

data class NoticeItem(
    val id: String,
    val title: String,
    val date: String = "",
    val url: String = "",
    val summary: String = "",
    /** 通知正文（正方通知栏 xxnr 字段），有正文时直接在原生详情页阅读，不再打开网页。 */
    val content: String = "",
    val truncated: Boolean = false,
    /** 校方给出的稳定记录 ID；本地回退 ID 只用于列表渲染。 */
    val serverId: Boolean = false,
)

/** 动态菜单 / 内置功能统一后的入口。 */
data class MenuItem(
    val title: String,
    val path: String = "",
    val gn: String = "",
    val group: String = "其他",
    val source: String = "menu",
)

data class TermInfo(
    val terms: List<Term>,
    val current: Term,
    val currentWeek: Int? = null,
    val weekEstimated: Boolean = true,
    val termEstimated: Boolean = false,
    val weekAsOf: java.time.LocalDate? = null,
)

data class GenericRow(
    val title: String,
    val fields: List<Pair<String, String>>,
    val raw: Map<String, String>,
)

data class GenericListData(
    val rows: List<GenericRow>,
    val total: Int,
)

sealed interface Dest {
    data class Native(val route: String) : Dest
    data class Web(val path: String) : Dest
    data class ListQuery(val path: String, val title: String, val webPath: String = "") : Dest
}

data class FunctionEntry(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val group: String,
    val iconKey: String,
    val dest: Dest,
)

// ------------------------------------------------------------------ 空闲教室

/** 空闲教室查询条件：某学期、某周、某星期、某几节课。 */
data class RoomQuery(
    val term: Term,
    val week: Int,
    val weekday: Int,
    val periods: List<Int>,
    val campusId: String = "",
    val buildingId: String = "",
    val roomTypeId: String = "",
) {
    val weekMask: Int get() = if (week in 1..31) 1 shl (week - 1) else 0
    val periodMask: Int get() = periods.filter { it in 1..31 }.fold(0) { acc, p -> acc or (1 shl (p - 1)) }
}

data class RoomOption(val value: String, val label: String)

data class RoomFormOptions(
    val campuses: List<RoomOption> = emptyList(),
    val buildings: List<RoomOption> = emptyList(),
    val roomTypes: List<RoomOption> = emptyList(),
)

data class FreeRoom(
    val name: String,
    val code: String = "",
    val campus: String = "",
    val building: String = "",
    val type: String = "",
    val seats: String = "",
    val raw: Map<String, String> = emptyMap(),
)

// ------------------------------------------------------------------ 我的选课（选课结果）

data class SelectedCourse(
    val name: String,
    val className: String = "",
    val teacher: String = "",
    val credit: String = "",
    val nature: String = "",
    val category: String = "",
    val kind: String = "",
    val status: String = "",
    val payStatus: String = "",
    val selectedAt: String = "",
    val termLabel: String = "",
    val termKey: String = "",
    val campus: String = "",
    val college: String = "",
    val code: String = "",
    val raw: Map<String, String> = emptyMap(),
    val order: Int = 0,
)

// ------------------------------------------------------------------ 教学评价

data class EvaluationItem(
    val courseName: String,
    val className: String = "",
    val teacher: String = "",
    val teacherTitle: String = "",
    val college: String = "",
    val status: String = "",
    val termLabel: String = "",
    val raw: Map<String, String> = emptyMap(),
    val order: Int = 0,
) {
    val done: Boolean get() = status.trim() in setOf("已评", "已评教", "已评价", "已完成", "完成", "已提交")
}

// ------------------------------------------------------------------ 学业情况

data class ProgressCounts(
    val plannedTotal: Int = 0,
    val passed: Int = 0,
    val failed: Int = 0,
    val notTaken: Int = 0,
    val studying: Int = 0,
    val outsidePassed: Int = 0,
    val outsideFailed: Int = 0,
)

data class ProgressCourse(
    val title: String,
    val code: String = "",
    val credits: String = "",
    val score: String = "",
    val point: String = "",
    val nature: String = "",
    val term: String = "",
)

data class ProgressCategory(
    val id: String,
    val title: String,
    val required: Double,
    val earned: Double? = null,
    val status: String = "",
    val courses: List<ProgressCourse> = emptyList(),
) {
    val remaining: Double? get() = earned?.let { maxOf(0.0, required - it) }
    val ratio: Float get() = if (required > 0) ((earned ?: 0.0) / required).toFloat().coerceIn(0f, 1f) else 0f
}

data class AcademicProgress(
    val gpa: Double? = null,
    val program: String = "",
    val counts: ProgressCounts? = null,
    val categories: List<ProgressCategory> = emptyList(),
) {
    val isEmpty: Boolean get() = gpa == null && counts == null && categories.isEmpty()
}

sealed interface LoadResult<out T> {
    data class Ok<T>(
        val data: T,
        val fromCache: Boolean = false,
        val updatedAt: Long = 0L,
        val warning: String? = null,
        val source: String? = null,
        val attemptedAt: Long = 0,
    ) : LoadResult<T>

    data class Err(val message: String, val sourceUnsupported: Boolean = false, val attemptedAt: Long = 0) : LoadResult<Nothing>
}

fun todayWeekday(now: Calendar = schoolCalendar()): Int {
    val dow = now.get(Calendar.DAY_OF_WEEK)
    return if (dow == Calendar.SUNDAY) 7 else dow - 1
}

val WEEKDAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
