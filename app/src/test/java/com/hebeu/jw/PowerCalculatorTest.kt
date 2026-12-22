package com.hebeu.jw

import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.power.PowerAdjustment
import com.hebeu.jw.power.PowerCalculator
import com.hebeu.jw.power.PowerReading
import com.hebeu.jw.power.estimateShortText
import com.hebeu.jw.power.formatDaysLeft
import com.hebeu.jw.power.formatMilli
import com.hebeu.jw.power.parseMilli
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 对应开发方案 4.3 的五个演算样例与边界。 */
class PowerCalculatorTest {
    private val zone = SCHOOL_ZONE
    private fun at(day: LocalDate, hour: Int, minute: Int = 0): Long =
        day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    private val day0 = LocalDate.of(2026, 12, 18)
    private fun reading(day: LocalDate, hour: Int, valueMilli: Long, unit: String = "度", id: String = "$day-$hour-$valueMilli", version: Int = 1) =
        PowerReading(id = id, meterId = "m1", observedAt = at(day, hour), fetchedAt = at(day, hour) + 60_000, valueMilli = valueMilli, unit = unit, version = version)

    @Test fun fourDaysSameTimeGiveThreeDaysLeft() {
        val readings = listOf(
            reading(day0, 8, 24000), reading(day0.plusDays(1), 8, 20000),
            reading(day0.plusDays(2), 8, 16000), reading(day0.plusDays(3), 8, 12000),
        )
        val now = at(day0.plusDays(3), 9)
        val est = PowerCalculator.estimate(readings, emptyList(), now)
        assertEquals(7, est.windowDays)
        assertEquals(3, est.validDays)
        assertEquals(72.0, est.spanHours, 0.001)
        assertEquals(12000L, est.consumptionMilli)
        assertEquals(4000L, est.dailyAvgMilli)
        assertEquals(3.0, est.daysLeft!!, 0.001)
        assertTrue(est.hasPrediction)
        assertEquals("约 3.0 天", estimateShortText(est))
        assertEquals("3.0 天", formatDaysLeft(est.daysLeft))
    }

    @Test fun rechargeExplainsRiseAndKeepsDailyAverage() {
        val readings = listOf(
            reading(day0, 8, 24000), reading(day0.plusDays(1), 8, 20000),
            reading(day0.plusDays(2), 8, 16000), reading(day0.plusDays(3), 8, 22000),
        )
        val credit = PowerAdjustment("a1", "m1", at(day0.plusDays(2), 12), 10000, "度")
        val est = PowerCalculator.estimate(readings, listOf(credit), at(day0.plusDays(3), 9))
        assertEquals(0, est.excludedSegments)
        assertEquals(12000L, est.consumptionMilli)
        assertEquals(4000L, est.dailyAvgMilli)
        assertEquals(5.5, est.daysLeft!!, 0.001)
    }

    @Test fun riseWithoutCreditIsExcludedAndNoPrediction() {
        val readings = listOf(reading(day0, 8, 16000), reading(day0.plusDays(1), 8, 22000))
        val est = PowerCalculator.estimate(readings, emptyList(), at(day0.plusDays(1), 9))
        assertEquals(1, est.excludedSegments)
        assertEquals(0, est.validDays)
        assertNull(est.daysLeft)
        assertFalse(est.hasPrediction)
        assertTrue(est.reason!!.contains("有效读数不足"))
    }

    @Test fun repeatedRefreshWithSameObservationTimeDoesNotAddPoints() {
        val base = listOf(
            reading(day0, 8, 24000), reading(day0.plusDays(1), 8, 20000),
            reading(day0.plusDays(2), 8, 16000), reading(day0.plusDays(3), 8, 12000),
        )
        val spam = base.flatMap { r -> List(10) { r.copy(id = r.id + "-$it", fetchedAt = r.fetchedAt + it * 1000L, version = it + 1) } }
        val est = PowerCalculator.estimate(spam, emptyList(), at(day0.plusDays(3), 9))
        assertEquals(3, est.validDays)
        assertEquals(12000L, est.consumptionMilli)
        assertEquals(3.0, est.daysLeft!!, 0.001)
        val single = PowerCalculator.estimate(listOf(base.last()), emptyList(), at(day0.plusDays(3), 9))
        assertNull(single.daysLeft)
    }

    @Test fun moneyUnitNeverMixesWithKwhAdjustments() {
        val readings = listOf(
            reading(day0, 8, 24600, "元"), reading(day0.plusDays(1), 8, 20600, "元"),
            reading(day0.plusDays(2), 8, 16600, "元"), reading(day0.plusDays(3), 8, 12600, "元"),
        )
        val kwhCredit = PowerAdjustment("a1", "m1", at(day0.plusDays(2), 12), 80000, "度")
        val est = PowerCalculator.estimate(readings, listOf(kwhCredit), at(day0.plusDays(3), 9))
        assertEquals("元", est.unit)
        assertEquals(4000L, est.dailyAvgMilli)
        assertEquals(3.15, est.daysLeft!!, 0.001)
        assertEquals("12.6", formatMilli(12600))
        assertEquals(12600L, parseMilli("12.6"))
        assertNull(parseMilli("-1"))
        assertNull(parseMilli("abc"))
    }

    @Test fun staleReadingPausesPredictionAndZeroIsActualState() {
        val readings = listOf(
            reading(day0, 8, 24000), reading(day0.plusDays(1), 8, 20000),
            reading(day0.plusDays(2), 8, 16000), reading(day0.plusDays(3), 8, 12000),
        )
        val stale = PowerCalculator.estimate(readings, emptyList(), at(day0.plusDays(4), 9))
        assertTrue(stale.stale)
        assertNull(stale.daysLeft)
        assertTrue(stale.reason!!.contains("超过 24 小时"))
        val zero = PowerCalculator.estimate(listOf(reading(day0, 8, 0)), emptyList(), at(day0, 9))
        assertTrue(zero.zero)
        assertEquals(0.0, zero.daysLeft!!, 0.001)
        assertEquals("余额为 0", estimateShortText(zero))
    }

    @Test fun legacyDuplicateQueriesDoNotExtendValidityOrHidePendingCredit() {
        val initial = reading(day0, 8, 4000, "元").copy(source = "auto")
        val later = at(day0.plusDays(2), 8)
        val unchanged = initial.copy(observedAt = later, fetchedAt = later)
        val stale = PowerCalculator.estimate(listOf(initial, unchanged), emptyList(), later)
        assertTrue(stale.stale)
        assertEquals(initial.observedAt, stale.latest?.observedAt)
        assertEquals(later, stale.latest?.fetchedAt)
        assertNull(stale.daysLeft)
        val pending = PowerAdjustment("credit", "m1", at(day0, 9), 10000, "元")
        val result = PowerCalculator.estimate(listOf(initial), listOf(pending), at(day0, 10))
        assertTrue(result.stale)
        assertTrue(result.reason!!.contains("充值"))
    }

    @Test fun querySnapshotsLabelTheirBasisAndCountEachRechargeOnce() {
        val samples = listOf(24000L, 20000L, 16000L, 22000L).mapIndexed { index, amount ->
            reading(day0.plusDays(index.toLong()), 8, amount, "元").copy(source = "auto")
        }
        val credit = PowerAdjustment("credit", "m1", at(day0.plusDays(2), 11), 10000, "元")
        val now = at(day0.plusDays(3), 9)
        val result = PowerCalculator.estimate(samples, listOf(credit, credit), now)
        assertEquals(3, result.validDays)
        assertEquals(4000L, result.dailyAvgMilli)
        assertTrue(estimateShortText(result).contains("查询快照"))
        val oldSample = samples.last().copy(sampledAt = at(day0, 8), fetchedAt = now)
        assertTrue(PowerCalculator.estimate(listOf(oldSample), emptyList(), now).stale)
    }

    @Test fun lowFlagAndShortSpanNeedThirtyDayWindow() {
        val readings = listOf(
            reading(day0, 8, 24000), reading(day0.plusDays(1), 8, 20000),
            reading(day0.plusDays(2), 8, 16000), reading(day0.plusDays(3), 8, 12000),
        )
        val low = PowerCalculator.estimate(readings, emptyList(), at(day0.plusDays(3), 9), lowDaysThreshold = 4.0)
        assertTrue(low.low)
        val short = listOf(
            reading(day0, 8, 12000), reading(day0, 20, 11000),
            reading(day0.plusDays(1), 8, 10000), reading(day0.plusDays(1), 20, 9000),
        )
        val est = PowerCalculator.estimate(short, emptyList(), at(day0.plusDays(1), 21))
        assertNotNull(est.reason)
        assertNull(est.daysLeft)
    }
}
