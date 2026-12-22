package com.hebeu.jw.parcel

import kotlinx.serialization.Serializable

/**
 * 规范化的包裹状态。服务商返回的原始字段在适配器里映射到这里，页面只认这一套。
 *
 * - [PENDING] 包含驿站代收：代收仍视为待取，只有明确的本人取走或出库才算已取。
 * - [NEEDS_CONFIRMATION] 用于语义不明的「签收」，不直接算已取。
 */
enum class ParcelStatus(val label: String) {
    IN_TRANSIT("在途"),
    PENDING("待取"),
    PICKED_UP("已取"),
    RETURNED("已退回"),
    UNKNOWN("状态未知"),
    NEEDS_CONFIRMATION("签收待确认"),
}

/** 取件码的可见状态。只有 [AVAILABLE] 允许携带明文码值。 */
enum class PickupCodeState {
    /** 可用，[PickupCode.value] 为原始字符串（保留前导零、字母和分隔符）。 */
    AVAILABLE,

    /** 尚未生成。 */
    NOT_GENERATED,

    /** 平台仅允许在官方入口查看，本应用不展示码值。 */
    OFFICIAL_ONLY,

    /** 已失效。 */
    EXPIRED,

    /** 临时失败，可在下次刷新时重试。 */
    FAILED,

    /** 本次前台未重新确认（或页面退到后台），暂不显示。 */
    UNCONFIRMED,
}

/**
 * 取件码。码值始终用字符串保存，不转数字，前导零、字母和分隔符原样保留。
 * 无明确有效期时 [expiresAt] 为 null，只在本次前台核验后展示。
 */
data class PickupCode(
    val state: PickupCodeState,
    val value: String? = null,
    val expiresAt: Long? = null,
) {
    init {
        require(state == PickupCodeState.AVAILABLE || value == null) {
            "只有 AVAILABLE 状态可以携带取件码"
        }
        require(state != PickupCodeState.AVAILABLE || !value.isNullOrBlank()) {
            "AVAILABLE 状态必须有取件码"
        }
    }
}

/**
 * 授权范围内的一条包裹记录。
 *
 * [fullWaybill] 只在服务商接口确实返回时保存，用于跨来源核对是否同一件包裹；
 * 页面、日志和测试断言都不应输出完整运单号。
 */
data class Parcel(
    val id: String,
    val source: String,
    val carrierCode: String,
    val carrier: String,
    val waybillTail: String,
    val status: ParcelStatus,
    val stationId: String? = null,
    val stationName: String? = null,
    val arrivedAt: Long? = null,
    val updatedAt: Long = 0L,
    val eventVersion: Long? = null,
    val code: PickupCode? = null,
    /** 经服务商核验的官方查看入口；仅当服务能力允许时才展示「去官方查看」。 */
    val officialUrl: String? = null,
    val fullWaybill: String? = null,
    /** 属于拆件包裹时禁止按运单合并。 */
    val splitShipment: Boolean = false,
) {
    val isPending: Boolean get() = status == ParcelStatus.PENDING || status == ParcelStatus.NEEDS_CONFIRMATION
}

/** 服务商在正式文档里确认的能力。首版据此决定是否补查、是否展示官方入口。 */
data class ParcelCapabilities(
    /** 数据源给出的是增量事件（true）还是完整列表快照（false）。 */
    val incremental: Boolean = false,
    /** 是否支持列表缺码时按件补查。 */
    val canQueryPickup: Boolean = false,
    /** 是否提供经核验的官方查看入口。 */
    val canOfficialView: Boolean = false,
    /** 是否支持按官方流程续期。 */
    val canRenew: Boolean = false,
)

/** 恢复授权必需的凭据，只加密保存在独立的快递存储里。 */
@Serializable
data class ParcelCredential(
    val authId: String,
    val token: String,
    val expiresAt: Long,
    val refreshToken: String? = null,
)

enum class ParcelPageKind { SNAPSHOT, DELTA }

/**
 * `listParcels` 返回的一页。
 *
 * - [ParcelPageKind.SNAPSHOT]：完整列表的一页，全部页成功后才替换旧列表。
 * - [ParcelPageKind.DELTA]：增量事件，只按明确的变化（[parcels]）或删除（[removedIds]）更新。
 */
data class ParcelPage(
    val kind: ParcelPageKind = ParcelPageKind.SNAPSHOT,
    val parcels: List<Parcel> = emptyList(),
    val removedIds: List<String> = emptyList(),
    val nextCursor: String? = null,
    val dataTime: Long = 0L,
    /** 来源无法确认本页覆盖完整时必须为 false。 */
    val complete: Boolean = true,
)
