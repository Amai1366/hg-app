package com.hebeu.jw.parcel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 纯规则：码值保留、分组、汇总、可见性、去重合并。 */
class ParcelRulesTest {
    private val now = 1_000_000L
    private val hour = 3_600_000L

    @Test fun codesKeepLeadingZerosLettersAndSeparators() {
        assertEquals("03-12-086", availableCode("03-12-086").value)
        assertEquals("A-02-005", availableCode("A-02-005").value)
        assertEquals("000123", availableCode("000123").value)
        assertThrows(IllegalArgumentException::class.java) { PickupCode(PickupCodeState.AVAILABLE, "") }
        assertThrows(IllegalArgumentException::class.java) { PickupCode(PickupCodeState.AVAILABLE, null) }
        assertThrows(IllegalArgumentException::class.java) { PickupCode(PickupCodeState.OFFICIAL_ONLY, "03-12-086") }
    }

    @Test fun pendingGroupsNewestFirstAndUnknownStation() {
        val state = ParcelState(
            phase = ParcelPhase.CONNECTED,
            parcels = listOf(
                testParcel("old", stationId = "north", stationName = "北区驿站", arrivedAt = now - 30 * hour, code = availableCode("03-12-086", now + hour)),
                testParcel("new", stationId = "north", stationName = "北区驿站", arrivedAt = now - hour, code = availableCode("A-02-005", now + hour)),
                testParcel("lost", stationId = null, stationName = null, arrivedAt = null, carrierCode = "SF", waybillTail = "9"),
                testParcel("transit", status = ParcelStatus.IN_TRANSIT, carrierCode = "YD", waybillTail = "8", stationId = "south", stationName = "南区"),
                testParcel("done", status = ParcelStatus.PICKED_UP, carrierCode = "STO", waybillTail = "7"),
            ),
        )
        val groups = state.pendingGroups(now)
        assertEquals(listOf("北区驿站", UNKNOWN_STATION_TITLE), groups.map { it.title })
        assertEquals(listOf("new", "old"), groups[0].items.map { it.id })
        assertEquals("03-12-086", groups[0].items[1].code!!.value)
        assertEquals("A-02-005", groups[0].items[0].code!!.value)
        assertEquals(listOf("transit"), state.inTransitParcels(now).map { it.id })
        assertEquals(listOf("done"), state.historyParcels(now).map { it.id })
        val summary = summarizePending(state.parcels)
        assertEquals(PendingSummary(3, 2), summary)
        assertEquals("待取 3 件 · 2 个取件点", summary.text)
    }

    @Test fun pickedUpReturnedAndUnconfirmedNeverShowCode() {
        val picked = testParcel("p", status = ParcelStatus.PICKED_UP, code = availableCode("01"))
            .maskedForDisplay(confirmed = true, codesAllowed = true)
        assertNull(picked.code)
        val returned = testParcel("r", status = ParcelStatus.RETURNED, code = availableCode("02"))
            .maskedForDisplay(confirmed = true, codesAllowed = true)
        assertNull(returned.code)

        val pending = testParcel("w", code = availableCode("03")).maskedForDisplay(confirmed = true, codesAllowed = true)
        assertEquals("03", pending.code!!.value)

        val unconfirmed = pending.maskedForDisplay(confirmed = false, codesAllowed = true)
        assertEquals(PickupCodeState.UNCONFIRMED, unconfirmed.code!!.state)
        assertNull(unconfirmed.code!!.value)
        assertEquals("取件码未重新确认", unconfirmed.codeHint())

        val background = pending.maskedForDisplay(confirmed = true, codesAllowed = false)
        assertEquals(PickupCodeState.UNCONFIRMED, background.code!!.state)
        assertNull(background.code!!.value)
    }

    @Test fun expiredCodeIsWithdrawnOnRender() {
        val state = ParcelState(
            phase = ParcelPhase.CONNECTED,
            parcels = listOf(testParcel("a", code = availableCode("03-12-086", expiresAt = now + 1000))),
        )
        assertEquals("03-12-086", state.visibleParcels(now).single().code!!.value)
        val expired = state.visibleParcels(now + 1000).single()
        assertEquals(PickupCodeState.EXPIRED, expired.code!!.state)
        assertNull(expired.code!!.value)
        assertEquals("取件码已失效", expired.codeHint())

        val noExpiry = ParcelState(
            phase = ParcelPhase.CONNECTED,
            parcels = listOf(testParcel("b", code = availableCode("A-02-005"))),
        )
        assertEquals("A-02-005", noExpiry.visibleParcels(now + 999_999).single().code!!.value)
    }

    @Test fun hintsCoverMissingCodeStates() {
        assertEquals("平台暂未提供取件码", testParcel("a").codeHint())
        assertEquals("平台暂未提供取件码", testParcel("a", code = PickupCode(PickupCodeState.OFFICIAL_ONLY)).codeHint())
        assertEquals("取件码尚未生成", testParcel("a", code = PickupCode(PickupCodeState.NOT_GENERATED)).codeHint())
        assertEquals("取件码暂时无法获取", testParcel("a", code = PickupCode(PickupCodeState.FAILED)).codeHint())
        assertNull(testParcel("a", code = availableCode("1")).codeHint())
    }

    @Test fun newerVersionWinsAndLateEventIsIgnored() {
        val current = testParcel("a", status = ParcelStatus.PICKED_UP, eventVersion = 5)
        val late = testParcel("a", status = ParcelStatus.PENDING, eventVersion = 3, code = availableCode("old"))
        val merged = mergeParcels(current, late)
        assertFalse(merged.unknownOrder)
        assertEquals(ParcelStatus.PICKED_UP, merged.parcel.status)
        assertNull(merged.parcel.code)

        val newer = testParcel("a", status = ParcelStatus.PICKED_UP, eventVersion = 6, updatedAt = 2000)
        assertEquals(ParcelStatus.PICKED_UP, mergeParcels(current, newer).parcel.status)
        assertEquals(6L, mergeParcels(current, newer).parcel.eventVersion)
    }

    @Test fun sameVersionFillsMetadataWithoutRestoringOldCode() {
        val existing = testParcel("a", eventVersion = 2, code = availableCode("03-12-086"), stationName = "北区驿站")
        val duplicate = testParcel("a", eventVersion = 2, code = null, stationName = null, stationId = null)
        val merged = mergeParcels(existing, duplicate).parcel
        assertNull(merged.code)
        assertEquals("北区驿站", merged.stationName)
    }

    @Test fun orderByBusinessTimeWhenVersionsAbsent() {
        val older = testParcel("a", eventVersion = null, updatedAt = 100)
        val newer = testParcel("a", eventVersion = null, updatedAt = 200, stationName = "南区自提柜")
        val forward = mergeParcels(older, newer)
        assertFalse(forward.unknownOrder)
        assertEquals("南区自提柜", forward.parcel.stationName)
        assertEquals("南区自提柜", mergeParcels(newer, older).parcel.stationName)
        assertEquals(ParcelOrder.SAME, compareParcelOrder(newer, testParcel("a", eventVersion = null, updatedAt = 200)))
    }

    @Test fun missingOrderIsReportedInsteadOfGuessed() {
        val existing = testParcel("a", eventVersion = null, updatedAt = 0, stationName = "北区驿站")
        val different = testParcel("a", eventVersion = null, updatedAt = 0, stationName = "南区自提柜")
        val result = mergeParcels(existing, different)
        assertTrue(result.unknownOrder)
        assertEquals("北区驿站", result.parcel.stationName)

        val versioned = testParcel("a", eventVersion = 3, updatedAt = 500, stationName = "南区自提柜")
        assertEquals(ParcelOrder.INCOMING_NEWER, compareParcelOrder(existing, versioned))
        assertEquals(
            ParcelOrder.UNKNOWN,
            compareParcelOrder(testParcel("a", eventVersion = 3), testParcel("a", eventVersion = null, updatedAt = 500)),
        )
    }

    @Test fun sameShipmentNeedsCarrierFullWaybillAndNoSplit() {
        val a = testParcel("a", carrierCode = "ZTO", waybillTail = "1234", fullWaybill = "WB0001234")
        assertTrue(sameShipment(a, testParcel("b", carrierCode = "zto", waybillTail = "1234", fullWaybill = "WB0001234")))
        assertFalse(sameShipment(a, testParcel("b", carrierCode = "YTO", waybillTail = "1234", fullWaybill = "WB0001234")))
        assertFalse(sameShipment(a, testParcel("b", carrierCode = "ZTO", waybillTail = "1234", fullWaybill = null)))
        assertFalse(sameShipment(a, testParcel("b", carrierCode = "ZTO", waybillTail = "1234", fullWaybill = "WB0009999")))
        assertFalse(
            sameShipment(a, testParcel("b", carrierCode = "ZTO", waybillTail = "1234", fullWaybill = "WB0001234", splitShipment = true)),
        )
    }
}
