package com.hebeu.jw.freetime

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.model.TermInfo
import com.hebeu.jw.ui.TimetableUiState
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class FreeTimeTest {
    private val now = Instant.parse("2026-12-23T08:00:00Z").epochSecond
    private val monday = LocalDate.of(2026, 12, 21)
    private val term = Term(2026, 1)
    private fun make(vararg xs: MinuteSpan, start: Int = 480, end: Int = 720, unknown: List<MinuteSpan> = emptyList()) =
        FreeTime.make(monday, start, end, now, xs.toList(), unknown)
    private fun bad(block: () -> Unit) { try { block(); fail("must refuse invalid input") } catch (_: IllegalArgumentException) {} }
    private fun state(vararg sessions: CourseSession) = TimetableUiState(loading = false, term = term,
        currentWeek = 16, weekEstimated = false, termInfo = TermInfo(listOf(term), term, 16, false),
        updatedAt = now * 1000L, date = monday.plusDays(2), schedule = ScheduleData(term, sessions.toList()))

    @Test fun threeMembersExampleAndExactMinimum() {
        val members = listOf(make(MinuteSpan(480, 570)), make(MinuteSpan(540, 600)), make(MinuteSpan(660, 720)))
        assertEquals(listOf(MinuteSpan(600, 660)), FreeTime.common(members, monday, now, 60).filter { it.start < 1440 })
        assertTrue(FreeTime.common(members, monday, now, 61).none { it.start < 1440 })
    }
    @Test fun unknownAndOutsideCoverageNeverCountAsFree() {
        val a = make(unknown = listOf(MinuteSpan(510, 560)))
        val b = make(start = 540, end = 650)
        assertEquals(listOf(MinuteSpan(560, 650)), FreeTime.common(listOf(a, b), monday, now, 30).filter { it.start < 1440 })
        assertTrue(FreeTime.common(listOf(a, make(start = 780, end = 900)), monday, now, 30).isEmpty())
    }
    @Test fun splitAtMidnightAndCoalesceTouchingSpans() {
        val w = make(MinuteSpan(1390, 1450), MinuteSpan(1450, 1470), start = 0, end = 1440)
        assertEquals(listOf(MinuteSpan(1390, 1440), MinuteSpan(1440, 1470)), w.busy)
    }
    @Test fun roundTripViaRealQrRendererAndReader() {
        val w = make(MinuteSpan(460, 525), MinuteSpan(525, 570), unknown = listOf(MinuteSpan(600, 640)))
        val text = FreeTime.encode(w)
        val grid = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 384, 384)
        val pixels = IntArray(grid.width * grid.height) { if (grid[it % grid.width, it / grid.width]) -0x1000000 else -1 }
        val read = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(grid.width, grid.height, pixels)))).text
        assertEquals(w, FreeTime.decode(read, monday, now + 1))
        assertEquals(listOf(MinuteSpan(480, 570)), w.busy)
    }
    @Test fun refusesForeignWrongWeekExpiredMalformedOversizeAndOutOfBounds() {
        val w = make(MinuteSpan(480, 510)); val text = FreeTime.encode(w)
        for (x in listOf(text.replace("HUE-FREE|1|", "HUE-FREE|2|"), text.replace("Asia/Shanghai", "UTC"),
                text.replace("480.510", "400.510"), text.replace("480.510", "500.500"),
                text.replace("480.510", "510.530,505.510"), text + "|extra", text.replace("480.510", "999999999999.9"),
                "x".repeat(FreeTime.LIMIT + 1))) bad { FreeTime.decode(x, monday, now) }
        bad { FreeTime.decode(text, monday.plusWeeks(1), now) }
        bad { FreeTime.decode(text, monday, w.expires) }
        bad { FreeTime.decode(text, monday, now - 121) }
        bad { FreeTime.common(listOf(w), monday, w.expires, 60) }
    }
    @Test fun unresolvedCourseBlocksOnlyPlausibleTimeAndPersonalFieldsNeverEscape() {
        val s = state(CourseSession("某人的个人课程", teacher = "教师姓名", weekday = 1, startPeriod = 1,
            endPeriod = 2, weeks = setOf(16), room = "楼栋A305", className = "教学班号", courseCode = "PRIVATE"),
            CourseSession("不知周次", weekday = 1, startPeriod = 3, endPeriod = 3))
        val x = timetableAvailability(s, monday, 480, 720, now)
        assertEquals(listOf(MinuteSpan(480, 580)), x.busy)
        assertEquals(listOf(MinuteSpan(600, 645)), x.unknown)
        // Only whitelisted wire fields exist. No need to strip personal labels after serialization.
        val text = FreeTime.encode(x)
        listOf("某人的个人课程", "PRIVATE", "教师姓名", "楼栋A305", "教学班号").forEach { assertFalse(it in text) }
    }
    @Test fun noWeekdayNoPeriodCannotReturnFalseOpenings() {
        val s = state(CourseSession("日期未公布", weekday = 0, startPeriod = 0, endPeriod = 0))
        val w = timetableAvailability(s, monday, 480, 720, now)
        assertTrue(FreeTime.common(listOf(w), monday, now, 60).isEmpty())
    }
    @Test fun currentTermOnlyReliableWeekAndFreshCoverage() {
        val base = state(CourseSession("x", weekday = 1, startPeriod = 1, endPeriod = 1, weeks = setOf(16)))
        for (invalid in listOf(base.copy(weekEstimated = true), base.copy(error = "加载失败"), base.copy(warning = "数据不全"),
            base.copy(term = Term(2025, 1)), base.copy(updatedAt = (now - 86_401) * 1000), state())) {
            bad { timetableAvailability(invalid, monday, 480, 720, now) }
        }
    }
}
