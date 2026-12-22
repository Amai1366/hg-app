package com.hebeu.jw.parcel

/** 快递模块单测共用的可控数据源、内存存储和虚构包裹构造器。 */
internal class FakeParcelProvider : ParcelProvider {
    override val displayName: String = "测试快递"
    override val isDemo: Boolean = false
    override var capabilities: ParcelCapabilities = ParcelCapabilities(canQueryPickup = true, canOfficialView = true, canRenew = true)
    override var officialManageUrl: String? = null

    var connectResult: suspend () -> ParcelConnectResult = { ParcelConnectResult.Cancelled }
    var restoreResult: suspend (ParcelCredential) -> ParcelRestoreResult = { ParcelRestoreResult.Active(it) }
    var listHandler: suspend (ParcelCredential, String?) -> ParcelPage = { _, _ -> ParcelPage() }
    var pickupHandler: suspend (ParcelCredential, String) -> PickupCode = { _, _ -> PickupCode(PickupCodeState.FAILED) }
    var renewResult: suspend (ParcelCredential) -> ParcelRenewResult = { ParcelRenewResult.Unsupported }
    var disconnectResult: suspend (ParcelCredential) -> ParcelDisconnectResult = { ParcelDisconnectResult.Revoked }

    var connectCalls = 0
    var restoreCalls = 0
    val listCalls = mutableListOf<String?>()
    val pickupCalls = mutableListOf<String>()
    var renewCalls = 0
    val disconnectCalls = mutableListOf<ParcelCredential>()

    override suspend fun connect(): ParcelConnectResult {
        connectCalls++
        return connectResult()
    }

    override suspend fun restore(credential: ParcelCredential): ParcelRestoreResult {
        restoreCalls++
        return restoreResult(credential)
    }

    override suspend fun listParcels(credential: ParcelCredential, cursor: String?): ParcelPage {
        listCalls += cursor
        return listHandler(credential, cursor)
    }

    override suspend fun getPickup(credential: ParcelCredential, parcelId: String): PickupCode {
        pickupCalls += parcelId
        return pickupHandler(credential, parcelId)
    }

    override suspend fun renew(credential: ParcelCredential): ParcelRenewResult {
        renewCalls++
        return renewResult(credential)
    }

    override suspend fun disconnect(credential: ParcelCredential): ParcelDisconnectResult {
        disconnectCalls += credential
        return disconnectResult(credential)
    }
}

internal class FakeParcelStore(var saved: StoredParcelSession? = null) : ParcelSessionStore {
    var saves = 0
    var clears = 0
    var saveResult = true

    override suspend fun load(): StoredParcelSession? = saved

    override suspend fun save(credential: ParcelCredential, deviceLock: Boolean): Boolean {
        saves++
        if (!saveResult) return false
        saved = StoredParcelSession(credential, deviceLock)
        return true
    }

    override suspend fun clear() {
        clears++
        saved = null
    }
}

internal fun testParcel(
    id: String,
    status: ParcelStatus = ParcelStatus.PENDING,
    source: String = "test",
    carrierCode: String = "ZTO",
    carrier: String = "中通快递",
    waybillTail: String = "0001",
    stationId: String? = "north",
    stationName: String? = "北区驿站",
    arrivedAt: Long? = 1_000L,
    updatedAt: Long = 1_000L,
    eventVersion: Long? = 1L,
    code: PickupCode? = null,
    officialUrl: String? = null,
    fullWaybill: String? = null,
    splitShipment: Boolean = false,
): Parcel = Parcel(
    id = id,
    source = source,
    carrierCode = carrierCode,
    carrier = carrier,
    waybillTail = waybillTail,
    status = status,
    stationId = stationId,
    stationName = stationName,
    arrivedAt = arrivedAt,
    updatedAt = updatedAt,
    eventVersion = eventVersion,
    code = code,
    officialUrl = officialUrl,
    fullWaybill = fullWaybill,
    splitShipment = splitShipment,
)

internal fun availableCode(value: String, expiresAt: Long? = null): PickupCode =
    PickupCode(PickupCodeState.AVAILABLE, value, expiresAt)
