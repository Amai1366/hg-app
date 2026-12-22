package com.hebeu.jw.parcel

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** 取件身份码的三个直达平台。目标表由 live / demo 各自实现，应用内、磁贴与快捷方式共用。 */
enum class ParcelPlatform(val id: String, val label: String) {
    CAINIAO("cainiao", "菜鸟"),
    TAOBAO("taobao", "淘宝"),
    PINDUODUO("pinduoduo", "拼多多"),
    ;

    companion object {
        fun fromId(id: String?): ParcelPlatform? = entries.firstOrNull { it.id == id }
    }
}

/** 平台取件入口，首页与快递页使用同一组目标。 */
enum class PickupDestination(val label: String, val platform: ParcelPlatform? = null) {
    CAINIAO("菜鸟身份码", ParcelPlatform.CAINIAO),
    TAOBAO("淘宝待取 / 代取", ParcelPlatform.TAOBAO),
    PINDUODUO("拼多多包裹", ParcelPlatform.PINDUODUO),
    JD("京东订单"), DOUYIN("抖音商城"), WEIKUAIDI("微快递查件"),
}

sealed interface IdentityResult {
    /** 已发起打开；只能说明跳转已发出，不代表页面已出码。 */
    data class Opened(val platform: ParcelPlatform, val via: String) : IdentityResult
    data class Failed(val platform: ParcelPlatform, val message: String, val parcelListAvailable: Boolean = false) : IdentityResult
    data class Simulated(val platform: ParcelPlatform, val message: String) : IdentityResult
}

interface ParcelIdentityLauncher {
    /** 兼容旧调用：现在淘宝与拼多多直接使用取件列表入口。 */
    fun open(platform: ParcelPlatform, parcelList: Boolean = false): IdentityResult
}

/** 各构建变体提供 createParcelIdentityLauncher：live 打开外部应用 / 浏览器，demo 只返回模拟结果。 */
fun parcelIdentityLauncher(context: Context): ParcelIdentityLauncher = createParcelIdentityLauncher(context.applicationContext)

class ParcelIdentityPrefs(private val prefs: SharedPreferences) {
    fun preferred(): ParcelPlatform = ParcelPlatform.fromId(prefs.getString(KEY, null)) ?: ParcelPlatform.CAINIAO
    fun hasChosen(): Boolean = ParcelPlatform.fromId(prefs.getString(KEY, null)) != null
    fun setPreferred(platform: ParcelPlatform) {
        prefs.edit { putString(KEY, platform.id) }
    }

    companion object {
        const val KEY = "parcel_identity_platform"
    }
}

data class ParcelSummary(
    val count: Int = 0,
    val stations: Int = 0,
    val stationNames: List<String> = emptyList(),
    val localKnown: Boolean = count > 0,
    val platformText: String = "平台待取数未核对",
) {
    val hasRecords: Boolean get() = count > 0
    val text: String
        get() = when {
            !localKnown -> "本机记录未核对"
            count <= 0 -> "暂无本机记录"
            stations <= 0 -> "已记录 $count 件"
            else -> "已记录 $count 件 · $stations 个站点"
        }
}
