package com.hebeu.jw.power

import com.hebeu.jw.data.model.SCHOOL_ZONE
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PowerDirectoryState(
    val communities: List<PowerCommunity> = emptyList(),
    val floors: List<PowerFloor> = emptyList(),
    val rooms: List<PowerRoom> = emptyList(),
    val loadingCommunities: Boolean = false,
    val loadingFloors: Boolean = false,
    val loadingRooms: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
)

data class PowerUiState(
    val account: String? = null,
    val demo: Boolean = false,
    val data: PowerData = PowerData(),
    val estimate: PowerEstimate = PowerEstimate(),
    val message: String? = null,
    val capabilities: PowerCapabilities = PowerCapabilities(),
    val directory: PowerDirectoryState = PowerDirectoryState(),
    val syncing: Boolean = false,
    val syncError: String? = null,
) {
    val hasBinding: Boolean get() = data.binding != null

    /** 能列出房间并自动获取余额时为自动模式（当前仅 Demo 内置模拟目录）。 */
    val autoMode: Boolean get() = capabilities.canBrowseRooms && capabilities.canAutoRefresh

    val modeLabel: String get() = when {
        data.binding?.source == PowerResultImport.SOURCE -> "小程序结果"
        !autoMode || data.binding?.source == MeterBinding.SOURCE_MANUAL -> "本机记录"
        demo -> "演示数据"
        else -> "自动获取"
    }

    val balanceLabel: String get() = if (data.binding?.unitName == "元" || (!hasBinding && autoMode)) "空调余额" else "空调余电"

    val balanceText: String get() = estimate.remainingMilli?.let { "$balanceLabel ${formatMilli(it)} ${estimate.unit}" } ?: balanceLabel

    val statusText: String get() = when {
        !hasBinding -> if (autoMode) "设置宿舍后自动获取空调余额" else "从「空调有电了」导入宿舍与余额"
        data.binding?.source == PowerResultImport.SOURCE -> "小程序结果 · 非实时"
        !autoMode -> if (estimate.latest == null) "请导入小程序查询结果" else "本机历史记录"
        data.binding?.source == MeterBinding.SOURCE_MANUAL -> if (estimate.latest == null) "请选择宿舍或导入查询结果" else "本机历史记录"
        syncing -> if (estimate.latest == null) "正在获取余额" else "正在刷新余额"
        syncError != null -> if (estimate.latest == null) "暂时无法获取余额，请重试" else "查询失败，显示上次余额"
        estimate.latest == null -> "暂未获取余额"
        else -> modeLabel
    }

    fun summary(now: Long, includeEstimate: Boolean = true): String {
        val reading = estimate.latest ?: return statusText
        val time = when {
            reading.source == PowerResultImport.SOURCE -> "导入于 ${powerTime(reading.fetchedAt, now)}"
            reading.source != PowerAutoMerge.SOURCE_AUTO -> "记录于 ${powerTime(reading.observedAt, now)}"
            reading.sampledAt != null -> "采集于 ${powerTime(reading.sampledAt, now)} · 查询于 ${powerTime(reading.fetchedAt, now)}"
            else -> "查询于 ${powerTime(reading.fetchedAt, now)} · 非实时"
        }
        return listOfNotNull(statusText, time, estimateShortText(estimate).takeIf { includeEstimate && (estimate.hasPrediction || estimate.stale) }).joinToString(" · ")
    }

    /**
     * 卡片副标题：只给结论，不给算法口径。
     * 样本不足、跨度过短这类规则只出现在用电详情弹窗里，卡片上只说「样本积累中」。
     */
    val estimateTail: String get() = when {
        !hasBinding || estimate.latest == null -> statusText
        syncError != null -> "更新失败 · 上次余额"
        data.ledgerUnavailable -> "充值明细未核对"
        estimate.stale -> "读数已过期"
        estimate.zero -> if (estimate.remainingMilli == 0L) "余额为 0" else "余量已用尽"
        estimate.hasPrediction -> "约 " + formatDaysLeft(estimate.daysLeft)
        estimate.validDays < 3 || estimate.spanHours < 72.0 -> "样本积累中"
        else -> "暂不估算"
    }

    /** 列表与微卡用的单行短状态：核对时间 + 结论。 */
    fun brief(now: Long): String {
        if (!hasBinding) return statusText
        val reading = estimate.latest ?: return statusText
        return "${powerTime(reading.fetchedAt, now)} ${if (reading.source == PowerResultImport.SOURCE) "已导入" else "已核对"} · $estimateTail"
    }
}

/**
 * 宿舍用电状态管理。
 * - 自动模式：选择社区 / 楼号 / 楼层 / 房间后，由数据源取得余额与充值记录（当前仅 Demo），
 *   进入页面、回到前台、下拉刷新、绑定与后台定时任务都会自动同步；
 * - 公开联网版：导入本人小程序结果；既有的手动记录不丢失。
 * 不启动微信、不读取微信凭据、不调用任何绑定或支付接口。
 */
class PowerController(
    private val store: PowerStorage,
    private val provider: PowerProvider = UnavailablePowerProvider(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val onSyncChanged: (Boolean) -> Unit = {},
    private val notifyLow: (PowerEstimate, String) -> Boolean = { _, _ -> false },
    private val cancelAlert: () -> Unit = {},
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val _state = MutableStateFlow(PowerUiState())
    val state = _state.asStateFlow()
    private var account: String? = null
    private var demo = false

    // UI 和广播都在主线程进入同一个控制器。仅网络请求挂起，校验、合并、提醒和保存之间不挂起。
    private var generation = 0L
    private var requestId = 0L
    private var lastSuccess = 0L
    private var floorRequest = 0L
    private var roomRequest = 0L

    private fun estimateOf(data: PowerData): PowerEstimate =
        PowerCalculator.estimate(data, clock())

    fun attach(account: String?, demo: Boolean = false) {
        if (this.account == account && this.demo == demo && (account != null || store.syncAccount() == null)) return
        generation++
        floorRequest++
        roomRequest++
        if (store.syncAccount() != account) cancelAlert()
        this.account = account
        this.demo = demo
        if (account == null) {
            onSyncChanged(false)
            store.setSyncAccount(null)
            _state.value = PowerUiState()
            return
        }
        if (demo) store.seedDemoIfNeeded(account)
        val data = store.load(account)
        val caps = provider.capabilities()
        _state.value = PowerUiState(
            account = account, demo = demo, data = data, estimate = estimateOf(data), capabilities = caps,
        )
        val autoBound = data.binding?.source == MeterBinding.SOURCE_ELEPAY && caps.canAutoRefresh && caps.canBrowseRooms
        onSyncChanged(autoBound)
        if (autoBound) {
            store.setSyncAccount(account)
            autoRefresh(force = false)
        } else {
            store.setSyncAccount(null)
        }
    }

    private fun publish(
        data: PowerData,
        message: String? = _state.value.message,
        syncing: Boolean? = null,
        syncError: String? = _state.value.syncError,
    ) {
        val caps = provider.capabilities()
        _state.update {
            it.copy(
                account = account, demo = demo, data = data, estimate = estimateOf(data),
                message = message, capabilities = caps,
                syncing = syncing ?: it.syncing, syncError = syncError,
            )
        }
    }

    fun autoRefresh(force: Boolean = false) {
        val acc = account ?: return
        val s = _state.value
        val binding = s.data.binding ?: return
        if (!s.autoMode || binding.source != MeterBinding.SOURCE_ELEPAY || s.syncing) return
        if (!force && s.data.lastSyncAt > 0 && clock() - s.data.lastSyncAt in 0 until AUTO_REFRESH_MIN_MS) return
        _state.update { it.copy(syncing = true, message = null) }
        scope.launch { fetchAndMerge(acc, binding, foreground = true, force = force) }
    }

    /** 广播冷启动时只访问上次登录并启用同步的绑定，不主动恢复登录或切换界面。 */
    internal suspend fun syncInBackground() {
        val acc = store.syncAccount() ?: return
        val binding = store.load(acc).binding ?: return
        if (binding.account != acc || binding.source != MeterBinding.SOURCE_ELEPAY || !provider.capabilities().canAutoRefresh) return
        fetchAndMerge(acc, binding, foreground = false, force = false)
    }

    private suspend fun fetchAndMerge(acc: String, binding: MeterBinding, foreground: Boolean, force: Boolean) {
        val startedGeneration = generation
        val id = ++requestId
        val result = try {
            provider.fetch(binding)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PowerFetch.Failed(e.message?.takeIf { it.isNotBlank() } ?: "网络异常")
        }
        if (startedGeneration != generation || store.syncAccount() != acc) return
        val fresh = store.load(acc)
        if (fresh.binding != binding || binding.account != acc) return
        if (id < lastSuccess) {
            if (foreground) _state.update { it.copy(syncing = false) }
            return
        }
        val now = clock()
        val error = when {
            result is PowerFetch.Failed -> result.message
            result is PowerFetch.Ok && result.info.roomId != binding.meterId -> "返回的房间与当前绑定不符"
            now < fresh.lastSyncAt -> "请检查系统时间"
            else -> null
        }
        if (error != null) {
            if (account == acc) {
                publish(fresh, message = null, syncing = if (foreground) false else null, syncError = error)
            }
            return
        }
        result as PowerFetch.Ok
        lastSuccess = id
        val merged = PowerAutoMerge.applyFetch(fresh, binding, result.info, result.payments, now)
            .copy(ledgerUnavailable = !result.ledgerComplete)
        val next = updateAlert(merged, binding, now)
        store.save(acc, next)
        if (account == acc) {
            val message = if (force) "已查询余额：${formatMilli(result.info.balanceMilli)} 元" else null
            publish(next, message, syncing = if (foreground) false else null, syncError = null)
        }
    }

    private fun updateAlert(data: PowerData, binding: MeterBinding, now: Long): PowerData {
        val estimate = estimateOf(data)
        if (!PowerAutoMerge.isLow(estimate, binding)) {
            cancelAlert()
            // 过期或充值未反映不代表余额已经恢复。
            return data.copy(lastAlertDay = if (estimate.stale) data.lastAlertDay else null, alertToken = null)
        }
        if (!data.reminderEnabled) return data
        val day = PowerAutoMerge.alertDay(now, data.lastAlertDay) ?: return data
        val token = UUID.randomUUID().toString()
        return if (notifyLow(estimate, token)) data.copy(lastAlertDay = day, alertToken = token) else data
    }

    fun acceptsAlert(acc: String, token: String): Boolean {
        val data = store.load(acc)
        return token.isNotEmpty() && store.syncAccount() == acc && data.binding?.account == acc &&
            data.reminderEnabled && data.alertToken == token
    }

    /** 列表页「刷新」按钮：自动模式强制拉取，手动模式保持原有提示。 */
    fun refresh() {
        val s = _state.value
        if (s.autoMode && s.data.binding?.source == MeterBinding.SOURCE_ELEPAY) {
            autoRefresh(force = true)
            return
        }
        publish(s.data, message = s.statusText)
    }

    // ------------------------------------------------------------------ 房间目录（自动模式）

    fun loadCommunities(force: Boolean = false) {
        val s = _state.value
        if (!s.capabilities.canBrowseRooms) return
        if (!force && (s.directory.loaded || s.directory.loadingCommunities)) return
        _state.update { it.copy(directory = it.directory.copy(loadingCommunities = true, error = null)) }
        scope.launch {
            runCatching { provider.communities() }
                .onSuccess { list ->
                    _state.update {
                        it.copy(
                            directory = it.directory.copy(
                                loadingCommunities = false, communities = list, loaded = true,
                                error = if (list.isEmpty()) "未获取到社区列表" else null,
                            ),
                        )
                    }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            directory = it.directory.copy(
                                loadingCommunities = false,
                                error = e.message?.takeIf { m -> m.isNotBlank() } ?: "加载社区失败",
                            ),
                        )
                    }
                }
        }
    }

    fun loadFloors(buildingId: String) {
        val request = ++floorRequest
        roomRequest++
        _state.update {
            it.copy(directory = it.directory.copy(loadingFloors = true, loadingRooms = false, floors = emptyList(), rooms = emptyList(), error = null))
        }
        scope.launch {
            val result = runCatching { provider.floors(buildingId) }
            if (request != floorRequest) return@launch
            result
                .onSuccess { list ->
                    _state.update {
                        it.copy(
                            directory = it.directory.copy(
                                loadingFloors = false, floors = list,
                                error = if (list.isEmpty()) "该楼栋没有可选的楼层" else null,
                            ),
                        )
                    }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            directory = it.directory.copy(
                                loadingFloors = false,
                                error = e.message?.takeIf { m -> m.isNotBlank() } ?: "加载楼层失败",
                            ),
                        )
                    }
                }
        }
    }

    fun loadRooms(floorId: String, query: String = "") {
        val request = ++roomRequest
        _state.update { it.copy(directory = it.directory.copy(loadingRooms = true, rooms = emptyList(), error = null)) }
        scope.launch {
            val result = runCatching { provider.rooms(floorId, query) }
            if (request != roomRequest) return@launch
            result
                .onSuccess { list ->
                    _state.update {
                        it.copy(
                            directory = it.directory.copy(
                                loadingRooms = false, rooms = list,
                                error = if (list.isEmpty()) "该楼层没有匹配的房间" else null,
                            ),
                        )
                    }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            directory = it.directory.copy(
                                loadingRooms = false,
                                error = e.message?.takeIf { m -> m.isNotBlank() } ?: "加载房间失败",
                            ),
                        )
                    }
                }
        }
    }

    /** 清掉上一次目录加载的错误提示（用户重新选择层级时调用）。 */
    fun clearDirectoryError() = _state.update { it.copy(directory = it.directory.copy(error = null)) }

    /** 绑定所选房间并立即自动获取余额。 */
    fun bindRoom(community: PowerCommunity, building: PowerBuilding, floor: PowerFloor, room: PowerRoom) {
        val acc = account ?: return
        val old = store.load(acc)
        generation++
        cancelAlert()
        val binding = PowerAutoMerge.bindingFromRoom(acc, community, building, floor, room, clock())
            .copy(version = (old.binding?.version ?: 0) + 1)
        val next = if (old.binding?.meterId == room.id && old.binding.source == binding.source) {
            old.copy(binding = binding, alertToken = null)
        } else {
            PowerData(binding = binding, reminderEnabled = old.reminderEnabled, lowDaysThreshold = old.lowDaysThreshold)
        }
        store.save(acc, next)
        store.setSyncAccount(acc)
        _state.update {
            it.copy(data = next, estimate = estimateOf(next), message = null, syncing = false, syncError = null, directory = it.directory.copy(error = null))
        }
        onSyncChanged(true)
        autoRefresh(force = true)
    }

    // ------------------------------------------------------------------ 手动模式（兜底）

    fun saveDorm(campus: String, building: String, unit: String, room: String): Boolean {
        val acc = account ?: return false
        val c = campus.trim()
        val b = building.trim()
        val u = unit.trim()
        val r = room.trim()
        if (c.isEmpty() || b.isEmpty() || r.isEmpty()) {
            _state.update { it.copy(message = "请填写校区、楼栋和宿舍号") }
            return false
        }
        val now = clock()
        val old = store.load(acc)
        val same = old.binding?.let { it.campus == c && it.building == b && it.unit == u && it.room == r } == true
        val nextVersion = (old.binding?.version ?: 0) + 1
        val binding = if (same) old.binding.copy(version = nextVersion) else MeterBinding(
            account = acc, source = MeterBinding.SOURCE_MANUAL, meterId = "ac-" + Integer.toHexString(acc.hashCode()) + "-" + nextVersion,
            campus = c, building = b, unit = u, room = r, boundAt = now, version = nextVersion,
        )
        val next = if (same) old.copy(binding = binding) else PowerData(
            binding = binding, reminderEnabled = old.reminderEnabled, lowDaysThreshold = old.lowDaysThreshold,
        )
        store.save(acc, next)
        publish(next, message = "宿舍已保存，当前使用手动读数")
        return true
    }

    fun addReading(text: String, observedAt: Long = clock(), note: String = ""): Boolean {
        val acc = account ?: return false
        val data = store.load(acc)
        val binding = data.binding
        if (binding == null) {
            _state.update { it.copy(message = "请先设置宿舍") }
            return false
        }
        val value = parseMilli(text)
        if (value == null) {
            _state.update { it.copy(message = "请输入有效的余量数值") }
            return false
        }
        val now = clock()
        if (observedAt > now + 60_000L) {
            _state.update { it.copy(message = "读表时间不能晚于当前时间") }
            return false
        }
        val existing = data.readings.firstOrNull { it.observedAt == observedAt && it.source == PowerAutoMerge.SOURCE_MANUAL && it.meterId == binding.meterId }
        val reading = if (existing != null) {
            existing.copy(valueMilli = value, fetchedAt = now, note = note, version = existing.version + 1)
        } else {
            PowerReading(
                id = "reading-" + UUID.randomUUID().toString().take(10), meterId = binding.meterId,
                observedAt = observedAt, fetchedAt = now, valueMilli = value, unit = binding.unitName,
                source = PowerAutoMerge.SOURCE_MANUAL, note = note,
            )
        }
        val readings = (data.readings.filterNot { it.id == reading.id } + reading).sortedBy { it.observedAt }
        store.save(acc, data.copy(readings = readings))
        publish(data.copy(readings = readings), "已记录读数")
        return true
    }

    fun addRecharge(text: String, at: Long = clock(), note: String = ""): Boolean {
        val acc = account ?: return false
        val data = store.load(acc)
        val binding = data.binding
        if (binding == null) {
            _state.update { it.copy(message = "请先设置宿舍") }
            return false
        }
        val amount = parseMilli(text)
        if (amount == null || amount <= 0L) {
            _state.update { it.copy(message = "请输入有效的充值数额") }
            return false
        }
        if (at > clock() + 60_000L) {
            _state.update { it.copy(message = "入账时间不能晚于当前时间") }
            return false
        }
        val adjustment = PowerAdjustment(
            id = "adj-" + UUID.randomUUID().toString().take(10), meterId = binding.meterId, at = at,
            amountMilli = amount, unit = binding.unitName, kind = "recharge", note = note,
            source = PowerAutoMerge.SOURCE_MANUAL,
        )
        val adjustments = (data.adjustments + adjustment).sortedBy { it.at }
        val next = data.copy(adjustments = adjustments)
        store.save(acc, next)
        publish(next, "已记录充值")
        return true
    }

    fun removeReading(id: String): Boolean {
        val acc = account ?: return false
        val data = store.load(acc)
        val next = data.copy(readings = data.readings.filterNot { it.id == id })
        store.save(acc, next)
        publish(next, "已删除读数")
        return true
    }

    fun removeAdjustment(id: String): Boolean {
        val acc = account ?: return false
        val data = store.load(acc)
        val next = data.copy(adjustments = data.adjustments.filterNot { it.id == id })
        store.save(acc, next)
        publish(next, "已删除入账记录")
        return true
    }

    /** 解绑：清除绑定、读数与入账，并停止后台同步。 */
    fun unbind(): Boolean {
        val acc = account ?: return false
        val old = store.load(acc)
        generation++
        cancelAlert()
        val next = PowerData(reminderEnabled = old.reminderEnabled, lowDaysThreshold = old.lowDaysThreshold)
        store.save(acc, next)
        store.setSyncAccount(null)
        onSyncChanged(false)
        publish(next, message = "已解绑宿舍并清除本机用电记录", syncing = false, syncError = null)
        return true
    }

    fun setReminder(enabled: Boolean, lowDays: Double = _state.value.data.lowDaysThreshold): Boolean {
        val acc = account ?: return false
        val threshold = lowDays.coerceIn(0.5, 14.0)
        val data = store.load(acc)
        if (!enabled) cancelAlert()
        val next = data.copy(reminderEnabled = enabled, lowDaysThreshold = threshold, alertToken = data.alertToken.takeIf { enabled })
        store.save(acc, next)
        publish(next)
        return true
    }

    /** Result picker belongs to the account that opened it, even when OCR returns after a sign-out. */
    fun importResult(expectedAccount: String?, result: PowerResult): Boolean {
        val acc = account?.takeIf { it == expectedAccount } ?: return false
        val next = PowerResultImport.apply(store.load(acc), acc, result, clock()) ?: return false
        generation++
        cancelAlert()
        store.setSyncAccount(null)
        onSyncChanged(false)
        store.save(acc, next)
        publish(next, "已导入本人选择的查询结果", syncing = false, syncError = null)
        return true
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    companion object {
        const val AUTO_REFRESH_MIN_MS = 2 * 60 * 1000L
    }
}

internal fun powerTime(at: Long, now: Long): String {
    val time = Instant.ofEpochMilli(at).atZone(SCHOOL_ZONE)
    val today = Instant.ofEpochMilli(now).atZone(SCHOOL_ZONE).toLocalDate()
    val fmt = if (time.toLocalDate() == today) "HH:mm" else "M月d日 HH:mm"
    return time.format(DateTimeFormatter.ofPattern(fmt, Locale.CHINA))
}
