package com.hebeu.jw.ui

import com.hebeu.jw.data.FunctionCatalog
import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.ExamItem
import com.hebeu.jw.data.model.FreeRoom
import com.hebeu.jw.data.model.FunctionEntry
import com.hebeu.jw.data.model.GenericListData
import com.hebeu.jw.data.model.GradeItem
import com.hebeu.jw.data.model.MenuItem
import com.hebeu.jw.data.model.RoomQuery
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.model.TermInfo
import com.hebeu.jw.data.model.todayWeekday
import com.hebeu.jw.data.repo.schoolDate
import com.hebeu.jw.schedule.ScheduleEdit
import java.time.LocalDate

data class LoginUiState(val loading: Boolean = false)

data class HomeUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val term: Term? = null,
    val termInfo: TermInfo? = null,
    val todayCourses: List<CourseSession> = emptyList(),
    val tomorrowCourses: List<CourseSession> = emptyList(),
    val todayWeekday: Int = todayWeekday(),
    val currentWeek: Int? = null,
    val weekEstimated: Boolean = true,
    val examCount: Int = 0,
    val nextExam: ExamItem? = null,
    val functions: List<FunctionEntry> = FunctionCatalog.allEntries(emptyList()),
    val menuItems: List<MenuItem> = emptyList(),
    val termWarning: String? = null,
    val courseWarning: String? = null,
    val courseAvailable: Boolean = false,
    val courseConfirmed: Boolean = false,
    val updatedAt: Long = 0L,
    val fromCache: Boolean = false,
)

data class TimetableUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val termInfo: TermInfo? = null,
    val term: Term? = null,
    val schedule: ScheduleData? = null,
    /** 应用本地调课 / 停课 / 补课后的当周生效课表；各页面与导出共同读取。 */
    val effective: ScheduleData? = null,
    val termEdits: List<ScheduleEdit> = emptyList(),
    val selectedWeek: Int = 1,
    val currentWeek: Int? = null,
    val weekEstimated: Boolean = true,
    val fromCache: Boolean = false,
    val warning: String? = null,
    val updatedAt: Long = 0L,
    val demo: Boolean = false,
    val date: LocalDate = schoolDate(System.currentTimeMillis()),
) {
    val maxWeek: Int get() = maxOf(schedule?.maxWeek ?: 20, currentWeek ?: 1)
}

data class GradesUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val grades: List<GradeItem> = emptyList(),
    val selectedTerm: String? = null,
    val fromCache: Boolean = false,
    val warning: String? = null,
    val updatedAt: Long = 0L,
)

data class ExamsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val exams: List<ExamItem> = emptyList(),
    val term: Term? = null,
    val fromCache: Boolean = false,
    val warning: String? = null,
    val updatedAt: Long = 0L,
)

data class GenericUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val error: String? = null,
    val data: GenericListData? = null,
    val fromCache: Boolean = false,
    val warning: String? = null,
    val updatedAt: Long = 0L,
)

data class RoomsUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val rooms: List<FreeRoom> = emptyList(),
    val query: RoomQuery? = null,
    val fromCache: Boolean = false,
    val warning: String? = null,
    val updatedAt: Long = 0L,
)
