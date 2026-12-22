package com.hebeu.jw

import com.hebeu.jw.schedule.IcsExport
import com.hebeu.jw.schedule.Occurrence
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IcsExportTest {
    private val date = LocalDate.of(2026, 10, 5)
    private fun occ(key: String, name: String = "高等数学", room: String = "教1-101", source: String = Occurrence.SOURCE_OFFICIAL, start: Int = 1, end: Int = 2) =
        Occurrence(key = key, date = date, startPeriod = start, endPeriod = end, name = name, room = room, source = source)

    @Test fun buildUsesUtcCrlfAndStableUid() {
        val generated = 1_800_000_000_000L
        val ics = IcsExport.build(listOf(occ("k1")), generated)
        assertTrue(ics.endsWith("END:VCALENDAR\r\n"))
        assertTrue(ics.contains("BEGIN:VEVENT\r\n"))
        // 上海 08:00-09:40 -> UTC 00:00-01:40
        assertTrue(ics.contains("DTSTART:20261005T000000Z\r\n"))
        assertTrue(ics.contains("DTEND:20261005T014000Z\r\n"))
        assertTrue(ics.contains("SUMMARY:高等数学\r\n"))
        assertTrue(ics.contains("LOCATION:教1-101\r\n"))
        assertTrue(ics.contains("SEQUENCE:0\r\n"))
        val uid = ics.lines().first { it.startsWith("UID:") }
        val again = IcsExport.build(listOf(occ("k1")), generated + 1000)
        assertEquals(uid, again.lines().first { it.startsWith("UID:") })
        // 同一课次调课后 UID 不变、SEQUENCE 递增
        val moved = IcsExport.build(listOf(occ("k1", room = "教1-202", source = Occurrence.SOURCE_MOVED)), generated)
        assertEquals(uid, moved.lines().first { it.startsWith("UID:") })
        assertTrue(moved.contains("SEQUENCE:1\r\n"))
        // 不同课次 UID 不同，且不含课程名
        assertNotEquals(IcsExport.uid("k1"), IcsExport.uid("k2"))
        assertTrue(!IcsExport.uid("高等数学").contains("高等数学"))
    }

    @Test fun escapesTextAndFoldsLongLinesByUtf8Bytes() {
        assertEquals("a\\,b\\;c\\\\d\\ne", IcsExport.escape("a,b;c\\d\ne"))
        val longName = "超长课程名称测试".repeat(8)
        val folded = IcsExport.fold("SUMMARY:$longName")
        folded.split("\r\n").forEach { line ->
            assertTrue(line.toByteArray(Charsets.UTF_8).size <= 75)
        }
        assertTrue(folded.split("\r\n").drop(1).all { it.startsWith(" ") })
        assertEquals("SUMMARY:$longName", folded.replace("\r\n ", ""))
        // 不拆开多字节字符：还原后必须与原文一致
        val ics = IcsExport.build(listOf(occ("k2", name = longName)), 1000)
        assertTrue(ics.contains("SUMMARY:" + IcsExport.fold("SUMMARY:$longName").removePrefix("SUMMARY:")))
    }

    @Test fun skipsInvalidPeriodsAndPendingNames() {
        val ics = IcsExport.build(
            listOf(occ("bad", start = 0, end = 0), occ("empty", name = " "), occ("ok", start = 9, end = 10)),
            1000,
        )
        assertEquals(1, ics.split("BEGIN:VEVENT").size - 1)
        assertTrue(ics.contains("DTSTART:20261005T110000Z\r\n")) // 上海 19:00
        assertTrue(ics.contains("DTEND:20261005T124000Z\r\n"))   // 上海 20:40
    }
}
