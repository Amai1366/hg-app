package com.hebeu.jw.parcel

import com.hebeu.jw.power.ElepayJson
import org.junit.Assert.*
import org.junit.Test

class ParcelServiceRegressionTest {
    @Test fun placeholderIsRejectedEvenWithSubdomainAndTrailingDot() {
        assertTrue(isPlaceholderParcelHost("gateway.example.org."))
        assertTrue(isPlaceholderParcelHost("LOCALHOST"))
        assertFalse(isPlaceholderParcelHost("service.university.edu.cn"))
    }

    @Test fun verifiedPlatformCountsAreDeduplicatedButPartialAndLocalCountsStaySeparate() {
        fun source(id: String) = ParcelState(sourceId = id, phase = ParcelPhase.CONNECTED, complete = true,
            lastVerifiedAt = 100L, parcels = listOf(testParcel(id, source = id, fullWaybill = "001")))
        val complete = listOf(source("a"), source("b"))
        assertEquals("平台上次核对待取 1 件", platformSummaryLabel(complete))
        assertTrue(platformSummaryLabel(complete + ParcelState()).contains("未完整"))
        assertTrue(platformSummaryLabel(emptyList()).contains("未接入"))
        assertEquals("本机记录未核对", ParcelSummary().text)
    }

    @Test fun missingMixedAndConfirmedEmptyLedgersAreDistinct() {
        assertNull(ElepayJson.parseLedger("""{"code":0}"""))
        val empty = ElepayJson.parseLedger("""{"code":0,"data":[]}""")!!
        assertTrue(empty.complete)
        val mixed = ElepayJson.parseLedger("""{"code":0,"data":[{"money":"10","time":"2026-01-02 13:10"},{}]}""")!!
        assertFalse(mixed.complete)
        assertEquals(1, mixed.entries.size)
    }
}
