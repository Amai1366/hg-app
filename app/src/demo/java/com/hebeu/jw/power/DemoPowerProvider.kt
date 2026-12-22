package com.hebeu.jw.power

import kotlinx.coroutines.delay

/**
 * 演示版的「空调有电了」模拟数据源：目录与交互流程与 live 版一致，
 * 但余额、房间与充值记录均为虚构，不发起任何网络请求。
 */
internal class DemoPowerProvider : PowerProvider {
    override val id: String = "demo-elepay"

    override fun capabilities() = PowerCapabilities(
        capability = PowerCapability.AUTHORIZED,
        canAutoRefresh = true,
        canBind = true,
        canBrowseRooms = true,
    )

    private val communityList = listOf(
        PowerCommunity("1", "1社区", listOf(PowerBuilding("b1", "A楼"), PowerBuilding("b2", "B楼"))),
        PowerCommunity("2", "2社区", listOf(PowerBuilding("b3", "A楼"))),
    )
    private val floorMap = mapOf(
        "b1" to listOf(PowerFloor("f1", "1层"), PowerFloor("f2", "2层")),
        "b2" to listOf(PowerFloor("f3", "1层")),
        "b3" to listOf(PowerFloor("f4", "1层")),
    )
    private val roomMap = mapOf(
        "f1" to listOf(
            PowerRoom("demo-101", "101", "FIELD-demo-101"),
            PowerRoom("demo-102", "102", "FIELD-demo-102"),
            PowerRoom("demo-103", "103", "FIELD-demo-103"),
        ),
        "f2" to listOf(PowerRoom("demo-201", "201", "FIELD-demo-201")),
        "f3" to listOf(PowerRoom("demo-b101", "101", "FIELD-demo-b101")),
        "f4" to listOf(PowerRoom("demo-2a101", "101", "FIELD-demo-2a101")),
    )
    private val balances = mapOf(
        "demo-101" to "12.6",
        "demo-102" to "23.45",
        "demo-103" to "0.00",
        "demo-201" to "38.20",
        "demo-b101" to "5.60",
        "demo-2a101" to "42.00",
    )
    private val payments = mapOf(
        "demo-101" to listOf(
            PowerPayRecord(20000L, parseSchoolDateTime("2026-12-15 10:00") ?: 0L, "2026-12-15 10:00", "1社区A楼101"),
        ),
        "demo-102" to emptyList(),
    )

    override suspend fun communities(): List<PowerCommunity> {
        delay(150)
        return communityList
    }

    override suspend fun floors(buildingId: String): List<PowerFloor> {
        delay(120)
        return floorMap[buildingId].orEmpty()
    }

    override suspend fun rooms(floorId: String, query: String): List<PowerRoom> {
        delay(120)
        return roomMap[floorId].orEmpty().filter { query.isBlank() || it.name.contains(query) }
    }

    override suspend fun fetch(binding: MeterBinding): PowerFetch {
        delay(350)
        val balance = balances[binding.meterId] ?: return PowerFetch.Failed("演示数据中没有该房间")
        val info = PowerRoomInfo(
            roomId = binding.meterId,
            balanceMilli = parseBalanceMilli(balance) ?: return PowerFetch.Failed("演示余额格式错误"),
            unitName = "元",
            rechargeOptions = listOf("5", "10", "20", "50", "100", "200"),
            state = 1,
            shequ = binding.campus,
            louhao = binding.building,
            fangjianhao = binding.room,
        )
        return PowerFetch.Ok(info, payments[binding.meterId].orEmpty())
    }
}

internal fun powerProvider(): PowerProvider = DemoPowerProvider()
