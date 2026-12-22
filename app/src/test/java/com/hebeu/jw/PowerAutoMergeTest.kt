package com.hebeu.jw

import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.power.ManualPowerProvider
import com.hebeu.jw.power.MeterBinding
import com.hebeu.jw.power.PowerAdjustment
import com.hebeu.jw.power.PowerAutoMerge
import com.hebeu.jw.power.PowerBuilding
import com.hebeu.jw.power.PowerCapabilities
import com.hebeu.jw.power.PowerCommunity
import com.hebeu.jw.power.PowerController
import com.hebeu.jw.power.PowerData
import com.hebeu.jw.power.PowerEstimate
import com.hebeu.jw.power.PowerFetch
import com.hebeu.jw.power.PowerFloor
import com.hebeu.jw.power.PowerPayRecord
import com.hebeu.jw.power.PowerProvider
import com.hebeu.jw.power.PowerReading
import com.hebeu.jw.power.PowerRoom
import com.hebeu.jw.power.PowerRoomInfo
import com.hebeu.jw.power.PowerStorage
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerAutoMergeTest {
    private val community = PowerCommunity("fixture-community", "样例社区", listOf(PowerBuilding("fixture-building", "示例楼")))
    private val building = PowerBuilding("fixture-building", "示例楼")
    private val floor = PowerFloor("fixture-floor", "样例层")
    private val room = PowerRoom("fixture-room-a", "演示室甲", "DEMO-A")
    private val binding = PowerAutoMerge.bindingFromRoom("demo", community, building, floor, room, 1000L)
    private val info = PowerRoomInfo("fixture-room-a", 8750L, "元", state = 1, shequ = "样例社区", louhao = "示例楼", fangjianhao = "演示室甲", code = "DEMO-A")
    private val pay = PowerPayRecord(13000L, 981_144_300_000L, "2001-02-03 04:05")

    @Test fun bootRestoreRequiresUnblockedMatchingStoredOwnerAndLiveBinding() {
        fun allowed(owner: String?, meter: MeterBinding?, blocked: Boolean = false) =
            com.hebeu.jw.power.canRestorePowerSync("demo", owner, meter, blocked)
        assertTrue(allowed("demo", binding))
        assertFalse(allowed("other", binding))
        assertFalse(allowed("demo", binding.copy(account = "another")))
        assertFalse(allowed("demo", binding, blocked = true))
        assertFalse(allowed("demo", binding.copy(source = MeterBinding.SOURCE_MANUAL)))
    }

    @Test fun bindingFromRoomUsesElepaySourceAndYuan() {
        assertEquals("elepay", binding.source)
        assertEquals("fixture-room-a", binding.meterId)
        assertEquals("样例社区", binding.campus)
        assertEquals("示例楼", binding.building)
        assertEquals("样例层", binding.unit)
        assertEquals("演示室甲", binding.room)
        assertEquals("元", binding.unitName)
        assertEquals("样例社区 示例楼样例层 演示室甲", binding.roomLabel)
    }

    @Test fun firstFetchAddsAutoReadingAndImportsPayments() {
        val data = PowerData(binding = binding)
        val merged = PowerAutoMerge.applyFetch(data, binding, info, listOf(pay), 5_000L)
        assertEquals(1, merged.readings.size)
        val reading = merged.readings.single()
        assertEquals(8750L, reading.valueMilli)
        assertEquals("元", reading.unit)
        assertEquals("auto", reading.source)
        assertEquals(5_000L, reading.observedAt)
        assertEquals(1, merged.adjustments.size)
        val adj = merged.adjustments.single()
        assertEquals(13000L, adj.amountMilli)
        assertEquals("元", adj.unit)
        assertEquals("auto", adj.source)
        assertTrue(adj.id.startsWith("pay-"))
    }

    @Test fun unchangedBalanceDoesNotCreateNewObservations() {
        val first = PowerAutoMerge.applyFetch(PowerData(binding = binding), binding, info, emptyList(), 5_000L)
        val second = PowerAutoMerge.applyFetch(first, binding, info, emptyList(), 5_000L + 3_600_000L)
        assertEquals(1, second.readings.size)
        assertEquals(5_000L, second.readings.single().observedAt)
        assertEquals(5_000L + 3_600_000L, second.readings.single().fetchedAt)
        val afterWindow = PowerAutoMerge.applyFetch(second, binding, info, emptyList(), 5_000L + 7 * 3_600_000L)
        assertEquals(1, afterWindow.readings.size)
        assertEquals(5_000L, afterWindow.readings.single().observedAt)
        assertEquals(null, afterWindow.readings.single().sampledAt)
        assertEquals(afterWindow.lastSyncAt, afterWindow.readings.single().fetchedAt)
        val changed = PowerAutoMerge.applyFetch(first, binding, info.copy(balanceMilli = 50000L), emptyList(), 5_000L + 600_000L)
        val sameInstant = PowerAutoMerge.applyFetch(first, binding, info.copy(balanceMilli = 50000L), emptyList(), 5_000L)
        assertEquals(50000L, sameInstant.readings.single().valueMilli)
        assertEquals(2, changed.readings.size)
        assertEquals(50000L, changed.readings.last().valueMilli)
    }

    @Test fun repeatedPaymentsAreDedupedAndManualAdjustmentKept() {
        val manual = PowerAdjustment("manual-1", "fixture-room-a", 1_600_000_000_000L, 5000L, "元", "recharge", "手动补录", "manual")
        val data = PowerData(binding = binding, adjustments = listOf(manual))
        val once = PowerAutoMerge.applyFetch(data, binding, info, listOf(pay), 5_000L)
        val twice = PowerAutoMerge.applyFetch(once, binding, info, listOf(pay, pay.copy(moneyMilli = 10000L)), 6_000L)
        assertEquals(3, twice.adjustments.size)
        val missingPage = PowerAutoMerge.applyFetch(twice, binding, info, emptyList(), 7_000L)
        assertEquals(twice.adjustments, missingPage.adjustments)
        assertEquals(twice, PowerAutoMerge.applyFetch(twice, binding, info.copy(roomId = "B"), emptyList(), 7_000L))
        assertEquals(twice, PowerAutoMerge.applyFetch(twice, binding, info, emptyList(), 4_000L))
        assertEquals(1, twice.adjustments.count { it.source == "manual" })
        assertEquals(2, twice.adjustments.count { it.source == "auto" })
        assertTrue(twice.adjustments.zipWithNext().all { (a, b) -> a.at <= b.at })
    }

    @Test fun readingsFromOtherRoomsAreDropped() {
        val old = PowerReading("old", "other-room", 4_000L, 4_000L, 10000L, "元", "auto")
        val data = PowerData(binding = binding, readings = listOf(old))
        val merged = PowerAutoMerge.applyFetch(data, binding, info, emptyList(), 5_000L)
        assertEquals(1, merged.readings.size)
        assertEquals("fixture-room-a", merged.readings.single().meterId)
    }

    private fun time(day: Int, hour: Int, minute: Int = 0) =
        LocalDate.of(2026, 12, day).atTime(hour, minute).atZone(SCHOOL_ZONE).toInstant().toEpochMilli()

    private class MemoryStore : PowerStorage {
        private val data = mutableMapOf<String, PowerData>()
        private var sync: String? = null
        override fun load(account: String) = data[account] ?: PowerData()
        override fun save(account: String, data: PowerData) { this.data[account] = data }
        override fun setSyncAccount(account: String?) { sync = account }
        override fun syncAccount() = sync
        override fun seedDemoIfNeeded(account: String) = Unit
    }

    private inner class Fixture : PowerProvider {
        override val id = "test"
        override fun capabilities() = PowerCapabilities(canAutoRefresh = true, canBrowseRooms = true)
        val store = MemoryStore()
        var now = time(20, 10)
        val notifications = mutableListOf<String>()
        var allowed = true
        val pending = mutableListOf<CompletableDeferred<PowerFetch>>()
        override suspend fun fetch(binding: MeterBinding): PowerFetch {
            val request = CompletableDeferred<PowerFetch>()
            pending += request
            return request.await()
        }
        val controller = PowerController(
            store, this, clock = { now }, scope = CoroutineScope(Dispatchers.Unconfined),
            notifyLow = { _, token -> if (allowed) notifications.add(token) else false },
        )
        init {
            controller.attach("student")
            controller.setReminder(true)
            bind()
        }
        fun bind(selected: PowerRoom = room) = controller.bindRoom(community, building, floor, selected)
        fun respond(index: Int, amount: Long, meter: String = room.id) {
            pending[index].complete(PowerFetch.Ok(info.copy(roomId = meter, balanceMilli = amount), emptyList()))
        }
        fun refresh(amount: Long) {
            now++
            controller.refresh()
            respond(pending.lastIndex, amount)
        }
    }

    @Test fun failedLedgerKeepsConfirmedBalanceAndLastEntriesButPausesPrediction() {
        val f = Fixture()
        f.pending.first().complete(PowerFetch.Ok(info, listOf(pay)))
        f.now++
        f.controller.refresh()
        f.pending.last().complete(PowerFetch.Ok(info.copy(balanceMilli = 9000L), emptyList(), ledgerComplete = false))
        val partial = f.controller.state.value
        assertEquals(9000L, partial.estimate.remainingMilli)
        assertEquals(1, partial.data.adjustments.size)
        assertTrue(partial.data.ledgerUnavailable)
        assertFalse(partial.estimate.hasPrediction)
        assertTrue(partial.estimate.reason.orEmpty().contains("充值明细"))
        f.refresh(8000L)
        assertFalse(f.controller.state.value.data.ledgerUnavailable)
    }

    @Test fun lateResponsesCannotCrossRoomRebindLogoutOrAccountChange() {
        val f = Fixture()
        f.bind(PowerRoom("B", "102"))
        f.respond(0, 1000)
        assertTrue(f.controller.state.value.syncing)
        assertTrue(f.controller.state.value.data.readings.isEmpty())
        f.respond(1, 9000, "B")
        f.controller.refresh()
        f.controller.unbind()
        f.bind(PowerRoom("B", "102"))
        f.respond(2, 1000, "B")
        assertTrue(f.controller.state.value.data.readings.isEmpty())
        f.controller.attach(null)
        f.controller.attach("another")
        f.respond(3, 1000, "B")
        assertTrue(f.store.load("student").readings.isEmpty())
        assertEquals(null, f.controller.state.value.data.binding)
        assertTrue(f.notifications.isEmpty())
    }

    @Test fun delayedBackgroundCannotOverwriteNewerForegroundOrReminderSettings() = runBlocking {
        val f = Fixture()
        f.respond(0, 20000)
        val delayed = launch(start = CoroutineStart.UNDISPATCHED) { f.controller.syncInBackground() }
        f.refresh(9000)
        f.respond(1, 1000)
        delayed.join()
        assertEquals(9000L, f.store.load("student").readings.last().valueMilli)
        val disabled = launch(start = CoroutineStart.UNDISPATCHED) { f.controller.syncInBackground() }
        f.controller.setReminder(false)
        f.now++
        f.respond(3, 2000)
        disabled.join()
        assertFalse(f.store.load("student").reminderEnabled)
        assertTrue(f.notifications.isEmpty())
        f.controller.refresh()
        f.pending.last().complete(PowerFetch.Failed("断网"))
        assertEquals(2000L, f.controller.state.value.estimate.remainingMilli)
        assertTrue(f.controller.state.value.statusText.contains("上次"))
    }

    @Test fun alertsRespectQuietHoursPermissionRecoveryAndBinding() {
        val f = Fixture()
        f.allowed = false
        f.respond(0, 5000)
        assertEquals(null, f.store.load("student").lastAlertDay)
        f.allowed = true
        f.refresh(5000)
        f.refresh(4900)
        assertEquals(1, f.notifications.size)
        val token = f.notifications.single()
        assertTrue(f.controller.acceptsAlert("student", token))
        assertFalse(f.controller.acceptsAlert("other", token))
        f.refresh(10000)
        assertFalse(f.controller.acceptsAlert("student", token))
        f.refresh(4000)
        assertEquals(2, f.notifications.size)
        f.now = time(20, 22, 30)
        f.refresh(3900)
        f.now = time(21, 0)
        f.refresh(3800)
        f.now = time(21, 7, 59)
        f.refresh(3700)
        assertEquals(2, f.notifications.size)
        f.now = time(21, 8)
        f.refresh(3600)
        f.refresh(3600)
        assertEquals(3, f.notifications.size)
        assertEquals(null, PowerAutoMerge.alertDay(time(21, 22, 30), null))
        assertTrue(PowerAutoMerge.alertDay(time(21, 22, 29), null) != null)
        f.controller.unbind()
        assertFalse(f.controller.acceptsAlert("student", f.notifications.last()))
    }

    @Test fun manualDormSurvivesRestartAndNeverStartsAutomaticSync() {
        val store = MemoryStore()
        fun start() = PowerController(store, ManualPowerProvider(), clock = { time(20, 12) })
            .also { it.attach("manual") }
        val first = start()
        assertTrue(first.saveDorm("校区", "楼", "", "A"))
        assertTrue(first.addReading("3.5"))
        val restarted = start()
        assertEquals("空调余电 3.5 度", restarted.state.value.balanceText)
        assertTrue(restarted.saveDorm("校区", "楼", "", "B"))
        assertEquals(null, restarted.state.value.estimate.remainingMilli)
        assertEquals(null, store.syncAccount())
        restarted.unbind()
        assertFalse(start().state.value.hasBinding)
    }

    @Test fun lowBalanceRule() {
        assertTrue(PowerAutoMerge.isLow(PowerEstimate(zero = true, remainingMilli = 0L)))
        assertTrue(PowerAutoMerge.isLow(PowerEstimate(low = true, remainingMilli = 20000L, daysLeft = 1.5)))
        assertTrue(PowerAutoMerge.isLow(PowerEstimate(remainingMilli = 4000L)))
        assertFalse(PowerAutoMerge.isLow(PowerEstimate(remainingMilli = 6000L, daysLeft = 5.0)))
        assertFalse(PowerAutoMerge.isLow(PowerEstimate(stale = true, remainingMilli = 1000L)))
    }
}
