package com.hebeu.jw.power

import java.text.Normalizer
import java.util.UUID
import kotlinx.serialization.Serializable

/** Only information that the user has chosen from their own mini-program result is retained. */
data class PowerResult(val room: String, val valueMilli: Long, val unit: String) {
    val meterId: String get() = "result-" + UUID.nameUUIDFromBytes((room + "|" + unit).toByteArray(Charsets.UTF_8))
}

object PowerResultImport {
    const val SOURCE = "mini_program_result"
    private val roomLine = Regex("""^(?:宿舍(?:编号|号|名称)?|房间(?:编号|号|名称)?|寝室(?:号)?|房号|用电房间)\s*[:：]?\s*(.*)$""")
    private val balanceLine = Regex("""^(?:当前|最新|空调|账户|电费账户|电费)?(余额|余电|剩余电量|剩余金额|剩余电费|剩余余额|电费余额|剩余可用金额)\s*(?:[(](元|度|kWh)[)])?\s*[:：]?\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val money = Regex("""^([¥￥])?\s*(-?(?:\d{1,3}(?:,\d{3})+|\d{1,8})(?:\.\d{1,3})?)\s*(元|度|kWh)?$""", RegexOption.IGNORE_CASE)
    private val roomValue = Regex("""^[\u3400-\u9fffA-Za-z0-9][\u3400-\u9fffA-Za-z0-9()#·－_\- ]{0,47}$""")

    private fun goodRoom(s: String): Boolean = roomValue.matches(s) && s.any { it in '0'..'9' } &&
        listOf("余额","充值","电费","金额","元","余电").none { it in s }

    /** Fail closed: no room, missing amount, competing balances, and recharge options are not readings. */
    fun parse(raw: String): List<PowerResult> {
        if (raw.isBlank() || raw.length > 16000) return emptyList()
        val text = Normalizer.normalize(raw.trim(), Normalizer.Form.NFKC)
        if (text.startsWith("{")) {
            val info = ElepayJson.parseRoomInfo(text) ?: return emptyList()
            val room = listOf(info.shequ, info.louhao, info.fangjianhao).map(String::trim).filter(String::isNotEmpty).joinToString(" ")
            if (!goodRoom(room) || info.fangjianhao.isBlank() || info.roomId.isBlank()) return emptyList()
            return listOf(PowerResult(room, info.balanceMilli, info.unitName))
        }
        // Strip spaces between Han characters inserted by local OCR. Never join digits.
        val lines = text.replace(Regex("""(?<=[\u3400-\u9fff])[ \t]+(?=[\u3400-\u9fff])"""), "")
            .lines().map(String::trim).filter(String::isNotEmpty)
        val found = mutableListOf<PowerResult>()
        var room: String? = null
        val balances = mutableSetOf<Pair<Long, String>>()
        fun flush() {
            val sole = balances.singleOrNull()
            if (sole != null && room != null) found += PowerResult(room!!, sole.first, sole.second)
            balances.clear()
        }
        var i = 0
        while (i < lines.size) {
            val s = lines[i++]
            val r = roomLine.matchEntire(s)
            if (r != null) {
                if (room != null) flush()
                val inline = r.groupValues[1].trim()
                val next = lines.getOrNull(i).orEmpty()
                val candidate = if (inline.isBlank() && goodRoom(next)) { i++; next } else inline
                room = candidate.takeIf(::goodRoom)
                if (room == null) return emptyList()
                continue
            }
            val b = balanceLine.matchEntire(s) ?: continue
            val inline = b.groupValues[3].trim()
            val amount = if (inline.isBlank()) lines.getOrNull(i).orEmpty() else inline
            val m = money.matchEntire(amount) ?: return emptyList()
            if (inline.isBlank()) i++
            val value = parseBalanceMilli(m.groupValues[2]) ?: return emptyList()
            val units = listOf(b.groupValues[2], m.groupValues[3], if (m.groupValues[1].isNotBlank()) "元" else "")
                .filter(String::isNotBlank).map { if (it.equals("kWh", true)) "度" else it }.distinct()
            if (units.size > 1) return emptyList()
            balances += value to (units.singleOrNull() ?: if (b.groupValues[1] in listOf("余电","剩余电量")) "度" else "元")
        }
        flush()
        return found.distinct().groupBy { it.room }.values.mapNotNull { it.singleOrNull() }
    }

    /** 当前绑定来自「空调有电了」自动查询时，导入结果会把它改为静态记录，保存前需要确认。 */
    fun replacesAutoBinding(binding: MeterBinding?): Boolean = binding?.source == MeterBinding.SOURCE_ELEPAY

    /** Keep the previous meter's readings intact; never mix units, users, rooms or recharge ledgers. */
    fun apply(data: PowerData, account: String, result: PowerResult, now: Long): PowerData? {
        if (account.isBlank() || data.binding?.account?.let { it != account } == true || !goodRoom(result.room) || result.unit !in setOf("元", "度")) return null
        val key = result.meterId
        val old = data.binding
        val stash = data.priorMeters.toMutableMap()
        if (old != null && old.meterId != key) stash[old.meterId] = PowerMeterHistory(old, data.readings, data.adjustments, data.ledgerUnavailable)
        val archived = stash.remove(key)
        val prev = if (old?.meterId == key) data.readings else archived?.readings.orEmpty()
        val ledger = if (old?.meterId == key) data.adjustments else archived?.adjustments.orEmpty()
        val latest = prev.maxByOrNull { it.observedAt }
        val updated = if (latest?.source == SOURCE && latest.valueMilli == result.valueMilli) {
            prev.map { if (it.id == latest.id) it.copy(fetchedAt = now) else it }
        } else prev + PowerReading("result-" + UUID.randomUUID(), key, now, now, result.valueMilli, result.unit, SOURCE, "小程序查询结果")
        val binding = if (old?.meterId == key) old else archived?.binding ?: MeterBinding(
            account, SOURCE, key, "", "", room = result.room, unitName = result.unit, boundAt = now,
        )
        return data.copy(binding = binding, readings = updated, adjustments = ledger, lastSyncAt = 0L,
            ledgerUnavailable = true, priorMeters = stash, alertToken = null, lastAlertDay = null)
    }
}

@Serializable
data class PowerMeterHistory(val binding: MeterBinding, val readings: List<PowerReading>,
    val adjustments: List<PowerAdjustment>, val ledgerUnavailable: Boolean = false)
