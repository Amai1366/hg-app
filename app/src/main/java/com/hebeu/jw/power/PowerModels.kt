package com.hebeu.jw.power

import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.serialization.Serializable

/** 固定小数点：内部以千分之一为单位保存，显示时才舍入。 */
fun parseMilli(text: String): Long? {
    val s = text.trim().replace(',', '.')
    if (s.isEmpty() || s.length > 16) return null
    return runCatching {
        val bd = BigDecimal(s)
        if (bd.signum() < 0) return null
        bd.movePointRight(3).setScale(0, RoundingMode.HALF_UP).longValueExact()
    }.getOrNull()
}

fun formatMilli(milli: Long): String = BigDecimal.valueOf(milli, 3).stripTrailingZeros().toPlainString()

/** 已保存的宿舍与电表绑定。区分「已保存宿舍」和「已连接电表」：source=manual 时只保存配置。 */
@Serializable
data class MeterBinding(
    val account: String,
    val source: String = SOURCE_MANUAL,
    val meterId: String,
    val campus: String,
    val building: String,
    val unit: String = "",
    val room: String,
    val meterType: String = "空调",
    val unitName: String = "度",
    val boundAt: Long = 0L,
    val version: Int = 1,
) {
    val roomLabel: String
        get() = listOf(campus, building + unit, room).filter { it.isNotBlank() }.joinToString(" ")

    companion object {
        const val SOURCE_MANUAL = "manual"
        const val SOURCE_AUTHORIZED = "authorized"
        const val SOURCE_ELEPAY = "elepay"
    }
}

@Serializable
data class PowerReading(
    val id: String,
    val meterId: String,
    /** 手录时间或本机首次见到该余额的时间，历史版本也写在此字段。 */
    val observedAt: Long,
    /** 本机获取 / 记录时间。 */
    val fetchedAt: Long,
    /** 余量 × 1000。 */
    val valueMilli: Long,
    val unit: String = "度",
    val source: String = "manual",
    val note: String = "",
    val quality: String = QUALITY_OK,
    /** 仅在上游确实提供采集时间时填写。 */
    val sampledAt: Long? = null,
    val version: Int = 1,
) {
    companion object {
        const val QUALITY_OK = "ok"
        const val QUALITY_EXCLUDED = "excluded"
    }
}

/** 充值、赠电、冲正、换表等入账记录；金额与电量不可混算（按单位匹配）。 */
@Serializable
data class PowerAdjustment(
    val id: String,
    val meterId: String,
    val at: Long,
    /** 正数表示入账。 */
    val amountMilli: Long,
    val unit: String = "度",
    val kind: String = "recharge",
    val note: String = "",
    /** manual：手动补录；auto：来自「空调有电了」充值记录。 */
    val source: String = "manual",
)

@Serializable
data class PowerData(
    val binding: MeterBinding? = null,
    val readings: List<PowerReading> = emptyList(),
    val adjustments: List<PowerAdjustment> = emptyList(),
    val reminderEnabled: Boolean = false,
    val lowDaysThreshold: Double = 2.0,
    /** 最近一次自动获取成功的时间。 */
    val lastSyncAt: Long = 0L,
    /** 仅当前账号、当前绑定的连续低余额期间有效。 */
    val lastAlertDay: Long? = null,
    val alertToken: String? = null,
    val ledgerUnavailable: Boolean = false,
    val priorMeters: Map<String, PowerMeterHistory> = emptyMap(),
)

enum class PowerCapability { NOT_OPEN, MANUAL_ONLY, AUTHORIZED }

data class PowerCapabilities(
    val capability: PowerCapability = PowerCapability.NOT_OPEN,
    val canAutoRefresh: Boolean = false,
    val canBind: Boolean = false,
    /** 能否列出社区 / 楼号 / 楼层 / 房间（「空调有电了」自动模式）。 */
    val canBrowseRooms: Boolean = false,
) {
    val connected: Boolean get() = capability == PowerCapability.AUTHORIZED
}

sealed interface PowerBindResult {
    data class Bound(val binding: MeterBinding, val reading: PowerReading) : PowerBindResult
    data class SavedOnly(val binding: MeterBinding, val message: String) : PowerBindResult
    data class Unsupported(val message: String) : PowerBindResult
    data class Failed(val message: String) : PowerBindResult
}

sealed interface PowerFetch {
    data class Ok(val info: PowerRoomInfo, val payments: List<PowerPayRecord>, val ledgerComplete: Boolean = true) : PowerFetch
    data class Failed(val message: String) : PowerFetch
}

/**
 * 电量数据源契约。
 * 公开联网版不枚举宿舍：用户主动导入小程序查询结果，不通过此契约发起匿名查询。
 * demo 版由 DemoPowerProvider 返回虚构数据；旧版手工记录仍然可读。
 */
interface PowerProvider {
    val id: String
    fun capabilities(): PowerCapabilities
    suspend fun communities(): List<PowerCommunity> = emptyList()
    suspend fun floors(buildingId: String): List<PowerFloor> = emptyList()
    suspend fun rooms(floorId: String, query: String = ""): List<PowerRoom> = emptyList()
    suspend fun bind(binding: MeterBinding): PowerBindResult = PowerBindResult.SavedOnly(binding, "已保存宿舍")
    suspend fun fetch(binding: MeterBinding): PowerFetch = PowerFetch.Failed("自动查询未开通")
    suspend fun revoke(binding: MeterBinding) = Unit
}

class UnavailablePowerProvider : PowerProvider {
    override val id: String = "unavailable"
    override fun capabilities() = PowerCapabilities(PowerCapability.NOT_OPEN)
}

class ManualPowerProvider : PowerProvider {
    override val id: String = "manual"
    override fun capabilities() = PowerCapabilities(PowerCapability.MANUAL_ONLY)
}
