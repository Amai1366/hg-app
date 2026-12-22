package com.hebeu.jw.parcel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * 快递会话与同步的唯一入口。
 *
 * 只依赖快递数据源、时钟和独立的快递存储，不读取教务身份、令牌或校园卡资料。
 * 包裹摘要与取件码只驻留内存；磁盘上只有加密的授权凭据。
 */
class ParcelRepository(
    private val scope: CoroutineScope,
    private val provider: ParcelProvider?,
    private val store: ParcelSessionStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val wait: suspend (Long) -> Unit = { if (it > 0) delay(it) },
) {
    private data class StoredRecord(val parcel: Parcel, val confirmedRound: Long)

    private data class Incoming(val parcels: List<Parcel>, val unknownOrder: Boolean)

    private class SessionInvalid : Exception("parcel session invalid")

    private class StaleSession : CancellationException("stale parcel session")

    private enum class SyncOutcome { DONE, REQUERY, ABORTED }

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<ParcelState> = _state.asStateFlow()

    private val _hostChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** 本机教务用户可能变化时发出，独立快递页据此关闭。 */
    val hostChanges: SharedFlow<Unit> = _hostChanges.asSharedFlow()

    private var credential: ParcelCredential? = null
    private var unlocked = false
    private var generation = 0L
    private var round = 0L
    private val records = LinkedHashMap<String, StoredRecord>()
    private var refreshJob: Job? = null
    private var connectJob: Job? = null
    private val lookups = HashMap<String, Job>()
    private val lookupSlots = Semaphore(3)
    private var opening = false

    private val deviceLockRequired: Boolean get() = provider?.isDemo != true

    private fun initialState() = ParcelState(
        sourceId = provider?.sourceId ?: "legacy",
        providerName = provider?.displayName ?: DEFAULT_PARCEL_PROVIDER,
        demo = provider?.isDemo == true,
        capabilities = provider?.capabilities ?: ParcelCapabilities(),
        officialManageUrl = provider?.officialManageUrl,
    )

    private fun disconnectedState(notice: String? = null, expired: Boolean = false) = ParcelState(
        sourceId = provider?.sourceId ?: "legacy",
        phase = ParcelPhase.DISCONNECTED,
        providerName = provider?.displayName ?: DEFAULT_PARCEL_PROVIDER,
        demo = provider?.isDemo == true,
        capabilities = provider?.capabilities ?: ParcelCapabilities(),
        expired = expired,
        notice = notice,
        officialManageUrl = provider?.officialManageUrl,
    )

    /** 所有状态变更都经这里，保证 [ParcelState.parcels] 与内部记录、轮次、前后台状态一致。 */
    private fun updateState(transform: (ParcelState) -> ParcelState) {
        _state.update { old ->
            val next = transform(old)
            val display = records.values.map { rec ->
                rec.parcel.maskedForDisplay(rec.confirmedRound == round, next.codesAllowed)
            }
            next.copy(parcels = display, round = round)
        }
    }

    // ------------------------------------------------------------------ 打开、恢复与授权

    /**
     * 打开页面时调用：恢复已保存的授权并按需刷新。
     * 恢复前先通过 [verifyLock] 验证设备锁；取消时不读取包裹，不清除本机授权。
     */
    suspend fun open(verifyLock: suspend () -> Boolean) {
        if (credential != null) {
            return
        }
        if (opening) return
        opening = true
        val initialGeneration = generation
        try {
            val saved = store.load() ?: return
            if (initialGeneration != generation) return
            if (clock() >= saved.credential.expiresAt && saved.credential.refreshToken.isNullOrBlank()) {
                withContext(NonCancellable) { store.clear() }
                _state.value = disconnectedState(expired = true)
                return
            }
            if (saved.deviceLock && !unlocked) {
                val verified = verifyLock()
                if (initialGeneration != generation) return
                if (!verified) {
                    _state.value = disconnectedState(notice = "未验证设备锁。授权仍在本机，验证后才能查看平台包裹。").copy(deviceLocked = true)
                    return
                }
                unlocked = true
            }
            restoreSaved(saved.credential)
        } finally {
            opening = false
        }
    }

    private suspend fun restoreSaved(saved: ParcelCredential) {
        val p = provider ?: return
        val g = generation
        credential = saved
        updateState { it.copy(phase = ParcelPhase.CONNECTING, deviceLocked = false, expired = false, notice = null, error = null) }
        val result = try {
            p.restore(saved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ParcelRestoreResult.Unavailable("服务暂时不可用，请稍后重试")
        }
        if (generation != g) return
        when (result) {
            is ParcelRestoreResult.Active -> {
                credential = result.credential
                unlocked = true
                if (result.credential != saved) {
                    withContext(NonCancellable) { store.save(result.credential, deviceLockRequired) }
                }
                updateState { it.copy(phase = ParcelPhase.CONNECTED, expired = false, error = null, notice = null) }
                refresh()
            }
            ParcelRestoreResult.Expired -> invalidateLocal(notice = null, expired = true)
            ParcelRestoreResult.Revoked -> invalidateLocal(notice = "授权已被服务商撤回，请重新连接")
            is ParcelRestoreResult.Unavailable -> {
                updateState { it.copy(phase = ParcelPhase.CONNECTED, error = result.message) }
            }
        }
    }

    /** 清除本机授权与内存数据，要求用户重新连接。 */
    suspend fun requireReconnect(reason: String? = null) {
        generation++
        cancelJobs()
        credential = null
        unlocked = false
        records.clear()
        round = 0
        withContext(NonCancellable) { store.clear() }
        _state.value = disconnectedState(notice = reason)
    }

    private suspend fun invalidateLocal(notice: String?, expired: Boolean = false) {
        generation++
        credential = null
        unlocked = false
        records.clear()
        round = 0
        withContext(NonCancellable) { store.clear() }
        _state.value = disconnectedState(notice = notice, expired = expired)
    }

    /** 授权到期：立即清除会话并隐藏全部受保护信息。 */
    private suspend fun expireSession() {
        generation++
        credential = null
        unlocked = false
        records.clear()
        round = 0
        cancelLookups()
        withContext(NonCancellable) { store.clear() }
        _state.value = disconnectedState(expired = true)
    }

    fun connect() {
        val p = provider ?: return
        val current = _state.value
        if (current.deviceLocked || current.phase == ParcelPhase.CONNECTING || credential != null) return
        val g = generation
        updateState {
            it.copy(
                phase = ParcelPhase.CONNECTING,
                expired = false,
                notice = null,
                error = null,
                partial = false,
                complete = false,
                loadedOnce = false,
                lastVerifiedAt = null,
                pendingSummary = null,
                refreshing = false,
            )
        }
        connectJob = scope.launch {
            val result = try {
                p.connect()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ParcelConnectResult.Failed("连接失败，请稍后重试")
            }
            if (generation != g) return@launch
            when (result) {
                is ParcelConnectResult.Connected -> {
                    credential = result.credential
                    unlocked = true
                    val saved = withContext(NonCancellable) { store.save(result.credential, deviceLockRequired) }
                    if (generation != g) return@launch
                    updateState {
                        it.copy(
                            phase = ParcelPhase.CONNECTED,
                            notice = if (saved) null else "未能加密保存授权，本次使用后需重新连接",
                        )
                    }
                    refresh()
                }
                ParcelConnectResult.Cancelled -> updateState { it.copy(phase = ParcelPhase.DISCONNECTED) }
                is ParcelConnectResult.Failed -> updateState {
                    it.copy(phase = ParcelPhase.DISCONNECTED, notice = result.message)
                }
            }
        }
    }

    /** 取消进行中的授权流程；迟到的授权结果会因代次变化被丢弃。 */
    fun cancelConnect() {
        if (_state.value.phase != ParcelPhase.CONNECTING) return
        generation++
        connectJob?.cancel()
        connectJob = null
        credential = null
        records.clear()
        round = 0
        _state.value = disconnectedState()
    }

    /** 解除连接：立即让本地会话失效并清除本机数据，再按服务商约定撤销。 */
    fun disconnect() {
        val p = provider
        val cred = credential
        generation++
        cancelJobs()
        credential = null
        unlocked = false
        records.clear()
        round = 0
        _state.value = disconnectedState()
        val g = generation
        scope.launch {
            withContext(NonCancellable) { store.clear() }
            if (p == null || cred == null) return@launch
            val result = try {
                p.disconnect(cred)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (generation != g) return@launch
            val notice = when (result) {
                is ParcelDisconnectResult.Revoked -> "已解除连接，本机快递数据已清除"
                is ParcelDisconnectResult.NotConfirmed -> result.message
                null -> "本机已解除连接，服务商侧撤销尚未确认，请稍后重试或前往官方渠道解除"
            }
            updateState { it.copy(notice = notice) }
        }
    }

    /**
     * 本机教务用户可能变化（退出教务、换账号）时调用。
     * 只清除内存展示并关闭快递页，保留独立的快递授权；下次打开需重新通过设备锁验证。
     */
    fun onHostUserChanged() {
        generation++
        cancelJobs()
        credential = null
        unlocked = false
        records.clear()
        round = 0
        _state.value = disconnectedState()
        _hostChanges.tryEmit(Unit)
    }

    fun clearNotice() = updateState { it.copy(notice = null) }

    // ------------------------------------------------------------------ 前后台与刷新

    /** 页面退到后台：立即隐藏全部取件码。 */
    fun onBackground() {
        if (!_state.value.codesAllowed) return
        refreshJob?.cancel()
        refreshJob = null
        cancelLookups()
        for ((key, record) in records.toMap()) records[key] = record.copy(confirmedRound = -1)
        updateState { it.copy(codesAllowed = false, refreshing = false) }
    }

    /** 回到前台：重新核验，确认前不展示旧码。 */
    fun onForeground(refreshExisting: Boolean = true) {
        if (!_state.value.codesAllowed) updateState { it.copy(codesAllowed = true) }
        if (_state.value.connected && refreshExisting) refresh()
    }

    /**
     * 刷新。并发的进入、回跳和手动刷新共用同一个请求；不做周期轮询。
     */
    fun refresh() {
        val cred = credential ?: return
        if (refreshJob?.isActive == true) return
        if (clock() >= cred.expiresAt) {
            val g = generation
            refreshJob = scope.launch {
                if (cred.refreshToken.isNullOrBlank()) {
                    expireSession()
                    return@launch
                }
                try {
                    renewSession(g)
                    ensureGeneration(g)
                    runSync(g, ++round)
                } catch (_: SessionInvalid) {
                    // 续期失败已清除授权。
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (generation == g) onSyncFailure(e, partial = false)
                }
            }
            return
        }
        val g = generation
        val myRound = ++round
        refreshJob = scope.launch { runSync(g, myRound) }
    }

    private suspend fun runSync(g: Long, firstRound: Long) {
        var myRound = firstRound
        var requery = false
        try {
            while (true) {
                val outcome = syncOnce(g, myRound)
                if (generation != g) return
                if (outcome == SyncOutcome.REQUERY && !requery) {
                    requery = true
                    myRound = ++round
                    continue
                }
                return
            }
        } finally {
            if (generation == g) updateState { it.copy(refreshing = false) }
        }
    }

    private suspend fun syncOnce(g: Long, myRound: Long): SyncOutcome {
        val p = provider ?: return SyncOutcome.ABORTED
        val cred = credential ?: return SyncOutcome.ABORTED
        if (clock() >= cred.expiresAt) {
            expireSession()
            return SyncOutcome.ABORTED
        }

        // 新一轮开始：旧记录自动进入「未重新确认」，旧码在核验前保持隐藏
        cancelLookups()
        round = myRound
        updateState { it.copy(refreshing = true, error = null, partial = false, complete = false) }

        val working = LinkedHashMap(records)
        val touched = HashSet<String>()
        val seenCursors = HashSet<String>()
        var cursor: String? = null
        var successfulPages = 0
        var kind: ParcelPageKind? = null
        var needsRequery = false
        var allComplete = true

        try {
            while (true) {
                if (successfulPages >= MAX_PAGES) throw ParcelException.Service("分页数量异常，请稍后重试")
                val page = guardedCall(g) { p.listParcels(credential ?: throw ParcelException.Auth(), cursor) }
                currentCoroutineContext().ensureActive()
                ensureGeneration(g)
                if (kind == null) kind = page.kind
                if (kind != page.kind) throw ParcelException.Service("分页类型不一致，请稍后重试")
                allComplete = allComplete && page.complete

                val incoming = mergeIncoming(page.parcels)
                if (incoming.unknownOrder) needsRequery = true
                for (parcel in incoming.parcels) {
                    val key = findRecordKey(working, parcel)
                    if (key == null) {
                        working[parcel.id] = StoredRecord(parcel, myRound)
                        touched += parcel.id
                    } else {
                        val existing = working.getValue(key)
                        val merged = mergeParcels(existing.parcel, parcel)
                        if (merged.unknownOrder) needsRequery = true
                        val confirmed = if (merged.unknownOrder ||
                            compareParcelOrder(existing.parcel, parcel) == ParcelOrder.EXISTING_NEWER
                        ) -1L else myRound
                        working[key] = StoredRecord(merged.parcel, confirmed)
                        touched += key
                    }
                }
                if (page.kind == ParcelPageKind.DELTA) {
                    for (id in page.removedIds) {
                        val key = working.keys.firstOrNull { it == id || working.getValue(it).parcel.id == id } ?: continue
                        working.remove(key)
                        touched.remove(key)
                    }
                }
                successfulPages++
                // 逐页发布已核对的项；未收全前不更新总数
                records.clear()
                records.putAll(working)
                updateState { it }

                val next = page.nextCursor
                if (next == null) break
                if (!seenCursors.add(next)) throw ParcelException.Service("分页数据异常，请稍后重试")
                cursor = next
            }

            ensureGeneration(g)
            if (!allComplete) {
                updateState { it.copy(partial = true, complete = false) }
                return SyncOutcome.DONE
            }
            if (kind == ParcelPageKind.DELTA) {
                // 完整增量：未提及的记录保持当前状态，并视为本轮已核验
                for ((key, rec) in working.entries.toList()) {
                    if (rec.confirmedRound == myRound - 1) working[key] = rec.copy(confirmedRound = myRound)
                }
            } else {
                // 完整快照：完整列表中消失的旧记录撤下，不推断本人已取
                for (key in working.keys.filter { it !in touched }) working.remove(key)
            }
            records.clear()
            records.putAll(working)
            val summary = summarizePending(working.values.map { it.parcel })
            updateState {
                it.copy(
                    complete = true,
                    partial = false,
                    error = null,
                    loadedOnce = true,
                    lastVerifiedAt = clock(),
                    pendingSummary = summary,
                )
            }
            requestMissingCodes(g, myRound)
            return if (needsRequery) SyncOutcome.REQUERY else SyncOutcome.DONE
        } catch (e: SessionInvalid) {
            return SyncOutcome.ABORTED
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (generation != g) return SyncOutcome.ABORTED
            onSyncFailure(e, partial = successfulPages > 0)
            return SyncOutcome.DONE
        }
    }

    private fun onSyncFailure(e: Throwable, partial: Boolean) {
        if (partial) {
            updateState { it.copy(partial = true, error = null, complete = false) }
            return
        }
        val message = when (e) {
            is ParcelException.RateLimited -> "请求过于频繁，请稍后重试"
            is ParcelException.Network -> e.message ?: "网络连接失败，请检查网络后重试"
            is ParcelException.Service -> e.message ?: "服务暂时不可用，请稍后重试"
            is ParcelException.Auth -> e.message ?: "授权已失效，请重新连接"
            else -> "暂时无法获取快递信息，请稍后重试"
        }
        updateState { it.copy(partial = false, error = message, complete = false) }
    }

    // ------------------------------------------------------------------ 重试、限流与续期

    private suspend fun <T> guardedCall(g: Long, block: suspend () -> T): T {
        var retried = false
        var renewed = false
        while (true) {
            try {
                return block()
            } catch (e: ParcelException.Auth) {
                ensureGeneration(g)
                if (renewed) throw SessionInvalid()
                renewed = true
                renewSession(g)
            } catch (e: ParcelException.RateLimited) {
                ensureGeneration(g)
                if (retried) throw e
                retried = true
                wait(e.retryAfterMs)
                ensureGeneration(g)
            } catch (e: ParcelException.Network) {
                ensureGeneration(g)
                if (retried) throw e
                retried = true
            } catch (e: ParcelException.Service) {
                ensureGeneration(g)
                if (retried) throw e
                retried = true
            }
        }
    }

    private suspend fun renewSession(g: Long) {
        val p = provider ?: throw SessionInvalid()
        val cred = credential ?: throw SessionInvalid()
        val result = try {
            p.renew(cred)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ParcelException) {
            throw e
        } catch (e: Exception) {
            ParcelRenewResult.Unsupported
        }
        ensureGeneration(g)
        when (result) {
            is ParcelRenewResult.Renewed -> {
                credential = result.credential
                withContext(NonCancellable) { store.save(result.credential, deviceLockRequired) }
                if (clock() >= result.credential.expiresAt) {
                    invalidateInFlight(notice = "授权已过期，请重新连接", expired = true)
                    throw SessionInvalid()
                }
            }
            ParcelRenewResult.Expired -> {
                invalidateInFlight(notice = null, expired = true)
                throw SessionInvalid()
            }
            ParcelRenewResult.Revoked -> {
                invalidateInFlight(notice = "授权已被服务商撤回，请重新连接")
                throw SessionInvalid()
            }
            ParcelRenewResult.Unsupported -> {
                invalidateInFlight(notice = "授权已失效，请重新连接")
                throw SessionInvalid()
            }
        }
    }

    /** 在刷新协程内部让会话失效：递增代次，不取消当前协程。 */
    private suspend fun invalidateInFlight(notice: String?, expired: Boolean = false) {
        generation++
        credential = null
        unlocked = false
        records.clear()
        round = 0
        cancelLookups()
        withContext(NonCancellable) { store.clear() }
        _state.value = disconnectedState(notice = notice, expired = expired)
    }

    private fun ensureGeneration(g: Long) {
        if (generation != g) throw StaleSession()
    }

    // ------------------------------------------------------------------ 按需补查取件码

    private fun requestMissingCodes(g: Long, myRound: Long) {
        val p = provider ?: return
        if (!p.capabilities.canQueryPickup) return
        val pending = records.values.filter { rec ->
            val parcel = rec.parcel
            parcel.isPending && rec.confirmedRound == myRound && needsPickupLookup(parcel.code)
        }.map { it.parcel.id }
        for (id in pending) {
            if (lookups[id]?.isActive == true) continue
            lookups[id] = scope.launch {
                try {
                    val code = lookupSlots.withPermit {
                        ensureGeneration(g)
                        if (round != myRound) return@launch
                        guardedCall(g) { p.getPickup(credential ?: throw ParcelException.Auth(), id) }
                    }
                    ensureGeneration(g)
                    if (round == myRound) applyLookup(id, code, myRound)
                } catch (e: SessionInvalid) {
                    // 会话失效已由 invalidateInFlight 处理
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (generation == g && round == myRound) applyLookup(id, PickupCode(PickupCodeState.FAILED), myRound)
                }
            }
        }
    }

    private fun needsPickupLookup(code: PickupCode?): Boolean =
        code == null || code.state == PickupCodeState.NOT_GENERATED ||
            code.state == PickupCodeState.FAILED || code.state == PickupCodeState.EXPIRED

    private fun applyLookup(id: String, code: PickupCode, requestRound: Long) {
        val rec = records[id] ?: return
        if (rec.parcel.status != ParcelStatus.PENDING || rec.confirmedRound != requestRound) return
        // 列表或其它补查已给出可用码 / 官方入口时，不用迟到的补查结果覆盖
        if (!needsPickupLookup(rec.parcel.code)) return
        records[id] = rec.copy(parcel = rec.parcel.copy(code = code), confirmedRound = round)
        updateState { it }
    }

    // ------------------------------------------------------------------ 合并与去重

    private fun mergeIncoming(parcels: List<Parcel>): Incoming {
        val byId = LinkedHashMap<String, Parcel>()
        var unknown = false
        for (parcel in parcels) {
            val existing = byId[parcel.id]
            if (existing != null) {
                val merged = mergeParcels(existing, parcel)
                if (merged.unknownOrder) unknown = true
                byId[parcel.id] = merged.parcel
                continue
            }
            byId[parcel.id] = parcel
        }
        return Incoming(byId.values.toList(), unknown)
    }

    private fun findRecordKey(working: Map<String, StoredRecord>, incoming: Parcel): String? {
        return incoming.id.takeIf { working.containsKey(it) }
    }

    private fun cancelJobs() {
        refreshJob?.cancel()
        refreshJob = null
        connectJob?.cancel()
        connectJob = null
        cancelLookups()
    }

    private fun cancelLookups() {
        lookups.values.forEach { it.cancel() }
        lookups.clear()
    }

    companion object {
        private const val MAX_PAGES = 100
    }
}
