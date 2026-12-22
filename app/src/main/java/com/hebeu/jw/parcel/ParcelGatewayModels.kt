package com.hebeu.jw.parcel

import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Never advertise a sample/local upstream as a connected consumer service. */
internal fun isPlaceholderParcelHost(host: String): Boolean {
    val name = host.trimEnd('.').lowercase(java.util.Locale.ROOT)
    return listOf("example.com", "example.org", "example.net", "example", "invalid", "test", "localhost").any {
        name == it || name.endsWith(".$it")
    }
}

/** 获授权网关的公开配置。客户端配置中不得包含服务端密钥。 */
@Serializable
internal data class ParcelGatewayConfig(
    val id: String,
    val name: String,
    val origin: String,
    val clientId: String,
)

@Serializable
internal data class GatewayPage(
    val source: String,
    val complete: Boolean,
    val parcels: List<GatewayParcel>,
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
internal data class GatewayParcel(
    val id: String? = null,
    @SerialName("carrier_code") val carrierCode: String = "",
    val carrier: String = "",
    val waybill: String? = null,
    @SerialName("split_shipment") val split: Boolean = false,
    @SerialName("station_id") val stationId: String? = null,
    @SerialName("station_name") val stationName: String? = null,
    val status: String,
    @SerialName("arrived_at") val arrivedAt: Long? = null,
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("event_version") val eventVersion: Long? = null,
    @SerialName("pickup_code") val pickupCode: GatewayCode? = null,
)

@Serializable
internal data class GatewayCode(
    val kind: String,
    val state: String,
    val value: String? = null,
    @SerialName("expires_at") val expiresAt: Long? = null,
)

/** 只接受明确标记为单件码的结构化值，无来源 ID 时不推断跨轮身份。 */
internal fun GatewayParcel.toParcel(source: String): Parcel {
    val mappedStatus = ParcelStatus.entries.firstOrNull { it.name == status } ?: ParcelStatus.UNKNOWN
    val raw = pickupCode
    val code = if (mappedStatus != ParcelStatus.PENDING || raw == null) null else when (raw.state) {
        "AVAILABLE" -> raw.value?.takeIf {
            raw.kind == "single" && it.length in 1..32 &&
                it.matches(Regex("[A-Za-z0-9][A-Za-z0-9 -]*")) && it.any(Char::isDigit)
        }?.let { PickupCode(PickupCodeState.AVAILABLE, it, raw.expiresAt) }
            ?: PickupCode(PickupCodeState.OFFICIAL_ONLY)
        "NOT_GENERATED" -> PickupCode(PickupCodeState.NOT_GENERATED)
        "EXPIRED" -> PickupCode(PickupCodeState.EXPIRED)
        else -> PickupCode(PickupCodeState.OFFICIAL_ONLY)
    }
    return Parcel(
        id = id?.trim()?.takeIf { it.isNotEmpty() } ?: "temporary-${UUID.randomUUID()}",
        source = source,
        carrierCode = carrierCode.trim(),
        carrier = carrier.trim().ifEmpty { "承运商待确认" },
        waybillTail = waybill?.takeIf { it.isNotBlank() }?.takeLast(4).orEmpty(),
        status = mappedStatus,
        stationId = stationId?.takeIf { it.isNotBlank() },
        stationName = stationName?.takeIf { it.isNotBlank() },
        arrivedAt = arrivedAt,
        updatedAt = updatedAt,
        eventVersion = eventVersion,
        code = code,
        fullWaybill = waybill?.takeIf { it.isNotBlank() },
        splitShipment = split,
    )
}
