package com.hebeu.jw.parcel

import com.hebeu.jw.parcel.ui.formatArrival
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class ParcelArrivalLabelTest {
    private fun ms(utc: String) = Instant.parse(utc).toEpochMilli()

    @Test fun olderArrivalIncludesBothSchoolDateAndClockWithoutCrashing() {
        assertEquals("12月20日 15:12 到站",
            formatArrival(ms("2026-12-20T07:12:00Z"), ms("2026-12-22T04:00:00Z")))
    }

    @Test fun todayAndYesterdayKeepTheirRelativeLabels() {
        val now = ms("2026-12-22T04:00:00Z")
        assertEquals("今天 08:15 到站", formatArrival(ms("2026-12-22T00:15:00Z"), now))
        assertEquals("昨天 16:35 到站", formatArrival(ms("2026-12-21T08:35:00Z"), now))
    }

    @Test fun switchesAtShanghaiMidnightEvenWhenUtcDateHasNotChanged() {
        val midnight = ms("2026-12-21T16:00:00Z")
        assertEquals("昨天 23:59 到站", formatArrival(midnight - 1, midnight))
        assertEquals("今天 00:00 到站", formatArrival(midnight, midnight))
    }
}
