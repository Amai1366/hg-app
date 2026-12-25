package com.hebeu.jw.freetime

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Half-open minutes from Monday 00:00, no person/course/location information. */
data class MinuteSpan(val start: Int, val end: Int) {
    init { require(start in 0 until end && end <= 7 * 1440) }
}

data class FreeWeek(
    val monday: LocalDate,
    val dayStart: Int,
    val dayEnd: Int,
    val issued: Long,
    val expires: Long,
    val busy: List<MinuteSpan>,
    val unknown: List<MinuteSpan>,
)

object FreeTime {
    const val ZONE = "Asia/Shanghai"
    const val LIMIT = 1600 // Keep the QR readable, reject pasted/foreign excess before parsing.
    const val TTL = 24 * 60 * 60L
    private const val MAX_INTERVALS = 96
    private val zone = ZoneId.of(ZONE)
    fun weekOf(now: Long): LocalDate = Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    private fun covered(start: Int, end: Int, day: Int) = MinuteSpan(day * 1440 + start, day * 1440 + end)

    private fun merge(xs: List<MinuteSpan>): List<MinuteSpan> {
        val out = ArrayList<MinuteSpan>()
        for (x in xs.sortedWith(compareBy<MinuteSpan> { it.start }.thenBy { it.end })) {
            val prev = out.lastOrNull()
            if (prev != null && x.start <= prev.end && x.start / 1440 == prev.start / 1440)
                out[out.lastIndex] = MinuteSpan(prev.start, maxOf(prev.end, x.end))
            else out += x
        }
        return out
    }

    /** Split at each midnight; never reveal availability outside the selected daily range. */
    private fun clip(xs: List<MinuteSpan>, start: Int, end: Int): List<MinuteSpan> =
        merge((0..6).flatMap { day ->
            val window = covered(start, end, day)
            xs.mapNotNull { x ->
                val a = maxOf(window.start, x.start); val b = minOf(window.end, x.end)
                if (a < b) MinuteSpan(a, b) else null
            }
        })

    fun make(monday: LocalDate, start: Int, end: Int, issued: Long, busy: List<MinuteSpan>, unknown: List<MinuteSpan>): FreeWeek {
        require(start in 0 until end && end <= 1440)
        val expiry = minOf(issued + TTL, monday.plusWeeks(1).atStartOfDay(zone).toEpochSecond())
        return FreeWeek(monday, start, end, issued, expiry, clip(busy, start, end), clip(unknown, start, end))
            .also { validate(it, monday, issued) }
    }

    private fun validate(w: FreeWeek, expected: LocalDate, now: Long) {
        require(w.monday == expected && w.monday.dayOfWeek == DayOfWeek.MONDAY) { "周次不同，请选择二维码对应的一周。" }
        require(w.dayStart in 0 until w.dayEnd && w.dayEnd <= 1440) { "无效的分享范围。" }
        require(w.issued in 1..(now + 120L) && w.expires > now && w.expires > w.issued &&
            w.expires - w.issued <= TTL && w.expires <= w.monday.plusWeeks(1).atStartOfDay(zone).toEpochSecond()) { "二维码已过期或时间无效，请重新分享。" }
        val current = weekOf(w.issued)
        require(w.monday == current || w.monday == current.plusWeeks(1)) { "仅支持本周或下周。" }
        for (xs in listOf(w.busy, w.unknown)) {
            require(xs.size <= MAX_INTERVALS && xs == clip(xs, w.dayStart, w.dayEnd)) { "忙闲区间无效或超长。" }
        }
    }

    private fun number(s: String): Int { require(s.length in 1..5 && s.all { it in '0'..'9' }); return s.toInt() }
    private fun spans(s: String): List<MinuteSpan> {
        if (s == "-") return emptyList()
        val parts = s.split(',')
        require(parts.size <= MAX_INTERVALS)
        return parts.map { p ->
            val n = p.split('.'); require(n.size == 2)
            MinuteSpan(number(n[0]), number(n[1]))
        }
    }
    private fun ranges(xs: List<MinuteSpan>) = xs.joinToString(",") { "${it.start}.${it.end}" }.ifEmpty { "-" }

    fun encode(w: FreeWeek): String {
        validate(w, w.monday, w.issued)
        return listOf("HUE-FREE", "1", ZONE, w.monday.toString(), w.dayStart, w.dayEnd, w.issued,
            w.expires, ranges(w.busy), ranges(w.unknown)).joinToString("|").also { require(it.length <= LIMIT) }
    }

    fun decode(payload: String, expected: LocalDate, now: Long): FreeWeek {
        require(payload.length in 1..LIMIT) { "不是有效的 HUE 忙闲码。" }
        val a = payload.split('|', limit = 11)
        require(a.size == 10 && a[0] == "HUE-FREE" && a[1] == "1" && a[2] == ZONE) { "不是支持的 HUE 忙闲码。" }
        require(a[3].length == 10 && listOf(a[6], a[7]).all { p -> p.length in 1..11 && p.all { it in '0'..'9' } })
        val out = FreeWeek(LocalDate.parse(a[3]), number(a[4]), number(a[5]), a[6].toLong(), a[7].toLong(), spans(a[8]), spans(a[9]))
        validate(out, expected, now)
        return out
    }

    fun common(members: List<FreeWeek>, expected: LocalDate, now: Long, minimum: Int): List<MinuteSpan> {
        require(members.isNotEmpty() && members.size <= 16 && minimum in 1..1440)
        members.forEach { validate(it, expected, now) }
        val a = members.maxOf { it.dayStart }; val b = members.minOf { it.dayEnd }
        if (a >= b) return emptyList()
        val blocked = clip(members.flatMap { it.busy + it.unknown }, a, b)
        return buildList {
            for (day in 0..6) {
                val win = covered(a, b, day)
                var at = win.start
                for (x in blocked.filter { it.start / 1440 == day }) {
                    if (x.start - at >= minimum) add(MinuteSpan(at, x.start))
                    at = maxOf(at, x.end)
                }
                if (win.end - at >= minimum) add(MinuteSpan(at, win.end))
            }
        }
    }
}
