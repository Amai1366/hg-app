package com.hebeu.jw.power

import android.content.SharedPreferences
import androidx.core.content.edit
import com.hebeu.jw.todo.accountKey
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

interface PowerStorage {
    fun load(account: String): PowerData
    fun save(account: String, data: PowerData)
    fun setSyncAccount(account: String?)
    fun syncAccount(): String?
    fun seedDemoIfNeeded(account: String)
}

/** 宿舍用电本地存储：按账号隔离，保存在 hg_personal 偏好文件。 */
class PowerStore(
    private val prefs: SharedPreferences,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : PowerStorage {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun key(account: String) = "power_" + accountKey(account)
    private fun seededKey(account: String) = "power_demo_seeded_" + accountKey(account)

    override fun load(account: String): PowerData {
        val raw = prefs.getString(key(account), null) ?: return PowerData()
        return runCatching { json.decodeFromString<PowerData>(raw) }.getOrNull()
            ?.takeIf { it.binding == null || it.binding.account == account } ?: PowerData()
    }

    override fun save(account: String, data: PowerData) {
        prefs.edit { putString(key(account), json.encodeToString(data)) }
    }

    fun clear(account: String) {
        prefs.edit { remove(key(account)) }
    }

    /** 后台定时同步只同步当前绑定的账号；退出登录时清空。 */
    override fun setSyncAccount(account: String?) {
        prefs.edit {
            if (account == null) remove(KEY_SYNC_ACCOUNT) else putString(KEY_SYNC_ACCOUNT, account)
        }
    }

    override fun syncAccount(): String? = prefs.getString(KEY_SYNC_ACCOUNT, null)

    /**
     * 演示账号写入虚构样例，模拟「空调有电了」自动模式：
     * 1社区 A楼 1层 101，连续四天余额 24.6 / 20.6 / 16.6 / 12.6 元，日均 4 元，约 3.2 天。
     * 最新读数取「当前时间前 10 分钟」，自动刷新时同一余额不重复记点。
     */
    override fun seedDemoIfNeeded(account: String) {
        if (account != "demo") return
        val flag = seededKey(account)
        if (prefs.getBoolean(flag, false)) return
        val now = clock()
        val latest = now - 10 * 60_000L
        val binding = MeterBinding(
            account = account,
            source = MeterBinding.SOURCE_ELEPAY,
            meterId = "demo-101",
            campus = "1社区",
            building = "A楼",
            unit = "1层",
            room = "101",
            meterType = "空调",
            unitName = "元",
            boundAt = now - 3 * 86_400_000L,
            version = 1,
        )
        val values = listOf(24600L, 20600L, 16600L, 12600L)
        val readings = values.mapIndexed { index, value ->
            val observed = latest - (3 - index) * 86_400_000L
            PowerReading(
                id = "demo-reading-$index",
                meterId = binding.meterId,
                observedAt = observed,
                fetchedAt = observed + 1_000L,
                valueMilli = value,
                unit = "元",
                source = PowerAutoMerge.SOURCE_AUTO,
                note = if (index == 0) "演示数据" else "",
            )
        }
        prefs.edit(commit = true) {
            putString(key(account), json.encodeToString(PowerData(binding = binding, readings = readings, lastSyncAt = latest)))
            putBoolean(flag, true)
        }
    }

    companion object {
        const val KEY_SYNC_ACCOUNT = "power_sync_account"
    }
}
