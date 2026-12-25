package com.hebeu.jw.power

import com.hebeu.jw.data.model.SCHOOL_ZONE
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 「空调有电了」小程序里的社区 → 楼号 → 楼层 → 房间层级。 */
data class PowerCommunity(val id: String, val name: String, val buildings: List<PowerBuilding>)
data class PowerBuilding(val id: String, val name: String)
data class PowerFloor(val id: String, val name: String)
data class PowerRoom(val id: String, val name: String, val code: String = "")

/** 房间信息：余额单位为元；离线演示复用同一结构。 */
data class PowerRoomInfo(
    val roomId: String,
    val balanceMilli: Long,
    val unitName: String = "元",
    val rechargeOptions: List<String> = emptyList(),
    val state: Int = 1,
    val shequ: String = "",
    val louhao: String = "",
    val fangjianhao: String = "",
    val code: String = "",
    val sampledAt: Long? = null,
)

/** 一条充值记录。 */
data class PowerPayRecord(
    val moneyMilli: Long,
    val at: Long,
    val timeText: String = "",
    val roomText: String = "",
)

const val POWER_SOURCE_NAME = "空调有电了"
const val POWER_SOURCE_NOTE = "读数由「空调有电了」系统不定时采集，非实时值，仅供参考"
const val POWER_MINI_PROGRAM_LINK = "#小程序://空调有电了/NGDjZFJYMK9psRt"

/** 允许负号与千分位的余额解析，结果以千分之一为单位。 */
fun parseBalanceMilli(raw: String): Long? {
    val s = raw.trim().replace(",", "")
    if (s.isEmpty() || s.length > 16) return null
    return runCatching {
        BigDecimal(s).movePointRight(3).setScale(0, RoundingMode.HALF_UP).longValueExact()
    }.getOrNull()
}

/** 解析小程序充值记录时间（北京时间，yyyy-MM-dd HH:mm）。 */
fun parseSchoolDateTime(text: String): Long? = runCatching {
    LocalDateTime.parse(text.trim(), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US))
        .atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
}.getOrNull()

/** 离线示例及导入结果的 JSON 解析。 */
object ElepayJson {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun root(raw: String): JsonObject? = runCatching {
        json.parseToJsonElement(raw) as? JsonObject
    }.getOrNull()

    private fun JsonObject.str(name: String): String {
        val e = this[name] ?: return ""
        return if (e is JsonPrimitive) e.content else ""
    }

    private fun JsonObject.arr(name: String): List<JsonObject> =
        (this[name] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

    fun errorMessage(raw: String): String? {
        val obj = root(raw) ?: return null
        return obj.str("error").takeIf { it.isNotBlank() }
    }

    fun parseCommunities(raw: String): List<PowerCommunity>? {
        val obj = root(raw) ?: return null
        if (obj.str("code") != "0") return null
        return obj.arr("data").mapNotNull { item ->
            val shequ = item["shequ"] as? JsonObject ?: return@mapNotNull null
            val buildings = item.arr("louhaolist").mapNotNull { b ->
                val id = b.str("id")
                val name = b.str("name")
                if (id.isBlank() || name.isBlank()) null else PowerBuilding(id, name)
            }
            PowerCommunity(shequ.str("id"), shequ.str("name"), buildings)
        }
    }

    fun parseFloors(raw: String): List<PowerFloor>? {
        val obj = root(raw) ?: return null
        if (obj.str("code") != "0") return null
        return obj.arr("data").mapNotNull { item ->
            val id = item.str("id")
            val name = item.str("name")
            if (id.isBlank() || name.isBlank()) null else PowerFloor(id, name)
        }
    }

    fun parseRooms(raw: String): List<PowerRoom>? {
        val obj = root(raw) ?: return null
        if (obj.str("code") != "0") return null
        return obj.arr("data").mapNotNull { item ->
            val id = item.str("id")
            val name = item.str("name")
            if (id.isBlank() || name.isBlank()) null else PowerRoom(id, name, item.str("bind_shihuicode"))
        }
    }

    fun parseRoomInfo(raw: String): PowerRoomInfo? {
        val obj = root(raw) ?: return null
        if (obj.str("code") != "0") return null
        val data = obj["data"] as? JsonObject ?: return null
        val balance = parseBalanceMilli(data.str("balance")) ?: return null
        val sushe = data["sushe"] as? JsonObject
        val options = (data["rechargelist"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
        return PowerRoomInfo(
            roomId = sushe?.str("id").orEmpty(),
            balanceMilli = balance,
            unitName = "元",
            rechargeOptions = options,
            state = sushe?.str("state")?.toIntOrNull() ?: 1,
            shequ = sushe?.str("shequ").orEmpty(),
            louhao = sushe?.str("louhao").orEmpty(),
            fangjianhao = sushe?.str("fangjianhao").orEmpty(),
            code = sushe?.str("code").orEmpty(),
        )
    }

    data class Ledger(val entries: List<PowerPayRecord>, val complete: Boolean)

    fun parsePayList(raw: String): List<PowerPayRecord>? = parseLedger(raw)?.entries

    fun parseLedger(raw: String): Ledger? {
        val obj = root(raw) ?: return null
        if (obj.str("code") != "0") return null
        val rows = obj["data"] as? JsonArray ?: return null
        val parsed = rows.mapNotNull { row ->
            val item = row as? JsonObject ?: return@mapNotNull null
            val money = parseBalanceMilli(item.str("money")) ?: return@mapNotNull null
            val timeText = item.str("time")
            val at = parseSchoolDateTime(timeText) ?: return@mapNotNull null
            PowerPayRecord(money, at, timeText, item.str("sushe"))
        }.sortedByDescending { it.at }
        return Ledger(parsed, parsed.size == rows.size)
    }
}

/** 自动读数与充值记录合并规则（纯函数，可单测）。 */
object PowerAutoMerge {
    private const val MAX_READINGS = 300
    /** 余额不高于 5 元即视为偏低（即使还没有足够历史估算天数）。 */
    const val LOW_BALANCE_MILLI = 5000L

    fun bindingFromRoom(
        account: String,
        community: PowerCommunity,
        building: PowerBuilding,
        floor: PowerFloor,
        room: PowerRoom,
        now: Long,
    ): MeterBinding = MeterBinding(
        account = account,
        source = MeterBinding.SOURCE_ELEPAY,
        meterId = room.id,
        campus = community.name,
        building = building.name,
        unit = floor.name,
        room = room.name,
        meterType = "空调",
        unitName = "元",
        boundAt = now,
        version = 1,
    )

    /**
     * 把一次自动获取结果合并进本地数据：
     * - 自动读数仅在余额变化时新增，保留最多 300 条；
     * - 充值记录转为入账（同时间同金额去重），手动入账保留；
     * - 其他房间的旧读数/入账不混入。
     */
    fun applyFetch(
        data: PowerData,
        binding: MeterBinding,
        info: PowerRoomInfo,
        payments: List<PowerPayRecord>,
        now: Long,
    ): PowerData {
        if (data.binding != binding || info.roomId != binding.meterId || now < data.lastSyncAt) return data
        val readings = data.readings.filter { it.meterId == binding.meterId }.toMutableList()
        val index = readings.indexOfLast { it.source == SOURCE_AUTO }
        val latest = readings.getOrNull(index)
        if (latest != null && latest.valueMilli == info.balanceMilli) {
            readings[index] = latest.copy(fetchedAt = now, sampledAt = info.sampledAt ?: latest.sampledAt)
        } else {
            // 同一毫秒内完成的两次请求只保留后一次，避免相同时间的旧值被当作最新值。
            if (latest?.observedAt == now) readings.removeAt(index)
            readings += PowerReading(
                id = "auto-$now", meterId = binding.meterId, observedAt = now, fetchedAt = now,
                valueMilli = info.balanceMilli, unit = "元", source = SOURCE_AUTO,
                sampledAt = info.sampledAt, note = "自动获取",
            )
        }
        val keptReadings = readings.sortedBy { it.observedAt }.takeLast(MAX_READINGS)

        // 充值接口可能独立超时或只返回最近一页，保留已确认的同表入账。
        val previous = data.adjustments.filter { it.meterId == binding.meterId }
        val autoAdjustments = payments.map { record ->
            PowerAdjustment(
                id = "pay-" + Integer.toHexString((record.at.toString() + ":" + record.moneyMilli + ":" + binding.meterId).hashCode()),
                meterId = binding.meterId,
                at = record.at,
                amountMilli = record.moneyMilli,
                unit = "元",
                kind = "recharge",
                note = "充值记录",
                source = SOURCE_AUTO,
            )
        }
        val adjustments = (previous + autoAdjustments).distinctBy { it.id }.sortedBy { it.at }

        return data.copy(readings = keptReadings, adjustments = adjustments, lastSyncAt = now)
    }

    fun isLow(estimate: PowerEstimate, binding: MeterBinding? = null): Boolean {
        if (estimate.stale) return false
        if (estimate.zero || estimate.low) return true
        val remaining = estimate.remainingMilli ?: return false
        return (binding == null || binding.unitName == "元") && remaining <= LOW_BALANCE_MILLI
    }

    /** 学校时区 08:00（含）至 22:30（不含），仍在低位时每日最多发一次。 */
    fun alertDay(now: Long, lastAlertDay: Long?): Long? {
        val local = Instant.ofEpochMilli(now).atZone(SCHOOL_ZONE)
        val time = local.toLocalTime()
        if (time < LocalTime.of(8, 0) || time >= LocalTime.of(22, 30)) return null
        val day = local.toLocalDate().toEpochDay()
        return day.takeIf { lastAlertDay == null || day > lastAlertDay }
    }

    const val SOURCE_AUTO = "auto"
    const val SOURCE_MANUAL = "manual"
}
