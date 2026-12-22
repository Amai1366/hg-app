package com.hebeu.jw.parcel

const val DEFAULT_PARCEL_PROVIDER = "微快递"
const val UNKNOWN_STATION_KEY = "station:unknown"
const val UNKNOWN_STATION_TITLE = "取件点待确认"

enum class ParcelPhase { DISCONNECTED, CONNECTING, CONNECTED }

/** 待取汇总。只有本次完整查询成功（或上一次完整成功）后才对外提供总数。 */
data class PendingSummary(val pendingCount: Int, val stationCount: Int) {
    val text: String get() = "待取 $pendingCount 件 · $stationCount 个取件点"
}

/**
 * 快递页面状态。
 *
 * [parcels] 已经过可见性处理：未在本轮重新确认的码、页面在后台时的码、已取 / 退回件的码
 * 都不会出现在这里；按时间到期则由 [visibleParcels] 在渲染时再判断一次。
 */
data class ParcelState(
    val sourceId: String = "legacy",
    val phase: ParcelPhase = ParcelPhase.DISCONNECTED,
    val providerName: String = DEFAULT_PARCEL_PROVIDER,
    val demo: Boolean = false,
    val capabilities: ParcelCapabilities = ParcelCapabilities(),
    val refreshing: Boolean = false,
    /** 本次连接内是否完成过一次完整成功查询。 */
    val loadedOnce: Boolean = false,
    /** 最近一次刷新是否全部页成功。 */
    val complete: Boolean = false,
    /** 最近一次刷新部分页失败：保留已核对项，不报新的总数。 */
    val partial: Boolean = false,
    /** 最近一次刷新整体失败的原因。 */
    val error: String? = null,
    /** 授权到期，需要重新连接。 */
    val expired: Boolean = false,
    /** 一次性提示：授权被撤回、设备锁未通过、解除未确认等。 */
    val notice: String? = null,
    val parcels: List<Parcel> = emptyList(),
    val lastVerifiedAt: Long? = null,
    val pendingSummary: PendingSummary? = null,
    /** 页面在前台且授权有效时才允许亮码。 */
    val codesAllowed: Boolean = true,
    val round: Long = 0L,
    val deviceLocked: Boolean = false,
    val officialManageUrl: String? = null,
) {
    val connected: Boolean get() = phase == ParcelPhase.CONNECTED

    /** 本次完整查询成功且确实没有待取件。 */
    val confirmedEmpty: Boolean
        get() = connected && complete && loadedOnce && pendingSummary?.pendingCount == 0 && parcels.none { it.isPending }
}
