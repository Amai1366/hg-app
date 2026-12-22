package com.hebeu.jw.parcel

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 独立于服务商授权。原始通知、截图和粘贴内容不写入存储。 */
internal class ParcelInbox(context: Context) {
    private val storageFailure = "本机加密存储读写失败，请重试。仍无法读取时可清空本机记录后重新导入。"
    private val prefs = context.getSharedPreferences("parcel_inbox", Context.MODE_PRIVATE)
    private val cipher = ParcelCipher("hebeu_parcel_inbox_key")
    private val mutex = Mutex()
    val revision = MutableStateFlow(0L)
    val error = MutableStateFlow<String?>(null)
    val scanRequests = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val listening = MutableStateFlow(false)
    val enabled get() = prefs.getBoolean("enabled", false)

    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean("enabled", value).apply()
        revision.update { it + 1 }
    }

    private suspend fun update(
        transform: (PickupList, Long) -> PickupList,
    ): PickupList? = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val now = System.currentTimeMillis()
                val old = prefs.getString("data", null)?.let {
                    Json.decodeFromString<PickupList>(checkNotNull(cipher.decrypt(it)))
                } ?: PickupList(clearedAt = prefs.getLong("clearedAt", 0L))
                val next = transform(old.recent(now), now)
                if (next != old) {
                    val data = checkNotNull(cipher.encrypt(Json.encodeToString(next)))
                    check(prefs.edit().putString("data", data).commit())
                    revision.update { it + 1 }
                }
                error.compareAndSet(storageFailure, null)
                next
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                error.value = storageFailure
                null
            }
        }
    }

    suspend fun readResult(): List<LocalPickup>? = update { list, _ -> list }?.entries
    suspend fun read() = readResult().orEmpty()

    suspend fun add(items: List<LocalPickup>, event: String? = null): Boolean =
        update { list, now ->
            if (event != null && !enabled) list
            else list.add(items.filter { it.at > list.clearedAt }, now, event)
        } != null

    suspend fun remove(id: String) {
        update { list, _ -> list.copy(entries = list.entries.filterNot { it.id == id }) }
    }

    suspend fun clear(disable: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val editor = prefs.edit().remove("data").putLong("clearedAt", System.currentTimeMillis())
            if (disable) editor.putBoolean("enabled", false)
            error.value = if (editor.commit()) null else "清除失败，请重试"
            revision.update { it + 1 }
        }
    }
}
