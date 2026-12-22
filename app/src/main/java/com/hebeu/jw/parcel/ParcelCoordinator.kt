package com.hebeu.jw.parcel

import java.util.Locale

/** 保留每个来源的原始 ID，便于定位记录和处理来源退出。 */
data class ParcelReference(val sourceId: String, val parcel: Parcel)

data class ParcelCluster(val members: List<ParcelReference>, val display: Parcel) {
    val key: String get() = members.joinToString("|") { "${it.sourceId}:${it.parcel.id}" }
}

/**
 * 仅合并跨来源的明确同件。某来源同一运单出现多条记录时保留各件，
 * 不对不同平台的事件版本排序，状态或码冲突时隐藏码。
 */
fun groupParcelSources(sources: Map<String, List<Parcel>>): List<ParcelCluster> {
    val refs = sources.flatMap { (source, parcels) -> parcels.map { ParcelReference(source, it) } }
    val grouped = refs.groupBy { ref ->
        val p = ref.parcel
        if (p.splitShipment || p.carrierCode.isBlank() || p.fullWaybill.isNullOrBlank()) null
        else p.carrierCode.lowercase(Locale.ROOT) to p.fullWaybill
    }
    val result = mutableListOf<ParcelCluster>()
    for ((shipment, members) in grouped) {
        if (members.size == 1) {
            result += ParcelCluster(members, members.single().parcel)
            continue
        }
        val ambiguous = members.groupBy { it.sourceId }.values.any { it.size > 1 }
        if (shipment == null || ambiguous) {
            members.forEach { result += ParcelCluster(listOf(it), it.parcel) }
            continue
        }
        val terminal = members.firstOrNull {
            it.parcel.status == ParcelStatus.PICKED_UP || it.parcel.status == ParcelStatus.RETURNED
        }
        val first = terminal?.parcel ?: members.firstOrNull {
            it.parcel.code?.state == PickupCodeState.AVAILABLE
        }?.parcel ?: members.first().parcel
        val sameStatus = members.all { it.parcel.status == first.status }
        val codes = members.mapNotNull { it.parcel.code?.takeIf { c -> c.state == PickupCodeState.AVAILABLE }?.value }.distinct()
        val stations = members.mapNotNull { it.parcel.stationName?.trim()?.takeIf(String::isNotEmpty) }.distinct()
        val safeCode = if (sameStatus && first.status == ParcelStatus.PENDING && codes.size == 1 &&
            members.all { it.parcel.code?.state == PickupCodeState.AVAILABLE } && stations.size <= 1)
            members.mapNotNull { it.parcel.code?.takeIf { c -> c.state == PickupCodeState.AVAILABLE } }
                .minByOrNull { it.expiresAt ?: Long.MAX_VALUE }
        else null
        result += ParcelCluster(members, first.copy(code = safeCode))
    }
    return result
}
