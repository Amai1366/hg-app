package com.hebeu.jw.parcel

import android.content.Context
import kotlinx.coroutines.delay

private const val HOUR_MS = 60L * 60 * 1000
private const val DAY_MS = 24 * HOUR_MS

@Suppress("UNUSED_PARAMETER")
internal fun parcelProviders(context: Context): List<ParcelProvider> = listOf(DemoParcelProvider())

/**
 * 离线演示数据源：固定三件虚构包裹（两处取件点、一件只有官方入口），不访问网络，不读取任何系统数据。
 * 编号、尾号、取件码和站点均为虚构样例，不代表任何真实包裹。
 */
internal class DemoParcelProvider(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val connectDelayMs: Long = 350L,
) : ParcelProvider {
    override val displayName: String = "微快递"
    override val isDemo: Boolean = true
    override val capabilities = ParcelCapabilities(
        incremental = false,
        canQueryPickup = true,
        canOfficialView = true,
        canRenew = true,
    )

    override suspend fun connect(): ParcelConnectResult {
        if (connectDelayMs > 0) delay(connectDelayMs)
        return ParcelConnectResult.Connected(credential())
    }

    override suspend fun restore(credential: ParcelCredential): ParcelRestoreResult = when {
        credential.authId != AUTH_ID || credential.token != TOKEN -> ParcelRestoreResult.Revoked
        clock() >= credential.expiresAt -> ParcelRestoreResult.Expired
        else -> ParcelRestoreResult.Active(credential)
    }

    override suspend fun listParcels(credential: ParcelCredential, cursor: String?): ParcelPage =
        if (cursor != null) ParcelPage(nextCursor = null, dataTime = clock())
        else ParcelPage(kind = ParcelPageKind.SNAPSHOT, parcels = samples(), nextCursor = null, dataTime = clock())

    override suspend fun getPickup(credential: ParcelCredential, parcelId: String): PickupCode =
        samples().firstOrNull { it.id == parcelId }?.code ?: PickupCode(PickupCodeState.NOT_GENERATED)

    override suspend fun renew(credential: ParcelCredential): ParcelRenewResult =
        ParcelRenewResult.Renewed(credential.copy(expiresAt = maxOf(credential.expiresAt, clock()) + 30 * DAY_MS))

    override suspend fun disconnect(credential: ParcelCredential): ParcelDisconnectResult =
        ParcelDisconnectResult.Revoked

    private fun credential() = ParcelCredential(AUTH_ID, TOKEN, clock() + 30 * DAY_MS)

    private fun samples(): List<Parcel> {
        val now = clock()
        val codeExpiry = now + 2 * DAY_MS
        return listOf(
            Parcel(
                id = "demo-north-1",
                source = "demo",
                carrierCode = "ZTO",
                carrier = "中通快递",
                waybillTail = "4821",
                status = ParcelStatus.PENDING,
                stationId = "demo-north",
                stationName = "北区驿站",
                arrivedAt = now - 26 * HOUR_MS,
                updatedAt = now - 20 * HOUR_MS,
                eventVersion = 1,
                code = PickupCode(PickupCodeState.AVAILABLE, "03-12-086", codeExpiry),
                fullWaybill = "DEMO000000004821",
            ),
            Parcel(
                id = "demo-north-2",
                source = "demo",
                carrierCode = "YTO",
                carrier = "圆通速递",
                waybillTail = "7735",
                status = ParcelStatus.PENDING,
                stationId = "demo-north",
                stationName = "北区驿站",
                arrivedAt = now - 3 * HOUR_MS,
                updatedAt = now - 2 * HOUR_MS,
                eventVersion = 2,
                code = PickupCode(PickupCodeState.AVAILABLE, "A-02-005", codeExpiry),
                fullWaybill = "DEMO000000007735",
            ),
            Parcel(
                id = "demo-south-1",
                source = "demo",
                carrierCode = "SF",
                carrier = "顺丰速运",
                waybillTail = "9012",
                status = ParcelStatus.PENDING,
                stationId = "demo-south",
                stationName = "南区自提柜",
                arrivedAt = now - 1 * HOUR_MS,
                updatedAt = now - 1 * HOUR_MS,
                eventVersion = 3,
                code = PickupCode(PickupCodeState.OFFICIAL_ONLY),
                officialUrl = "https://demo.invalid/parcel/demo-south-1",
                fullWaybill = "DEMO000000009012",
            ),
        )
    }

    companion object {
        private const val AUTH_ID = "demo-auth"
        private const val TOKEN = "demo-token"
    }
}
