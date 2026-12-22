package com.hebeu.jw.parcel

import org.junit.Assert.*
import org.junit.Test

class ParcelCoordinatorTest {
    @Test fun mergesOnlyVerifiedCrossSourceShipments() {
        val a = testParcel("a", source = "pdd", fullWaybill = "WB001", code = availableCode("001"))
        val b = testParcel("b", source = "other", fullWaybill = "WB001", code = availableCode("001"))
        val clusters = groupParcelSources(mapOf("pdd" to listOf(a), "other" to listOf(b)))
        assertEquals(1, clusters.size)
        assertEquals(setOf("a", "b"), clusters.single().members.map { it.parcel.id }.toSet())
        assertEquals("001", clusters.single().display.code?.value)
        assertEquals(2, groupParcelSources(mapOf(
            "pdd" to listOf(a), "other" to listOf(b.copy(splitShipment = true)),
        )).size)
        assertEquals(2, groupParcelSources(mapOf(
            "pdd" to listOf(a.copy(carrierCode = "")), "other" to listOf(b.copy(carrierCode = "")),
        )).size)
    }

    @Test fun conflictingStatusOrCodeWithdrawsCode() {
        val a = testParcel("a", fullWaybill = "WB001", code = availableCode("001"))
        val b = testParcel("b", fullWaybill = "WB001", code = availableCode("002"))
        val conflict = groupParcelSources(mapOf("one" to listOf(a), "two" to listOf(b))).single()
        assertNull(conflict.display.code)
        val picked = groupParcelSources(mapOf(
            "one" to listOf(a), "two" to listOf(b.copy(status = ParcelStatus.PICKED_UP)),
        )).single()
        assertEquals(ParcelStatus.PICKED_UP, picked.display.status)
        assertNull(picked.display.code)
    }

    @Test fun ambiguousMultipleItemsInOneSourceAreNotMerged() {
        val a = testParcel("a", fullWaybill = "WB001")
        val b = testParcel("b", fullWaybill = "WB001")
        val c = testParcel("c", fullWaybill = "WB001")
        assertEquals(3, groupParcelSources(mapOf("one" to listOf(a, b), "two" to listOf(c))).size)
    }

    @Test fun gatewayMapsOnlySingleCodesAndKeepsUnnumberedItems() {
        val input = GatewayParcel(
            carrier = "顺丰", status = "PENDING",
            pickupCode = GatewayCode("single", "AVAILABLE", "A-02-005"),
        )
        val parcel = input.toParcel("sf")
        assertEquals("A-02-005", parcel.code?.value)
        assertNotEquals(parcel.id, input.toParcel("sf").id)
        assertNull(input.copy(status = "PICKED_UP").toParcel("sf").code)
        assertEquals(PickupCodeState.OFFICIAL_ONLY,
            input.copy(pickupCode = GatewayCode("identity", "AVAILABLE", "123")).toParcel("sf").code?.state)
        assertEquals(PickupCodeState.OFFICIAL_ONLY,
            input.copy(pickupCode = GatewayCode("single", "AVAILABLE", "请出示单号后五位")).toParcel("sf").code?.state)
        assertEquals(ParcelStatus.UNKNOWN, input.copy(status = "UNRECOGNIZED").toParcel("sf").status)
    }
}
