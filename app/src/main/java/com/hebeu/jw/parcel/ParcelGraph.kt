package com.hebeu.jw.parcel

import android.content.Context
import com.hebeu.jw.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** 每个来源独立维护授权、请求轮次和加密存储。 */
class ParcelGraph(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val inbox by lazy { ParcelInbox(appContext) }
    val isDemo: Boolean get() = BuildConfig.BUILD_TYPE == "demo"

    private val providers by lazy {
        parcelProviders(appContext).also { list ->
            require(list.map { it.sourceId }.distinct().size == list.size)
        }
    }
    val repositories: Map<String, ParcelRepository> by lazy {
        providers.associate { provider ->
            provider.sourceId to ParcelRepository(
                scope, provider, EncryptedParcelSessionStore(appContext, provider.sessionNamespace),
            )
        }
    }
    private val _hostChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val hostChanges = _hostChanges.asSharedFlow()

    /** 教务身份变化时清除快递内存展示，保留独立授权供设备锁再次验证。 */
    suspend fun onHostUserChanged() {
        kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
            repositories.values.forEach { it.onHostUserChanged() }
        }
        if (!isDemo) inbox.clear(disable = true)
        _hostChanges.emit(Unit)
    }

    /** 今日 / 校园页摘要：只给件数与站点数，不暴露取件码、房号或尾号。 */
    suspend fun localSummary(): ParcelSummary {
        if (isDemo) return demoSummary()
        val now = System.currentTimeMillis()
        val local = inbox.readResult()
        val entries = local.orEmpty().filter { it.at + RETENTION > now }
        val stations = entries.map { it.station.trim().ifEmpty { "取件点待确认" } }.distinct()
        return ParcelSummary(entries.size, stations.size, stations, localKnown = local != null,
            platformText = platformSummaryLabel(repositories.values.map { it.state.value }))
    }

    /** 演示版从已连接的数据源状态汇总，未连接时为空。 */
    fun demoSummary(): ParcelSummary {
        val pending = repositories.values.flatMap { it.state.value.parcels }.filter { it.isPending }
        val stations = pending.map { it.stationName?.trim().orEmpty().ifEmpty { "取件点待确认" } }.distinct()
        return ParcelSummary(pending.size, stations.size, stations, localKnown = true, platformText = "演示包裹 · 非真实数据")
    }
}

/** Keep verified platform counts separate: an imported local code may refer to the very same parcel. */
internal fun platformSummaryLabel(states: List<ParcelState>): String = when {
    states.isEmpty() -> "平台列表未接入"
    states.none { it.connected } -> "平台未连接 · 待取数未知"
    states.any { !it.connected || !it.complete || it.refreshing || it.partial || it.error != null || it.lastVerifiedAt == null } ->
        "平台待取数未完整核对"
    else -> {
        val parcels = groupParcelSources(states.associate { it.sourceId to it.parcels })
        "平台上次核对待取 ${parcels.count { it.display.isPending }} 件"
    }
}
