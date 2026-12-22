package com.hebeu.jw.parcel

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 快递仓库的同步规则测试，覆盖验收清单 T02–T07 中可离线验证的部分。
 * 所有包裹、站点与取件码均为虚构样例。
 */
class ParcelRepositoryTest {
    private val start = 1_000_000L
    private var now = start
    private val cred = ParcelCredential("auth-1", "token-1", start + 60_000L)

    private class Ctx(
        val provider: FakeParcelProvider,
        val store: FakeParcelStore,
        val repo: ParcelRepository,
        val waits: MutableList<Long>,
        val scope: CoroutineScope,
    )

    private fun scenario(block: suspend Ctx.() -> Unit) = runBlocking {
        val provider = FakeParcelProvider()
        val store = FakeParcelStore()
        val waits = mutableListOf<Long>()
        val scope = CoroutineScope(coroutineContext + Dispatchers.Unconfined)
        val repo = ParcelRepository(
            scope = scope,
            provider = provider,
            store = store,
            clock = { now },
            wait = { waits += it },
        )
        Ctx(provider, store, repo, waits, scope).block()
    }

    // ------------------------------------------------------------------ T02 授权生命周期

    @Test fun connectCancelledLeavesNoCredential() = scenario {
        provider.connectResult = { ParcelConnectResult.Cancelled }
        repo.connect()
        assertEquals(ParcelPhase.DISCONNECTED, repo.state.value.phase)
        assertNull(store.saved)
        assertEquals(0, store.saves)
        assertTrue(provider.listCalls.isEmpty())
    }

    @Test fun connectSavesEncryptedCredentialAndLoadsParcels() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(parcels = listOf(testParcel("a", code = availableCode("03-12-086", now + 9_000))))
        }
        repo.connect()
        val state = repo.state.value
        assertEquals(ParcelPhase.CONNECTED, state.phase)
        assertTrue(state.complete)
        assertTrue(state.loadedOnce)
        assertEquals(cred, store.saved?.credential)
        assertEquals(true, store.saved?.deviceLock)
        assertEquals("03-12-086", state.parcels.single().code?.value)
        assertEquals("待取 1 件 · 1 个取件点", state.pendingSummary?.text)
    }

    @Test fun failedCredentialSaveKeepsSessionWithNotice() = scenario {
        store.saveResult = false
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ -> ParcelPage() }
        repo.connect()
        assertTrue(repo.state.value.connected)
        assertEquals("未能加密保存授权，本次使用后需重新连接", repo.state.value.notice)
        assertNull(store.saved)
    }

    @Test fun validSavedSessionRestoresAfterDeviceLockWithoutConnect() = scenario {
        store.saved = StoredParcelSession(cred, deviceLock = true)
        provider.listHandler = { _, _ -> ParcelPage(parcels = listOf(testParcel("a", code = availableCode("A-02-005", now + 9_000)))) }
        var lockCalls = 0
        repo.open { lockCalls++; true }
        assertEquals(1, lockCalls)
        assertEquals(0, provider.connectCalls)
        assertEquals(1, provider.restoreCalls)
        assertTrue(repo.state.value.connected)
        assertEquals("A-02-005", repo.state.value.parcels.single().code?.value)
    }

    @Test fun savedSessionWithoutDeviceLockSkipsVerification() = scenario {
        store.saved = StoredParcelSession(cred, deviceLock = false)
        provider.listHandler = { _, _ -> ParcelPage() }
        var lockCalls = 0
        repo.open { lockCalls++; false }
        assertEquals(0, lockCalls)
        assertTrue(repo.state.value.connected)
        assertTrue(repo.state.value.confirmedEmpty)
    }

    @Test fun cancelledDeviceLockKeepsAuthorizationButRevealsNothing() = scenario {
        store.saved = StoredParcelSession(cred, deviceLock = true)
        repo.open { false }
        assertFalse(repo.state.value.connected)
        assertTrue(repo.state.value.deviceLocked)
        assertTrue(store.saved != null)
        assertTrue(repo.state.value.parcels.isEmpty())
        assertEquals(0, provider.restoreCalls)
        repo.open { true }
        assertEquals(1, provider.restoreCalls)
    }

    @Test fun expiredSavedSessionIsClearedWithoutShowingOldCodes() = scenario {
        store.saved = StoredParcelSession(cred, deviceLock = false)
        now = cred.expiresAt
        repo.open { true }
        assertTrue(repo.state.value.expired)
        assertFalse(repo.state.value.connected)
        assertTrue(repo.state.value.parcels.isEmpty())
        assertNull(store.saved)
        assertEquals(0, provider.restoreCalls)
    }

    @Test fun credentialExpiryDuringUseClearsSessionAndCodes() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(parcels = listOf(testParcel("a", code = availableCode("03-12-086", now + 500_000))))
        }
        repo.connect()
        assertEquals("03-12-086", repo.state.value.parcels.single().code?.value)
        now = cred.expiresAt
        repo.refresh()
        assertTrue(repo.state.value.expired)
        assertFalse(repo.state.value.connected)
        assertTrue(repo.state.value.parcels.isEmpty())
        assertNull(store.saved)
        assertEquals(1, provider.listCalls.size)
    }

    @Test fun restoreExpiredAndRevokedAreHandledSeparately() = scenario {
        store.saved = StoredParcelSession(cred, deviceLock = false)
        provider.restoreResult = { ParcelRestoreResult.Expired }
        repo.open { true }
        assertTrue(repo.state.value.expired)
        assertNull(store.saved)

        store.saved = StoredParcelSession(cred, deviceLock = false)
        provider.restoreResult = { ParcelRestoreResult.Revoked }
        repo.open { true }
        assertFalse(repo.state.value.connected)
        assertFalse(repo.state.value.expired)
        assertTrue(repo.state.value.notice.orEmpty().contains("撤回"))
        assertNull(store.saved)
    }

    @Test fun restoreUnavailableKeepsCredentialForRetry() = scenario {
        store.saved = StoredParcelSession(cred, deviceLock = false)
        provider.restoreResult = { ParcelRestoreResult.Unavailable("服务暂时不可用，请稍后重试") }
        repo.open { true }
        assertTrue(repo.state.value.connected)
        assertEquals("服务暂时不可用，请稍后重试", repo.state.value.error)
        assertEquals(cred, store.saved?.credential)

        provider.restoreResult = { ParcelRestoreResult.Active(it) }
        provider.listHandler = { _, _ -> ParcelPage(parcels = listOf(testParcel("a"))) }
        repo.refresh()
        assertNull(repo.state.value.error)
        assertEquals(1, repo.state.value.parcels.size)
    }

    // ------------------------------------------------------------------ T03 三件、两站、一件缺码

    @Test fun threeParcelsTwoStationsOneOfficialOnly() = scenario {
        val hour = 3_600_000L
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(
                parcels = listOf(
                    testParcel(
                        "north-old", carrier = "中通快递", carrierCode = "ZTO", waybillTail = "4821",
                        stationId = "north", stationName = "北区驿站",
                        arrivedAt = now - 26 * hour, updatedAt = now - 20 * hour, eventVersion = 1,
                        code = availableCode("03-12-086", now + 9_000),
                    ),
                    testParcel(
                        "north-new", carrier = "圆通速递", carrierCode = "YTO", waybillTail = "7735",
                        stationId = "north", stationName = "北区驿站",
                        arrivedAt = now - 3 * hour, updatedAt = now - 2 * hour, eventVersion = 2,
                        code = availableCode("A-02-005", now + 9_000),
                    ),
                    testParcel(
                        "south", carrier = "顺丰速运", carrierCode = "SF", waybillTail = "9012",
                        stationId = "south", stationName = "南区自提柜",
                        arrivedAt = now - hour, updatedAt = now - hour, eventVersion = 3,
                        code = PickupCode(PickupCodeState.OFFICIAL_ONLY),
                        officialUrl = "https://example.invalid/parcel/south",
                    ),
                ),
            )
        }
        repo.connect()
        val state = repo.state.value
        assertEquals(PendingSummary(3, 2), state.pendingSummary)
        assertEquals("待取 3 件 · 2 个取件点", state.pendingSummary?.text)

        val groups = state.pendingGroups(now)
        assertEquals(listOf("南区自提柜", "北区驿站"), groups.map { it.title })
        val north = groups.first { it.title == "北区驿站" }
        assertEquals(listOf("north-new", "north-old"), north.items.map { it.id })
        assertEquals("03-12-086", north.items.first { it.id == "north-old" }.code?.value)
        assertEquals("A-02-005", north.items.first { it.id == "north-new" }.code?.value)

        val south = groups.first { it.title == "南区自提柜" }.items.single()
        assertEquals(PickupCodeState.OFFICIAL_ONLY, south.code?.state)
        assertNull(south.code?.value)
        assertNotNull(south.officialUrl)
        // 列表已带码或只有官方入口时不做额外补查
        assertTrue(provider.pickupCalls.isEmpty())
    }

    @Test fun missingCodeIsLookedUpOnDemandWithoutDroppingParcel() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ -> ParcelPage(parcels = listOf(testParcel("m", code = null))) }
        provider.pickupHandler = { _, _ -> availableCode("007", now + 9_000) }
        repo.connect()
        assertEquals(listOf("m"), provider.pickupCalls)
        assertEquals("007", repo.state.value.parcels.single().code?.value)
        assertEquals(1, repo.state.value.pendingSummary?.pendingCount)
        assertEquals(1, repo.state.value.parcels.size)
    }

    @Test fun lookupReturnsNotGenerated() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ -> ParcelPage(parcels = listOf(testParcel("a", code = null))) }
        provider.pickupHandler = { _, _ -> PickupCode(PickupCodeState.NOT_GENERATED) }
        repo.connect()
        assertEquals(PickupCodeState.NOT_GENERATED, repo.state.value.parcels.single().code?.state)
        assertEquals("取件码尚未生成", repo.state.value.parcels.single().codeHint())
    }

    @Test fun lookupReturnsOfficialOnly() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ -> ParcelPage(parcels = listOf(testParcel("a", code = null, officialUrl = "https://example.invalid/a"))) }
        provider.pickupHandler = { _, _ -> PickupCode(PickupCodeState.OFFICIAL_ONLY) }
        repo.connect()
        assertEquals(PickupCodeState.OFFICIAL_ONLY, repo.state.value.parcels.single().code?.state)
        assertEquals("平台暂未提供取件码", repo.state.value.parcels.single().codeHint())
        assertEquals("https://example.invalid/a", repo.state.value.parcels.single().officialUrl)
    }

    @Test fun lookupTemporaryFailureMarksFailedAfterOneRetry() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ -> ParcelPage(parcels = listOf(testParcel("a", code = null))) }
        provider.pickupHandler = { _, _ -> throw ParcelException.Network() }
        repo.connect()
        assertEquals(2, provider.pickupCalls.size)
        assertEquals(PickupCodeState.FAILED, repo.state.value.parcels.single().code?.state)
        assertEquals("取件码暂时无法获取", repo.state.value.parcels.single().codeHint())
        assertTrue(repo.state.value.complete)
        assertNull(repo.state.value.error)
    }

    @Test fun lookupFromPreviousRoundCannotWriteIntoNewRound() = scenario {
        val gate = CompletableDeferred<Unit>()
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ -> ParcelPage(parcels = listOf(testParcel("m", code = null))) }
        var lookups = 0
        provider.pickupHandler = { _, _ ->
            if (++lookups == 1) {
                withContext(NonCancellable) { gate.await() }
                availableCode("OLD007", now + 9_000)
            } else availableCode("NEW008", now + 9_000)
        }
        repo.connect()
        repo.refresh()
        assertEquals(listOf("m", "m"), provider.pickupCalls)
        gate.complete(Unit)
        yield()
        assertEquals("NEW008", repo.state.value.parcels.single().code?.value)
    }

    // ------------------------------------------------------------------ T04 去重、跨页与乱序

    @Test fun duplicateAcrossPagesIsMerged() = scenario {
        val parcel = testParcel("a", eventVersion = 1, updatedAt = 10, code = availableCode("001", now + 9_000))
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, cursor ->
            if (cursor == null) ParcelPage(parcels = listOf(parcel), nextCursor = "p2")
            else ParcelPage(parcels = listOf(parcel), nextCursor = null)
        }
        repo.connect()
        assertEquals(1, repo.state.value.parcels.size)
        assertEquals(PendingSummary(1, 1), repo.state.value.pendingSummary)
        assertEquals("001", repo.state.value.parcels.single().code?.value)
    }

    @Test fun sameTailDifferentParcelsAreKept() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(
                parcels = listOf(
                    testParcel("a", carrierCode = "ZTO", waybillTail = "1234", fullWaybill = "WB0001"),
                    testParcel("b", carrierCode = "ZTO", waybillTail = "1234", fullWaybill = "WB0002", stationId = "south", stationName = "南区自提柜"),
                ),
            )
        }
        repo.connect()
        assertEquals(2, repo.state.value.parcels.size)
        assertEquals(2, repo.state.value.pendingSummary?.pendingCount)
    }

    @Test fun repositoryKeepsDistinctSourceRecordsForCoordinator() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(
                parcels = listOf(
                    testParcel(
                        "a", source = "s1", carrierCode = "ZTO", fullWaybill = "WB001",
                        eventVersion = 1, updatedAt = 10, code = availableCode("03-12-086", now + 9_000),
                    ),
                    testParcel(
                        "b", source = "s2", carrierCode = "zto", fullWaybill = "WB001",
                        eventVersion = 2, updatedAt = 20, stationId = null, stationName = null, arrivedAt = null,
                    ),
                ),
            )
        }
        repo.connect()
        assertEquals(2, repo.state.value.parcels.size)
        assertEquals(2, repo.state.value.pendingSummary?.pendingCount)
    }

    @Test fun splitShipmentIsNotMergedByWaybill() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(
                parcels = listOf(
                    testParcel("a", carrierCode = "ZTO", fullWaybill = "WB001"),
                    testParcel("b", carrierCode = "ZTO", fullWaybill = "WB001", splitShipment = true),
                ),
            )
        }
        repo.connect()
        assertEquals(2, repo.state.value.parcels.size)
        assertEquals(2, repo.state.value.pendingSummary?.pendingCount)
    }

    @Test fun lateOldEventCannotRevertPickedUp() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(parcels = listOf(testParcel("a", status = ParcelStatus.PICKED_UP, eventVersion = 5, code = availableCode("old", now + 9_000))))
        }
        repo.connect()
        assertEquals(ParcelStatus.PICKED_UP, repo.state.value.parcels.single().status)
        assertNull(repo.state.value.parcels.single().code)

        provider.listHandler = { _, _ ->
            ParcelPage(parcels = listOf(testParcel("a", status = ParcelStatus.PENDING, eventVersion = 3, code = availableCode("old", now + 9_000))))
        }
        repo.refresh()
        val parcel = repo.state.value.parcels.single()
        assertEquals(ParcelStatus.PICKED_UP, parcel.status)
        assertNull(parcel.code)
        assertEquals(0, repo.state.value.pendingSummary?.pendingCount)
    }

    @Test fun duplicateDeltaEventsDoNotIncreaseCount() = scenario {
        provider.capabilities = ParcelCapabilities(incremental = true)
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        val event = testParcel("a", eventVersion = 1, updatedAt = 10, code = availableCode("03", now + 9_000))
        provider.listHandler = { _, _ -> ParcelPage(kind = ParcelPageKind.DELTA, parcels = listOf(event)) }
        repo.connect()
        repo.refresh()
        assertEquals(1, repo.state.value.parcels.size)
        assertEquals(1, repo.state.value.pendingSummary?.pendingCount)

        provider.listHandler = { _, _ -> ParcelPage(kind = ParcelPageKind.DELTA, removedIds = listOf("a")) }
        repo.refresh()
        assertTrue(repo.state.value.parcels.isEmpty())
        assertEquals(0, repo.state.value.pendingSummary?.pendingCount)
        assertTrue(repo.state.value.complete)
    }

    @Test fun deltaPickedUpEventUpdatesStatusAndHidesCode() = scenario {
        provider.capabilities = ParcelCapabilities(incremental = true)
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(
                kind = ParcelPageKind.DELTA,
                parcels = listOf(testParcel("a", status = ParcelStatus.PENDING, eventVersion = 1, code = availableCode("03", now + 9_000))),
            )
        }
        repo.connect()
        provider.listHandler = { _, _ ->
            ParcelPage(
                kind = ParcelPageKind.DELTA,
                parcels = listOf(testParcel("a", status = ParcelStatus.PICKED_UP, eventVersion = 2)),
            )
        }
        repo.refresh()
        val parcel = repo.state.value.parcels.single()
        assertEquals(ParcelStatus.PICKED_UP, parcel.status)
        assertNull(parcel.code)
        assertEquals(0, repo.state.value.pendingSummary?.pendingCount)
    }

    @Test fun unknownOrderTriggersSingleRequery() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        var calls = 0
        provider.listHandler = { _, _ ->
            calls++
            when (calls) {
                1 -> ParcelPage(parcels = listOf(testParcel("a", eventVersion = null, updatedAt = 0, stationName = "北区驿站")))
                2 -> ParcelPage(parcels = listOf(testParcel("a", eventVersion = null, updatedAt = 0, stationName = "南区自提柜")))
                else -> ParcelPage(parcels = listOf(testParcel("a", eventVersion = 2, updatedAt = 50, stationName = "南区自提柜")))
            }
        }
        repo.connect()
        assertEquals(1, provider.listCalls.size)
        repo.refresh()
        assertEquals(3, provider.listCalls.size)
        assertEquals("南区自提柜", repo.state.value.parcels.single().stationName)
        assertTrue(repo.state.value.complete)
    }

    @Test fun unknownOrderDoesNotLoopForever() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        var calls = 0
        provider.listHandler = { _, _ ->
            calls++
            if (calls == 1) ParcelPage(parcels = listOf(testParcel("a", eventVersion = null, updatedAt = 0, stationName = "北区驿站")))
            else ParcelPage(parcels = listOf(testParcel("a", eventVersion = null, updatedAt = 0, stationName = "南区自提柜")))
        }
        repo.connect()
        provider.listCalls.clear()
        repo.refresh()
        assertEquals(2, provider.listCalls.size)
        assertEquals("北区驿站", repo.state.value.parcels.single().stationName)
        assertTrue(repo.state.value.complete)
    }

    // ------------------------------------------------------------------ T05 失败、部分失败、限流与空列表

    @Test fun firstPageFailureIsDistinctFromEmptySuccess() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        var fail = true
        provider.listHandler = { _, _ ->
            if (fail) throw ParcelException.Network("网络连接失败")
            ParcelPage()
        }
        repo.connect()
        assertEquals(2, provider.listCalls.size)
        val failed = repo.state.value
        assertEquals("网络连接失败", failed.error)
        assertFalse(failed.complete)
        assertFalse(failed.loadedOnce)
        assertNull(failed.pendingSummary)
        assertFalse(failed.confirmedEmpty)

        fail = false
        repo.refresh()
        val empty = repo.state.value
        assertNull(empty.error)
        assertTrue(empty.complete)
        assertTrue(empty.loadedOnce)
        assertEquals(PendingSummary(0, 0), empty.pendingSummary)
        assertTrue(empty.confirmedEmpty)
        assertTrue(empty.parcels.isEmpty())
    }

    @Test fun secondPageFailureKeepsVerifiedItemsWithoutNewTotal() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, cursor ->
            if (cursor == null) {
                ParcelPage(parcels = listOf(testParcel("p1", code = availableCode("111", now + 9_000))), nextCursor = "p2")
            } else {
                throw ParcelException.Service("第二页失败")
            }
        }
        repo.connect()
        assertEquals(3, provider.listCalls.size)
        val state = repo.state.value
        assertTrue(state.partial)
        assertFalse(state.complete)
        assertFalse(state.loadedOnce)
        assertNull(state.pendingSummary)
        assertNull(state.error)
        assertEquals(1, state.parcels.size)
        assertEquals("111", state.parcels.single().code?.value)
    }

    @Test fun partialRefreshKeepsLastSummaryAndHidesUnconfirmedCodes() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        var partial = false
        val p1 = testParcel("p1", eventVersion = 1, code = availableCode("111", now + 9_000))
        val p2 = testParcel("p2", carrierCode = "YTO", waybillTail = "2", eventVersion = 1, code = availableCode("222", now + 9_000))
        provider.listHandler = { _, cursor ->
            when {
                !partial -> ParcelPage(parcels = listOf(p1, p2), nextCursor = null)
                cursor == null -> ParcelPage(parcels = listOf(p1), nextCursor = "p2")
                else -> throw ParcelException.Network("第二页超时")
            }
        }
        repo.connect()
        val verifiedAt = repo.state.value.lastVerifiedAt
        assertEquals(PendingSummary(2, 1), repo.state.value.pendingSummary)
        assertEquals("111", repo.state.value.parcels.first { it.id == "p1" }.code?.value)
        assertEquals("222", repo.state.value.parcels.first { it.id == "p2" }.code?.value)

        partial = true
        provider.listCalls.clear()
        now += 5_000
        repo.refresh()
        val state = repo.state.value
        assertTrue(state.partial)
        assertFalse(state.complete)
        assertNull(state.error)
        assertEquals(3, provider.listCalls.size)
        assertEquals(verifiedAt, state.lastVerifiedAt)
        assertEquals(PendingSummary(2, 1), state.pendingSummary)
        assertEquals(2, state.parcels.size)
        assertEquals("111", state.parcels.first { it.id == "p1" }.code?.value)
        val hidden = state.parcels.first { it.id == "p2" }
        assertEquals(PickupCodeState.UNCONFIRMED, hidden.code?.state)
        assertNull(hidden.code?.value)
    }

    @Test fun rateLimitHonorsProviderWaitAndRetriesOnce() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        var calls = 0
        provider.listHandler = { _, _ ->
            calls++
            if (calls == 1) throw ParcelException.RateLimited(1500)
            ParcelPage()
        }
        repo.connect()
        assertEquals(listOf(1500L), waits)
        assertEquals(2, provider.listCalls.size)
        assertTrue(repo.state.value.complete)
    }

    @Test fun repeatedRateLimitStopsAfterOneRetry() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ -> throw ParcelException.RateLimited(2500) }
        repo.connect()
        assertEquals(listOf(2500L), waits)
        assertEquals(2, provider.listCalls.size)
        assertEquals("请求过于频繁，请稍后重试", repo.state.value.error)
    }

    @Test fun authFailureRenewsOnceAndRetriesWithNewCredential() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.renewResult = { ParcelRenewResult.Renewed(it.copy(token = "token-2", expiresAt = now + 120_000)) }
        provider.listHandler = { credential, _ ->
            if (credential.token == "token-1") throw ParcelException.Auth()
            ParcelPage(parcels = listOf(testParcel("a", code = availableCode("9", now + 9_000))))
        }
        repo.connect()
        assertEquals(1, provider.renewCalls)
        assertEquals("token-2", store.saved?.credential?.token)
        assertTrue(repo.state.value.complete)
        assertEquals(1, repo.state.value.parcels.size)
    }

    @Test fun renewFailureRequiresReconnectWithoutLooping() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ -> throw ParcelException.Auth() }
        provider.renewResult = { ParcelRenewResult.Revoked }
        repo.connect()
        assertEquals(1, provider.renewCalls)
        assertEquals(1, provider.listCalls.size)
        assertFalse(repo.state.value.connected)
        assertTrue(repo.state.value.notice.orEmpty().contains("撤回"))
        assertNull(store.saved)
        assertTrue(repo.state.value.parcels.isEmpty())
    }

    @Test fun renewNetworkErrorKeepsSessionForRetry() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ -> throw ParcelException.Auth() }
        provider.renewResult = { throw ParcelException.Network("续期网络失败") }
        repo.connect()
        assertEquals(1, provider.renewCalls)
        assertTrue(repo.state.value.connected)
        assertEquals("续期网络失败", repo.state.value.error)
    }

    // ------------------------------------------------------------------ T06 代收、出库、码失效、退到后台

    @Test fun agentCollectionStaysPendingAndAmbiguousSignedNeedsConfirmation() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(
                parcels = listOf(
                    testParcel("p", status = ParcelStatus.PENDING, code = availableCode("01", now + 9_000)),
                    testParcel("c", status = ParcelStatus.NEEDS_CONFIRMATION, carrierCode = "SF", waybillTail = "2", code = null),
                    testParcel("d", status = ParcelStatus.PICKED_UP, carrierCode = "YTO", waybillTail = "3", code = availableCode("xx", now + 9_000)),
                    testParcel("r", status = ParcelStatus.RETURNED, carrierCode = "YD", waybillTail = "4", code = availableCode("yy", now + 9_000)),
                ),
            )
        }
        repo.connect()
        val state = repo.state.value
        assertEquals(PendingSummary(2, 1), state.pendingSummary)
        val pendingIds = state.pendingGroups(now).flatMap { it.items }.map { it.id }.toSet()
        assertEquals(setOf("p", "c"), pendingIds)
        assertEquals("签收待确认", state.parcels.first { it.id == "c" }.status.label)
        assertNull(state.parcels.first { it.id == "d" }.code)
        assertNull(state.parcels.first { it.id == "r" }.code)
        assertEquals("01", state.parcels.first { it.id == "p" }.code?.value)
    }

    @Test fun codeExpiryWithdrawsCodeImmediately() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(parcels = listOf(testParcel("a", code = availableCode("03-12-086", now + 5_000))))
        }
        repo.connect()
        assertEquals("03-12-086", repo.state.value.visibleParcels(now).single().code?.value)
        val expired = repo.state.value.visibleParcels(now + 5_000).single()
        assertEquals(PickupCodeState.EXPIRED, expired.code?.state)
        assertNull(expired.code?.value)
        assertEquals("取件码已失效", expired.codeHint())
    }

    @Test fun backgroundHidesCodesAndForegroundReverifies() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(parcels = listOf(testParcel("a", code = availableCode("03-12-086", now + 9_000))))
        }
        repo.connect()
        val callsAfterConnect = provider.listCalls.size

        repo.onBackground()
        assertFalse(repo.state.value.codesAllowed)
        val hidden = repo.state.value.parcels.single()
        assertEquals(PickupCodeState.UNCONFIRMED, hidden.code?.state)
        assertNull(hidden.code?.value)

        repo.onForeground()
        assertEquals(callsAfterConnect + 1, provider.listCalls.size)
        val shown = repo.state.value.parcels.single()
        assertEquals(PickupCodeState.AVAILABLE, shown.code?.state)
        assertEquals("03-12-086", shown.code?.value)
    }

    @Test fun failedForegroundRefreshKeepsCodesHidden() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(parcels = listOf(testParcel("a", code = availableCode("03-12-086", now + 9_000))))
        }
        repo.connect()
        repo.onBackground()
        provider.listHandler = { _, _ -> throw ParcelException.Network("离线") }
        repo.onForeground()
        val parcel = repo.state.value.parcels.single()
        assertEquals(PickupCodeState.UNCONFIRMED, parcel.code?.state)
        assertNull(parcel.code?.value)
        assertEquals("离线", repo.state.value.error)
    }

    @Test fun refreshWhileInBackgroundNeverRevealsCode() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(parcels = listOf(testParcel("a", code = availableCode("03-12-086", now + 9_000))))
        }
        repo.connect()
        repo.onBackground()
        repo.refresh()
        val parcel = repo.state.value.parcels.single()
        assertEquals(PickupCodeState.UNCONFIRMED, parcel.code?.state)
        assertNull(parcel.code?.value)
        assertTrue(repo.state.value.complete)
    }

    // ------------------------------------------------------------------ T07 换人、换绑、撤权与迟到请求

    @Test fun hostUserChangeClearsMemoryButKeepsIndependentAuthorization() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(parcels = listOf(testParcel("a", code = availableCode("03", now + 9_000))))
        }
        repo.connect()
        assertTrue(repo.state.value.connected)

        val events = mutableListOf<Unit>()
        val collector = scope.launch(Dispatchers.Unconfined) { repo.hostChanges.collect { events += it } }
        repo.onHostUserChanged()
        assertEquals(1, events.size)
        assertFalse(repo.state.value.connected)
        assertTrue(repo.state.value.parcels.isEmpty())
        assertEquals(cred, store.saved?.credential)
        collector.cancel()

        var lockCalls = 0
        repo.open { lockCalls++; true }
        assertEquals(1, lockCalls)
        assertEquals(1, provider.restoreCalls)
        assertTrue(repo.state.value.connected)
        assertEquals("03", repo.state.value.parcels.single().code?.value)
    }

    @Test fun disconnectClearsLocalDataAndReportsUnconfirmedRemoteRevoke() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            ParcelPage(parcels = listOf(testParcel("a", code = availableCode("03", now + 9_000))))
        }
        provider.disconnectResult = { ParcelDisconnectResult.NotConfirmed("本机已解除连接；服务商侧撤销尚未确认，请稍后重试或前往官方渠道解除") }
        repo.connect()
        repo.disconnect()
        assertFalse(repo.state.value.connected)
        assertTrue(repo.state.value.parcels.isEmpty())
        assertNull(store.saved)
        assertEquals(listOf(cred), provider.disconnectCalls)
        val notice = repo.state.value.notice.orEmpty()
        assertTrue(notice.contains("尚未确认"))
        assertFalse(notice.contains("已完全撤权"))
    }

    @Test fun lateConnectResultAfterCancelCannotRestoreSession() = scenario {
        val gate = CompletableDeferred<Unit>()
        provider.connectResult = {
            withContext(NonCancellable) { gate.await() }
            ParcelConnectResult.Connected(cred)
        }
        repo.connect()
        assertEquals(ParcelPhase.CONNECTING, repo.state.value.phase)
        repo.cancelConnect()
        assertEquals(ParcelPhase.DISCONNECTED, repo.state.value.phase)
        gate.complete(Unit)
        yield()
        assertNull(store.saved)
        assertFalse(repo.state.value.connected)
    }

    @Test fun lateRefreshResultAfterDisconnectIsDiscarded() = scenario {
        val gate = CompletableDeferred<Unit>()
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            withContext(NonCancellable) { gate.await() }
            ParcelPage(parcels = listOf(testParcel("a", code = availableCode("03", now + 9_000))))
        }
        repo.connect()
        assertTrue(repo.state.value.refreshing)
        repo.disconnect()
        assertEquals(ParcelPhase.DISCONNECTED, repo.state.value.phase)
        gate.complete(Unit)
        yield()
        assertTrue(repo.state.value.parcels.isEmpty())
        assertFalse(repo.state.value.connected)
        assertNull(store.saved)
    }

    @Test fun lateRestoreCallbackAfterHostChangeIsDiscarded() = scenario {
        val gate = CompletableDeferred<Unit>()
        store.saved = StoredParcelSession(cred, deviceLock = false)
        provider.restoreResult = {
            withContext(NonCancellable) { gate.await() }
            ParcelRestoreResult.Active(it)
        }
        provider.listHandler = { _, _ -> ParcelPage(parcels = listOf(testParcel("a"))) }
        val opening = scope.launch { repo.open { true } }
        yield()
        assertEquals(ParcelPhase.CONNECTING, repo.state.value.phase)
        repo.onHostUserChanged()
        gate.complete(Unit)
        yield()
        opening.join()
        assertFalse(repo.state.value.connected)
        assertTrue(repo.state.value.parcels.isEmpty())
        assertNull(provider.listCalls.firstOrNull())
    }

    @Test fun concurrentRefreshJoinsSingleRequest() = scenario {
        val gate = CompletableDeferred<Unit>()
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ ->
            withContext(NonCancellable) { gate.await() }
            ParcelPage(parcels = listOf(testParcel("a")))
        }
        repo.connect()
        repo.refresh()
        repo.refresh()
        repo.onForeground()
        assertEquals(1, provider.listCalls.size)
        gate.complete(Unit)
        yield()
        assertTrue(repo.state.value.complete)
        assertEquals(1, repo.state.value.parcels.size)
    }

    @Test fun explicitMissingCodeNeverInheritsOldSnapshotCode() = scenario {
        provider.capabilities = ParcelCapabilities()
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        var value: PickupCode? = availableCode("001", now + 9_000)
        provider.listHandler = { _, _ -> ParcelPage(parcels = listOf(testParcel("a", code = value))) }
        repo.connect()
        assertEquals("001", repo.state.value.parcels.single().code?.value)
        value = null
        repo.refresh()
        assertNull(repo.state.value.parcels.single().code)
    }

    @Test fun incompleteSourceCannotReplaceSnapshotOrReportEmpty() = scenario {
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ -> ParcelPage(parcels = listOf(
            testParcel("a", code = availableCode("001", now + 9_000)),
            testParcel("b", code = availableCode("002", now + 9_000)),
        )) }
        repo.connect()
        provider.listHandler = { _, _ -> ParcelPage(complete = false, parcels = emptyList()) }
        repo.refresh()
        assertTrue(repo.state.value.partial)
        assertFalse(repo.state.value.complete)
        assertFalse(repo.state.value.confirmedEmpty)
        assertEquals(2, repo.state.value.parcels.size)
        assertTrue(repo.state.value.parcels.all { it.code?.value == null })
    }

    @Test fun separateSourcesDoNotShareSessionsOrFailures() = scenario {
        val otherStore = FakeParcelStore()
        val other = FakeParcelProvider().apply {
            connectResult = { ParcelConnectResult.Connected(cred.copy(authId = "other")) }
            listHandler = { _, _ -> throw ParcelException.Network() }
        }
        val otherRepo = ParcelRepository(scope, other, otherStore, clock = { now })
        provider.connectResult = { ParcelConnectResult.Connected(cred) }
        provider.listHandler = { _, _ -> ParcelPage(parcels = listOf(testParcel("a", code = availableCode("001")))) }
        repo.connect()
        otherRepo.connect()
        assertTrue(repo.state.value.complete)
        assertNotNull(otherRepo.state.value.error)
        otherRepo.disconnect()
        assertNull(otherStore.saved)
        assertEquals(cred, store.saved?.credential)
        assertEquals("001", repo.state.value.parcels.single().code?.value)
    }
}
