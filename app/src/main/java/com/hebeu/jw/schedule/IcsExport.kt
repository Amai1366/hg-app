package com.hebeu.jw.schedule

import com.hebeu.jw.data.model.PeriodClock
import com.hebeu.jw.data.model.SCHOOL_ZONE
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 生成 RFC 5545 .ics 日历文件：按实际课次逐条输出 VEVENT，时区换算为 UTC。 */
object IcsExport {
    private val UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.US).withZone(ZoneOffset.UTC)

    data class Result(val content: String, val written: Int, val omitted: Int)
    fun build(occurrences: List<Occurrence>, generatedAt: Long, calendarName: String = "HUE助手课表"): String =
        generate(occurrences, generatedAt, calendarName).content

    fun generate(occurrences: List<Occurrence>, generatedAt: Long, calendarName: String = "HUE助手课表"): Result {
        val sb = StringBuilder()
        sb.appendLine("BEGIN:VCALENDAR")
        sb.appendLine("VERSION:2.0")
        sb.appendLine("PRODID:-//HUE助手//Timetable//ZH")
        sb.appendLine("CALSCALE:GREGORIAN")
        sb.appendLine("METHOD:PUBLISH")
        sb.appendLine("X-WR-CALNAME:" + escape(calendarName))
        sb.appendLine("X-WR-TIMEZONE:Asia/Shanghai")
        val stamp = UTC.format(Instant.ofEpochMilli(generatedAt))
        val seen = HashSet<String>()
        for (occ in occurrences.sortedWith(compareBy<Occurrence> { it.date }.thenBy { it.startPeriod }.thenBy { it.name })) {
            if (occ.name.isBlank()) continue
            val startMin = PeriodClock.startMin(occ.startPeriod)
            val endMin = PeriodClock.endMin(occ.endPeriod)
            if (startMin <= 0 || endMin <= startMin || endMin >= 24 * 60) continue
            if (!seen.add(occ.key + "@" + occ.date.toEpochDay())) continue
            val startMillis = occ.date.atTime(startMin / 60, startMin % 60).atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
            val endMillis = occ.date.atTime(endMin / 60, endMin % 60).atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
            sb.appendLine("BEGIN:VEVENT")
            sb.appendLine("UID:" + uid(occ.key))
            sb.appendLine("DTSTAMP:" + stamp)
            sb.appendLine("DTSTART:" + UTC.format(Instant.ofEpochMilli(startMillis)))
            sb.appendLine("DTEND:" + UTC.format(Instant.ofEpochMilli(endMillis)))
            sb.appendLine("SUMMARY:" + escape(occ.name))
            if (occ.room.isNotBlank()) sb.appendLine("LOCATION:" + escape(occ.room))
            sb.appendLine("SEQUENCE:" + if (occ.source == Occurrence.SOURCE_OFFICIAL) "0" else "1")
            sb.appendLine("STATUS:CONFIRMED")
            sb.appendLine("END:VEVENT")
        }
        sb.appendLine("END:VCALENDAR")
        val content = sb.toString().replace("\r\n", "\n").replace("\n", "\r\n").split("\r\n").filter { it.isNotEmpty() }
            .joinToString("\r\n") { fold(it) } + "\r\n"
        return Result(content, seen.size, occurrences.size - seen.size)
    }

    /** 转义 TEXT 值中的反斜杠、分号、逗号与换行。 */
    fun escape(text: String): String = buildString {
        for (ch in text) {
            when (ch) {
                '\\' -> append("\\\\")
                ';' -> append("\\;")
                ',' -> append("\\,")
                '\n' -> append("\\n")
                '\r' -> Unit
                else -> append(ch)
            }
        }
    }

    /** 按 UTF-8 字节折行，每行不超过 75 字节，续行以单个空格开头，不拆分多字节字符。 */
    fun fold(line: String): String {
        if (line.toByteArray(Charsets.UTF_8).size <= 75) return line
        val out = StringBuilder()
        var bytes = 0
        var first = true
        for (cp in line.codePoints().toArray()) {
            val s = String(Character.toChars(cp))
            val n = s.toByteArray(Charsets.UTF_8).size
            val limit = if (first) 75 else 74
            if (bytes + n > limit) {
                out.append("\r\n ")
                bytes = 0
                first = false
            }
            out.append(s)
            bytes += n
        }
        return out.toString()
    }

    /** 稳定匿名 UID：同一课次移动后保持 UID 不变，不包含课程名或账号。 */
    fun uid(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = digest.take(12).joinToString("") { "%02x".format(it) }
        return "$hex@hebeu-jw"
    }
}
