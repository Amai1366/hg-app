package com.hebeu.jw.parcel

/** 一个取件点下的待取件分组；组内新到件在前。 */
data class ParcelGroup(
    val key: String,
    val title: String,
    val items: List<Parcel>,
)

internal fun Parcel.stationKey(): String {
    val id = stationId?.trim().orEmpty()
    if (id.isNotEmpty()) return "id:$id"
    val name = stationName?.trim().orEmpty()
    if (name.isNotEmpty()) return "name:$name"
    return UNKNOWN_STATION_KEY
}

internal fun Parcel.stationTitle(): String =
    stationName?.trim()?.takeIf { it.isNotEmpty() } ?: UNKNOWN_STATION_TITLE

/**
 * 按当前轮次和前后台状态处理一条记录的取件码。
 * 已取、退回或其它非待取状态不再亮码；本轮未确认或页面在后台时把可用码降为未确认并抹掉明文。
 */
internal fun Parcel.maskedForDisplay(confirmed: Boolean, codesAllowed: Boolean): Parcel {
    val c = code ?: return this
    if (status != ParcelStatus.PENDING) return copy(code = null)
    if (c.state != PickupCodeState.AVAILABLE) return this
    if (!codesAllowed || !confirmed) {
        return copy(code = c.copy(state = PickupCodeState.UNCONFIRMED, value = null))
    }
    return this
}

/** 取件码缺失或不可见时的说明；可用码返回 null。 */
fun Parcel.codeHint(): String? = when (code?.state) {
    null -> "平台暂未提供取件码"
    PickupCodeState.AVAILABLE -> null
    PickupCodeState.NOT_GENERATED -> "取件码尚未生成"
    PickupCodeState.OFFICIAL_ONLY -> "平台暂未提供取件码"
    PickupCodeState.EXPIRED -> "取件码已失效"
    PickupCodeState.FAILED -> "取件码暂时无法获取"
    PickupCodeState.UNCONFIRMED -> "取件码未重新确认"
}

/** 渲染时按当前时间再判断一次码是否到期；到期后立即撤下明文。 */
fun ParcelState.visibleParcels(now: Long): List<Parcel> {
    if (!codesAllowed) {
        return parcels.map { it.maskedForDisplay(confirmed = false, codesAllowed = false) }
    }
    return parcels.map { parcel ->
        val c = parcel.code ?: return@map parcel
        if (c.state == PickupCodeState.AVAILABLE && c.expiresAt != null && c.expiresAt <= now) {
            parcel.copy(code = c.copy(state = PickupCodeState.EXPIRED, value = null))
        } else parcel
    }
}

private fun newArrivalFirst(a: Parcel, b: Parcel): Int {
    val byArrival = (b.arrivedAt ?: Long.MIN_VALUE).compareTo(a.arrivedAt ?: Long.MIN_VALUE)
    if (byArrival != 0) return byArrival
    val byUpdate = b.updatedAt.compareTo(a.updatedAt)
    if (byUpdate != 0) return byUpdate
    return a.id.compareTo(b.id)
}

/** 待取件按取件点分组；地点缺失归入「取件点待确认」。 */
fun ParcelState.pendingGroups(now: Long): List<ParcelGroup> {
    val pending = visibleParcels(now).filter { it.isPending }
    if (pending.isEmpty()) return emptyList()
    val grouped = LinkedHashMap<String, MutableList<Parcel>>()
    for (parcel in pending) grouped.getOrPut(parcel.stationKey()) { mutableListOf() }.add(parcel)
    return grouped.map { (key, items) ->
        val sorted = items.sortedWith(::newArrivalFirst)
        ParcelGroup(key, sorted.first().stationTitle(), sorted)
    }.sortedWith(
        compareByDescending<ParcelGroup> { group -> group.items.maxOfOrNull { it.arrivedAt ?: Long.MIN_VALUE } ?: Long.MIN_VALUE }
            .thenBy { it.title },
    )
}

/** 只有存在在途数据时才展示在途区。 */
fun ParcelState.inTransitParcels(now: Long): List<Parcel> =
    visibleParcels(now).filter { it.status == ParcelStatus.IN_TRANSIT }
        .sortedWith(compareByDescending<Parcel> { it.updatedAt }.thenBy { it.id })

/** 已取、退回和状态未知的包裹：只作历史展示，不再亮码。 */
fun ParcelState.historyParcels(now: Long): List<Parcel> =
    visibleParcels(now).filter {
        it.status == ParcelStatus.PICKED_UP || it.status == ParcelStatus.RETURNED || it.status == ParcelStatus.UNKNOWN
    }.sortedWith(compareByDescending<Parcel> { it.updatedAt }.thenBy { it.id })

fun summarizePending(parcels: List<Parcel>): PendingSummary {
    val pending = parcels.filter { it.isPending }
    return PendingSummary(pending.size, pending.map { it.stationKey() }.toSet().size)
}

// ------------------------------------------------------------------ 去重与合并

internal enum class ParcelOrder { INCOMING_NEWER, EXISTING_NEWER, SAME, UNKNOWN }

internal data class ParcelMerge(val parcel: Parcel, val unknownOrder: Boolean = false)

/**
 * 按服务商事件版本或业务时间判断先后。
 * 缺少可靠顺序（迟到事件没有版本 / 时间，或两边各有一种不可比的顺序信息）时返回
 * [ParcelOrder.UNKNOWN]，由仓库重新查询而不是猜测。
 */
internal fun compareParcelOrder(existing: Parcel, incoming: Parcel): ParcelOrder {
    val aVersion = existing.eventVersion
    val bVersion = incoming.eventVersion
    if (aVersion != null && bVersion != null) {
        return when {
            bVersion > aVersion -> ParcelOrder.INCOMING_NEWER
            bVersion < aVersion -> ParcelOrder.EXISTING_NEWER
            else -> ParcelOrder.SAME
        }
    }
    val aTime = existing.updatedAt
    val bTime = incoming.updatedAt
    if (aVersion == null && bVersion == null) {
        if (aTime > 0 && bTime > 0) {
            return when {
                bTime > aTime -> ParcelOrder.INCOMING_NEWER
                bTime < aTime -> ParcelOrder.EXISTING_NEWER
                else -> ParcelOrder.SAME
            }
        }
        if (aTime <= 0 && bTime <= 0) {
            return if (existing == incoming) ParcelOrder.SAME else ParcelOrder.UNKNOWN
        }
        // 旧记录没有顺序信息，新数据带业务时间：以新数据为准
        return if (aTime <= 0) ParcelOrder.INCOMING_NEWER else ParcelOrder.UNKNOWN
    }
    // 一边带版本号，另一边只有时间或什么都没有：版本号更可靠，缺版本的一侧无法判断先后
    if (aVersion == null && bVersion != null && aTime <= 0) return ParcelOrder.INCOMING_NEWER
    return ParcelOrder.UNKNOWN
}

internal fun mergeParcels(existing: Parcel, incoming: Parcel): ParcelMerge {
    val order = compareParcelOrder(existing, incoming)
    val terminal = setOf(ParcelStatus.PICKED_UP, ParcelStatus.RETURNED)
    if (order == ParcelOrder.SAME || order == ParcelOrder.UNKNOWN) {
        if (existing.status in terminal && incoming.status !in terminal) {
            return ParcelMerge(existing.copy(code = null), order == ParcelOrder.UNKNOWN)
        }
        if (incoming.status in terminal) {
            return ParcelMerge(fillGaps(incoming, existing).copy(code = null), order == ParcelOrder.UNKNOWN)
        }
    }
    return when (order) {
        ParcelOrder.INCOMING_NEWER, ParcelOrder.SAME -> ParcelMerge(fillGaps(incoming, existing))
        ParcelOrder.EXISTING_NEWER -> ParcelMerge(existing)
        ParcelOrder.UNKNOWN -> ParcelMerge(existing.copy(code = null), unknownOrder = true)
    }
}

private fun fillGaps(primary: Parcel, secondary: Parcel): Parcel = primary.copy(
    stationId = primary.stationId ?: secondary.stationId,
    stationName = primary.stationName ?: secondary.stationName,
    arrivedAt = primary.arrivedAt ?: secondary.arrivedAt,
    // 缺码可能表示平台已撤码，不能从旧快照补回明文。
    code = primary.code,
    officialUrl = primary.officialUrl ?: secondary.officialUrl,
    fullWaybill = primary.fullWaybill ?: secondary.fullWaybill,
    eventVersion = primary.eventVersion ?: secondary.eventVersion,
    updatedAt = maxOf(primary.updatedAt, secondary.updatedAt),
)

/**
 * 跨来源认定为同一件的条件：明确对应同一承运商和完整运单，且双方都不是拆件。
 * 尾号、货架码或站名相同均不足以认定同件。
 */
internal fun sameShipment(a: Parcel, b: Parcel): Boolean {
    if (a.splitShipment || b.splitShipment) return false
    if (a.carrierCode.isBlank() || b.carrierCode.isBlank()) return false
    if (!a.carrierCode.equals(b.carrierCode, ignoreCase = true)) return false
    val waybill = a.fullWaybill?.takeIf { it.isNotBlank() } ?: return false
    return waybill == b.fullWaybill
}
