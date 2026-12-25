package com.hebeu.jw.power

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class PowerResultImportTest {
    private val snapshot = "宿舍：示例A楼101\n余额（元）：12.60\n充值金额 50 元\n房间：示例A楼102\n空调余额：0元"

    @Test fun choosesOnlyReturnedRoomsNotRechargeAmounts() {
        assertEquals(listOf(PowerResult("示例A楼101",12600,"元"),PowerResult("示例A楼102",0,"元")), PowerResultImport.parse(snapshot))
        assertTrue(PowerResultImport.parse("宿舍：示例A楼102\n充值金额：150元").isEmpty())
    }
    @Test fun handlesNegativeZeroAndActualEnergyWithoutGuessing() {
        assertEquals(-1250L, PowerResultImport.parse("空调有电了\n房 间：B203\n剩 余 金 额\n￥-1.25").single().valueMilli)
        assertEquals(PowerResult("2D314",0,"度"), PowerResultImport.parse("房间号\n2D314\n剩余电量(kWh)\n0").single())
        assertTrue(PowerResultImport.parse("宿舍：101\n余额(元)：12度").isEmpty())
        assertTrue(PowerResultImport.parse("余额 22元").isEmpty())
        assertTrue(PowerResultImport.parse("宿舍：101\n余额：12.3459元").isEmpty())
        assertTrue(PowerResultImport.parse("房号：101\n余额：12元\n余额：13元").isEmpty())
    }
    @Test fun explicitSuccessfulMiniProgramResultOnly() {
        val good = """{"code":"0","data":{"balance":"5.10","sushe":{"id":"fixture","shequ":"示例社区","louhao":"A楼","fangjianhao":"101"}}}"""
        assertEquals(PowerResult("示例社区 A楼 101",5100,"元"), PowerResultImport.parse(good).single())
        assertTrue(PowerResultImport.parse(good.replace("\"0\"","\"1\"")).isEmpty())
        assertTrue(PowerResultImport.parse(good.replace("\"5.10\"","null")).isEmpty())
        assertTrue(PowerResultImport.parse(good.replace("\"101\"","\"\"")).isEmpty())
    }
    @Test fun importPreservesOldManualHistoryAndRestoresChosenRoomHistory() {
        val manual = MeterBinding("A",meterId="old",campus="示例校区",building="B",room="301")
        val initial = PowerData(binding=manual,readings=listOf(PowerReading("old-reading","old",1,1,8000)))
        val rows = PowerResultImport.parse(snapshot)
        val s1 = PowerResultImport.apply(initial,"A",rows.first(),20)!!
        assertEquals("度",s1.priorMeters["old"]!!.readings.single().unit)
        val s2 = PowerResultImport.apply(s1,"A",rows.last(),30)!!
        assertEquals(listOf(0L),s2.readings.map { it.valueMilli })
        val restored = PowerResultImport.apply(s2,"A",rows.first().copy(valueMilli=11000),40)!!
        assertEquals(listOf(12600L,11000L),restored.readings.map { it.valueMilli })
        assertEquals(restored,Json.decodeFromString<PowerData>(Json.encodeToString(restored)))
        assertNull(PowerResultImport.apply(restored,"other",rows.first(),50))
        assertFalse(PowerCalculator.estimate(restored,50).hasPrediction)
    }
    @Test fun replacesAutoBindingOnlyForElepayBinding() {
        assertFalse(PowerResultImport.replacesAutoBinding(null))
        assertFalse(PowerResultImport.replacesAutoBinding(MeterBinding("A", source = MeterBinding.SOURCE_MANUAL, meterId = "m", campus = "", building = "", room = "101")))
        assertTrue(PowerResultImport.replacesAutoBinding(MeterBinding("A", source = MeterBinding.SOURCE_ELEPAY, meterId = "m", campus = "", building = "", room = "101")))
        assertFalse(PowerResultImport.replacesAutoBinding(MeterBinding("A", source = PowerResultImport.SOURCE, meterId = "m", campus = "", building = "", room = "101")))
    }
    @Test fun cancelOrSwitchAccountsNeverOverwritesSnapshot() {
        val values = mutableMapOf<String,PowerData>()
        val storage = object : PowerStorage {
            override fun load(account:String) = values[account] ?: PowerData()
            override fun save(account:String,data:PowerData) { values[account]=data }
            override fun setSyncAccount(account:String?) {}
            override fun syncAccount():String? = null
            override fun seedDemoIfNeeded(account:String) {}
        }
        var time=100L
        val controller=PowerController(storage, ManualPowerProvider(), clock={time},scope=CoroutineScope(Dispatchers.Unconfined))
        controller.attach("A")
        val options=PowerResultImport.parse(snapshot)
        assertTrue(values.isEmpty()) // opening/picking/previewing is not consent to save
        assertTrue(controller.importResult("A", options.last()))
        assertEquals(0L, controller.state.value.estimate.remainingMilli)
        time=200L
        assertTrue(controller.importResult("A", options.last()))
        assertEquals(1,values["A"]!!.readings.size)
        assertEquals(200L,values["A"]!!.readings.single().fetchedAt)
        controller.attach("B")
        assertFalse(controller.importResult("A", options.first()))
        assertNull(values["B"])
        controller.attach("A")
        assertEquals("小程序结果 · 非实时",controller.state.value.statusText)
    }
}
