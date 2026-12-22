package com.hebeu.jw

import com.hebeu.jw.assistant.*
import com.hebeu.jw.data.ServiceDirectory
import com.hebeu.jw.data.model.GradeItem
import com.hebeu.jw.data.parse.computeStats
import com.hebeu.jw.todo.*
import com.hebeu.jw.ui.currentPeriodBlock
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class UserExperienceAuditRegressionTest {
    private val day = LocalDate.of(2026, 12, 22)
    private val now = todoDueDateTime(day, 12, 0)
    private fun task(id: String, offset: Long, hour: Int, done: Boolean = false) =
        TodoItem(id, id, dueAt = todoDueDateTime(day.plusDays(offset), hour, 0), done = done)

    @Test fun urgentFutureDeadlinesStayVisibleBesideAnOverdueBacklog() {
        val tasks = listOf(task("old-a", -5, 4), task("old-b", -2, 15), task("today", 0, 18),
            task("today-missed", 0, 9), task("done", 0, 8, true), task("later", 1, 9))
        assertEquals(2, deadlineSummary(tasks, now).today)
        assertEquals(3, deadlineSummary(tasks, now).overdue)
        assertEquals("today", dueTodayOrOverdue(tasks, now, limit = 2).first().id)
        assertEquals(0, deadlineSummary(listOf(task("past", -1, 20)), now).today)
    }

    @Test fun roomShortcutDoesNotInventAnEarlierPeriodAtNight() {
        assertEquals(1, currentPeriodBlock(7 * 60))
        assertEquals(3, currentPeriodBlock(9 * 60 + 40))
        assertEquals(11, currentPeriodBlock(22 * 60))
        assertNull(currentPeriodBlock(22 * 60 + 30))
        assertNull(currentPeriodBlock(23 * 60 + 59))
    }

    @Test fun gradeSummaryRequiresPositiveWeightsAndAnUnambiguousCourse() {
        val rows = listOf(
            GradeItem("大学物理A", scoreValue = 90.0, gpa = 4.0, credit = 1.0),
            GradeItem("大学物理B", scoreValue = 70.0, gpa = 2.0, credit = 3.0))
        val q = Query(listOf(Source.GRADES))
        assertEquals(2.5, computeStats(rows).avgGpa!!, 0.00001)
        assertTrue(gradeText(rows, q, "我的平均绩点是多少？", officialGpa = 3.77).contains("学校官方累计平均绩点 3.77"))
        assertTrue(gradeText(rows, q, "我的平均绩点是多少？").contains("学校官方累计平均绩点 未获取"))
        assertFalse(gradeText(rows, q, "我的平均绩点是多少？").contains("绩点 2.5"))
        assertFalse(gradeText(rows, q, "平均绩点", term = com.hebeu.jw.data.model.Term(2025, 1), officialGpa = 3.77).contains("3.77"))
        assertFalse(gradeText(rows, q, "宇宙史成绩").contains("绩点 2.5"))
        assertTrue(gradeText(rows, q, "大学物理的成绩").contains("请指定一门"))
        assertTrue(gradeText(rows, q, "大学物理A的成绩是多少").contains("绩点 4.0"))
        assertEquals("有机化学", localGradeSubject("有机化学成绩是多少？"))
    }

    @Test fun unavailableWeatherIsNotAnActionAndPickupDoesNotPromiseCodes() {
        assertNull(ServiceDirectory.byId("weather"))
        assertTrue(ServiceDirectory.search("天气").none { it.id == "weather" })
        assertEquals("取件平台", ServiceDirectory.quickLabel(ServiceDirectory.byId("parcel_identity")!!))
    }
}
