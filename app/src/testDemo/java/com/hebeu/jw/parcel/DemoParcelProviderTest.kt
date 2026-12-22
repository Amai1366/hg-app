package com.hebeu.jw.parcel

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 演示版数据源：固定三件虚构包裹（两站、一件只有官方入口），用于 T03 的离线样例核对。 */
class DemoParcelProviderTest {
    private val now = 1_000_000_000L
    private val provider = DemoParcelProvider(clock = { now }, connectDelayMs = 0)

    @Test fun demoParcelsMatchDesignedSample() = runBlocking {
        val connected = provider.connect() as ParcelConnectResult.Connected
        assertTrue(provider.isDemo)
        assertEquals("微快递", provider.displayName)

        val page = provider.listParcels(connected.credential, null)
        assertEquals(ParcelPageKind.SNAPSHOT, page.kind)
        assertNull(page.nextCursor)
        assertEquals(3, page.parcels.size)

        assertEquals(PendingSummary(3, 2), summarizePending(page.parcels))
        val state = ParcelState(phase = ParcelPhase.CONNECTED, parcels = page.parcels, codesAllowed = true)
        val groups = state.pendingGroups(now)
        assertEquals(setOf("北区驿站", "南区自提柜"), groups.map { it.title }.toSet())

        val north = groups.first { it.title == "北区驿站" }
        assertEquals(2, north.items.size)
        assertEquals(setOf("03-12-086", "A-02-005"), north.items.mapNotNull { it.code?.value }.toSet())
        // 组内新到件在前
        assertEquals("A-02-005", north.items.first().code?.value)

        val south = groups.first { it.title == "南区自提柜" }.items.single()
        assertEquals(PickupCodeState.OFFICIAL_ONLY, south.code?.state)
        assertNull(south.code?.value)
        assertNotNull(south.officialUrl)

        // 昨天入站的那件在首次授权后无需运单号即可看到取件点和有效取件码
        val yesterday = page.parcels.first { it.id == "demo-north-1" }
        assertTrue(now - yesterday.arrivedAt!! >= 24 * 3_600_000L)
        assertEquals(PickupCodeState.AVAILABLE, yesterday.code?.state)
        assertEquals("03-12-086", yesterday.code?.value)
    }

    @Test fun demoAuthorizationLifecycle() = runBlocking {
        val connected = provider.connect() as ParcelConnectResult.Connected
        assertTrue(provider.restore(connected.credential) is ParcelRestoreResult.Active)
        assertTrue(provider.restore(connected.credential.copy(expiresAt = now - 1)) is ParcelRestoreResult.Expired)
        assertTrue(provider.restore(connected.credential.copy(token = "other")) is ParcelRestoreResult.Revoked)

        val renewed = provider.renew(connected.credential) as ParcelRenewResult.Renewed
        assertTrue(renewed.credential.expiresAt > connected.credential.expiresAt)
        assertEquals(ParcelDisconnectResult.Revoked, provider.disconnect(connected.credential))

        assertEquals(PickupCodeState.OFFICIAL_ONLY, provider.getPickup(connected.credential, "demo-south-1").state)
        assertEquals("03-12-086", provider.getPickup(connected.credential, "demo-north-1").value)
    }
}
