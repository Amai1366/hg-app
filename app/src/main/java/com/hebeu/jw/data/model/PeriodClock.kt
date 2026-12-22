package com.hebeu.jw.data.model

import java.util.Calendar

/**
 * 常见作息表：用于判断「正在上课 / 下一节 / 已结束」以及上课提醒时间。
 * 教务课表只返回节次，不返回作息时间，这里采用学校常见作息。
 */
object PeriodClock {
    private val starts = intArrayOf(
        8 * 60, 8 * 60 + 55, 10 * 60, 10 * 60 + 55,
        14 * 60, 14 * 60 + 55, 16 * 60, 16 * 60 + 55,
        19 * 60, 19 * 60 + 55, 20 * 60 + 50, 21 * 60 + 45,
    )
    private val ends = intArrayOf(
        8 * 60 + 45, 9 * 60 + 40, 10 * 60 + 45, 11 * 60 + 40,
        14 * 60 + 45, 15 * 60 + 40, 16 * 60 + 45, 17 * 60 + 40,
        19 * 60 + 45, 20 * 60 + 40, 21 * 60 + 35, 22 * 60 + 30,
    )

    fun hasTimes(start: Int, end: Int): Boolean = start in 1..starts.size && end in start..ends.size

    fun startMin(period: Int): Int = starts.getOrElse(period - 1) { 0 }
    fun endMin(period: Int): Int = ends.getOrElse(period - 1) { 24 * 60 }

    fun nowMinutes(): Int {
        val c = schoolCalendar()
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    fun timeText(minutes: Int): String {
        if (minutes <= 0 || minutes >= 24 * 60) return ""
        return String.format(java.util.Locale.CHINA, "%02d:%02d", minutes / 60, minutes % 60)
    }
}
