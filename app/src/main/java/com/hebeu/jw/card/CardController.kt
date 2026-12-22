package com.hebeu.jw.card

import android.content.Context
import com.hebeu.jw.data.local.SecureStore
import com.hebeu.jw.data.model.SCHOOL_ZONE
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Only the visibility preference for the synthetic sample is persisted. */
internal interface CardStorage {
    suspend fun hidden(): Boolean
    suspend fun setHidden(value: Boolean): Boolean
    suspend fun clear()
}

internal class LocalCardStorage(context: Context, private val secure: SecureStore) : CardStorage {
    private val lock = Mutex()
    private val appearance = context.getSharedPreferences("hg_demo_appearance", Context.MODE_PRIVATE)
    private val legacy = context.getSharedPreferences("jw_secure", Context.MODE_PRIVATE)
    private val key = "card_public_demo_hide_amount"

    override suspend fun hidden() = lock.withLock {
        withContext(Dispatchers.IO) {
            when {
                appearance.contains(key) -> appearance.getBoolean(key, true)
                !legacy.contains(key) -> false
                else -> when (secure.get(key)) { // Only the legacy Boolean, never a card credential.
                    "1" -> true
                    "0" -> false
                    else -> error("Visibility preference unavailable")
                }
            }
        }
    }

    override suspend fun setHidden(value: Boolean) = lock.withLock {
        withContext(Dispatchers.IO) {
            val previous = if (appearance.contains(key)) appearance.getBoolean(key, true) else null
            // commit() is intentional: do not show a successful toggle until the Boolean is on disk.
            val saved = appearance.edit().putBoolean(key, value).commit()
            if (!saved) {
                // SharedPreferences updates its in-memory map even when its disk write fails.
                val rollback = appearance.edit()
                if (previous == null) rollback.remove(key) else rollback.putBoolean(key, previous)
                rollback.commit()
            }
            saved
        }
    }
    // Preserve explicit logout cleanup of a private predecessor's credential, without reading it.
    override suspend fun clear() = lock.withLock {
        withContext(Dispatchers.IO) { secure.remove("campus_card_session") }
    }
}

internal data class CardEntry(
    val serial: String,
    val place: String,
    val kind: String,
    val amount: BigDecimal,
    val occurred: LocalDateTime,
    val posted: LocalDateTime,
)

internal data class CardState(
    val demo: Boolean = false,
    val hidden: Boolean = false,
    val visibilityPending: Boolean = false,
    val notice: String? = null,
    val balance: BigDecimal? = null,
    val updatedAt: Long = 0,
    val day: LocalDate = LocalDate.now(SCHOOL_ZONE),
    val entries: List<CardEntry>? = null,
) {
    val visibilityActionLabel get() = if (visibilityPending) "正在读取或保存显隐偏好" else if (hidden) "显示金额" else "隐藏金额"
    val connected get() = demo
    val balanceLoading: Boolean get() = false
    val historyLoading: Boolean get() = false
    val balanceError: String? get() = null
    val historyError: String? get() = null
}

/** Offline, read-only sample. No login, phone, SMS, network client or transaction persistence. */
internal class CardController(
    private val scope: CoroutineScope,
    private val store: CardStorage,
) {
    private val current = MutableStateFlow(CardState())
    val state = current.asStateFlow()
    private var visibilityJob: Job? = null
    private var revision = 0L

    fun attach(username: String?, demo: Boolean = false) {
        val showDemo = username != null && demo
        if (showDemo == current.value.demo) return
        visibilityJob?.cancel()
        val loadRevision = ++revision
        current.value = if (showDemo) {
            // Default to masked until the saved setting has been read.
            CardState(demo = true, hidden = true, visibilityPending = true, balance = BigDecimal("86.50"), updatedAt = System.currentTimeMillis())
        } else CardState()
        if (!showDemo) return
        history(current.value.day)
        visibilityJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val hidden = try {
                store.hidden()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            ensureActive()
            if (revision == loadRevision && current.value.demo) current.update {
                it.copy(hidden = hidden ?: true, visibilityPending = false,
                    notice = if (hidden == null) "未能读取显隐偏好，已暂时遮住金额。" else null)
            }
        }
    }

    fun toggleHidden() {
        val previous = current.value
        if (!previous.demo || previous.visibilityPending) return
        val hide = !previous.hidden
        val saveRevision = ++revision
        current.update { it.copy(visibilityPending = true, notice = null) }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val saved = try {
                store.setHidden(hide)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (revision == saveRevision && current.value.demo) current.update {
                it.copy(hidden = if (saved) hide else previous.hidden, visibilityPending = false,
                    notice = if (saved) null else "显隐偏好未能保存，已保留先前设置。")
            }
        }
    }

    fun refresh() {
        balance()
        history(current.value.day)
    }

    fun balance() {
        if (current.value.demo) current.update { it.copy(updatedAt = System.currentTimeMillis()) }
    }

    fun history(day: LocalDate) {
        val today = LocalDate.now(SCHOOL_ZONE)
        if (!current.value.demo || day > today) return
        fun sample(id: String, place: String, amount: String, hour: Int, minute: Int): CardEntry {
            val time = day.atTime(hour, minute)
            return CardEntry(id, place, "演示消费", BigDecimal(amount), time, time.plusSeconds(2))
        }
        val rows = if (day < today.minusDays(1)) emptyList() else listOf(
            sample("1", "学生餐厅 · 午餐", "-12.50", 12, 16),
            sample("2", "校园超市", "-3.00", 10, 5),
            sample("3", "学生餐厅 · 早餐", "-5.00", 7, 42),
        )
        current.update { it.copy(day = day, entries = rows) }
    }
}
