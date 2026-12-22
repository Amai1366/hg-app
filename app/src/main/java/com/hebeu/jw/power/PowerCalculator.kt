package com.hebeu.jw.power

import com.hebeu.jw.data.model.SCHOOL_ZONE
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToLong

data class PowerEstimate(
    val latest: PowerReading? = null,
    val remainingMilli: Long? = null,
    val unit: String = "度",
    val windowDays: Int? = null,
    val validDays: Int = 0,
    val spanHours: Double = 0.0,
    val consumptionMilli: Long = 0L,
    val dailyAvgMilli: Long? = null,
    val daysLeft: Double? = null,
    val stale: Boolean = false,
    val zero: Boolean = false,
    val low: Boolean = false,
    val excludedSegments: Int = 0,
    val reason: String? = null,
) {
    val basedOnQueries: Boolean get() = latest?.source == PowerAutoMerge.SOURCE_AUTO && latest.sampledAt == null
    val hasPrediction: Boolean get() = daysLeft != null && reason == null
}

object PowerCalculator {
    const val STALE_AFTER_MS = 24L * 3600 * 1000
    const val MAX_GAP_MS = 48L * 3600 * 1000
    private const val DAY_MS = 24L * 3600 * 1000
    private const val HOUR_MS = 3600_000.0
    private const val MIN_DAILY_MILLI = 10L
    const val LOW_DAYS_DEFAULT = 2.0

    fun estimate(data: PowerData, now: Long): PowerEstimate {
        val full = estimate(data.readings, data.adjustments, now, data.lowDaysThreshold)
        if (!data.ledgerUnavailable) return full
        return PowerEstimate(latest = full.latest, remainingMilli = full.remainingMilli, unit = full.unit,
            stale = full.stale, zero = full.zero, reason = "充值明细未核对，暂停天数估算")
    }

    /**
     * 预测规则（对应开发方案 4.3）：
     * - 优先最近 7 天，样本不足扩大到 30 天并标记窗口；
     * - 至少 3 个有效消耗日且有效跨度不少于 72 小时；
     * - 相邻净消耗 = 前次余量 + 区间内同单位入账 − 本次余量；净消耗为负或跨度超过 48 小时排除该段；
     * - 最新读数超过 24 小时视为过期并暂停预测。
     */
    fun estimate(
        readings: List<PowerReading>,
        adjustments: List<PowerAdjustment>,
        now: Long,
        lowDaysThreshold: Double = LOW_DAYS_DEFAULT,
    ): PowerEstimate {
        val ordered = readings
            .filter { it.observedAt <= now + 60_000L && it.quality != PowerReading.QUALITY_EXCLUDED }
            .sortedWith(compareBy<PowerReading> { it.observedAt }.thenByDescending { it.version }.thenByDescending { it.fetchedAt })
            .distinctBy { it.observedAt }
        // 旧缓存每 6 小时可能有一条相同余额，不能把这些查询误计为观测样本。
        val cleaned = mutableListOf<PowerReading>()
        for (reading in ordered) {
            val previous = cleaned.lastOrNull()
            if (reading.source == PowerAutoMerge.SOURCE_AUTO && previous?.source == reading.source &&
                previous.meterId == reading.meterId && previous.unit == reading.unit && previous.valueMilli == reading.valueMilli
            ) {
                cleaned[cleaned.lastIndex] = previous.copy(fetchedAt = reading.fetchedAt, sampledAt = reading.sampledAt ?: previous.sampledAt)
            } else {
                cleaned += reading
            }
        }
        val latest = cleaned.lastOrNull() ?: return PowerEstimate(reason = "暂未获取读数")
        val unit = latest.unit.ifBlank { "度" }
        val remaining = latest.valueMilli
        val observation = latest.sampledAt ?: latest.observedAt
        if (now - observation > STALE_AFTER_MS) {
            return PowerEstimate(
                latest = latest, remainingMilli = remaining, unit = unit, stale = true,
                reason = if (latest.source == PowerAutoMerge.SOURCE_AUTO) "超过 24 小时没有新的读数，暂不估算"
                    else "上次读数已超过 24 小时，请更新读数",
            )
        }
        val creditsForMeter = adjustments.filter { it.meterId == latest.meterId && it.unit == unit }
            .distinctBy { it.id }
        if (latest.source == PowerAutoMerge.SOURCE_AUTO && creditsForMeter.any { it.at > observation && it.at <= now }) {
            return PowerEstimate(
                latest = latest, remainingMilli = remaining, unit = unit, stale = true,
                reason = "充值后尚未取得新读数，暂不估算",
            )
        }
        if (remaining <= 0L) {
            return PowerEstimate(
                latest = latest, remainingMilli = remaining, unit = unit,
                zero = true, daysLeft = 0.0, dailyAvgMilli = 0L,
            )
        }

        var lastAttempt = PowerEstimate(latest = latest, remainingMilli = remaining, unit = unit)
        for (windowDays in listOf(7, 30)) {
            val start = now - windowDays * DAY_MS
            val window = cleaned.filter {
                it.meterId == latest.meterId && it.unit == unit && it.source == latest.source &&
                    (it.sampledAt == null) == (latest.sampledAt == null) &&
                    (it.sampledAt ?: it.observedAt) in start..now
            }
            var total = 0L
            var span = 0.0
            var excluded = 0
            val days = HashSet<Long>()
            for (i in 1 until window.size) {
                val prev = window[i - 1]
                val cur = window[i]
                val from = prev.sampledAt ?: prev.observedAt
                val to = cur.sampledAt ?: cur.observedAt
                val dt = to - from
                if (dt <= 0L || dt > MAX_GAP_MS) {
                    excluded++
                    continue
                }
                val credits = creditsForMeter
                    .filter { it.at > from && it.at <= to }
                    .sumOf { it.amountMilli }
                val net = prev.valueMilli + credits - cur.valueMilli
                if (net < 0L) {
                    excluded++
                    continue
                }
                total += net
                span += dt / HOUR_MS
                if (net > 0L) days += Instant.ofEpochMilli(to).atZone(SCHOOL_ZONE).toLocalDate().toEpochDay()
            }
            val dailyAvg = if (span > 0.0) (total / span * 24.0).roundToLong() else null
            lastAttempt = PowerEstimate(
                latest = latest, remainingMilli = remaining, unit = unit, windowDays = windowDays,
                validDays = days.size, spanHours = span, consumptionMilli = total,
                dailyAvgMilli = dailyAvg, excludedSegments = excluded,
            )
            if (days.size >= 3 && span >= 72.0) {
                if (dailyAvg == null || dailyAvg < MIN_DAILY_MILLI) {
                    return lastAttempt.copy(reason = "近期用量过低，暂不估算")
                }
                val daysLeft = remaining.toDouble() / dailyAvg.toDouble()
                return lastAttempt.copy(
                    daysLeft = daysLeft,
                    low = daysLeft <= lowDaysThreshold,
                    reason = null,
                )
            }
        }
        return lastAttempt.copy(reason = "有效读数不足（至少 3 个有效消耗日且跨度不少于 72 小时），暂不估算")
    }
}

/** 天数显示：小于 1 天显示「不足 1 天」，其余保留一位小数。 */
fun formatDaysLeft(days: Double?): String? = when {
    days == null -> null
    days < 1.0 -> "不足 1 天"
    else -> String.format(Locale.CHINA, "%.1f 天", days)
}

fun estimateShortText(estimate: PowerEstimate): String = when {
    estimate.stale -> "读数已过期"
    estimate.zero -> if (estimate.remainingMilli == 0L) "余额为 0" else "余量已用尽"
    estimate.hasPrediction && estimate.basedOnQueries -> "按查询快照估算约 " + formatDaysLeft(estimate.daysLeft)
    estimate.hasPrediction -> "约 " + formatDaysLeft(estimate.daysLeft)
    estimate.reason != null -> estimate.reason
    else -> "暂不估算"
}
