package com.hebeu.jw

import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.power.ElepayJson
import com.hebeu.jw.power.parseBalanceMilli
import com.hebeu.jw.power.parseSchoolDateTime
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 仅按接口字段构造虚拟样本；测试中不保存真实宿舍、余额或充值数据。 */
class ElepayJsonTest {
    private val communities = """{"data":[{"shequ":{"id":910001,"name":"样例社区甲"},"louhaolist":[{"id":910101,"name":"示例楼甲"},{"id":910102,"name":"示例楼乙"}]},{"shequ":{"id":910002,"name":"样例社区乙"},"louhaolist":[{"id":910103,"name":"示例楼丙"}]}],"code":"0","error":""}"""

    @Test fun parsesCommunityAndBuildingTree() {
        val list = ElepayJson.parseCommunities(communities)
        assertNotNull(list)
        assertEquals(2, list!!.size)
        assertEquals("样例社区甲", list[0].name)
        assertEquals(listOf("910101", "910102"), list[0].buildings.map { it.id })
        assertEquals(listOf("示例楼甲", "示例楼乙"), list[0].buildings.map { it.name })
        assertEquals("样例社区乙", list[1].name)
        assertNull(ElepayJson.parseCommunities("""{"code":"-1","error":"系统繁忙"}"""))
        assertNull(ElepayJson.parseCommunities("not json"))
    }

    @Test fun parsesFloorsAndRooms() {
        val floors = ElepayJson.parseFloors("""{"data":[{"id":910201,"name":"样例层甲","parent_id":910101},{"id":910202,"name":"样例层乙"}],"code":"0","error":""}""")
        assertEquals(listOf("910201", "910202"), floors!!.map { it.id })
        assertEquals(listOf("样例层甲", "样例层乙"), floors.map { it.name })

        val rooms = ElepayJson.parseRooms("""{"data":[{"id":910301,"name":"演示室甲","bind_shihuicode":"DEMO-A","parent_id":910201},{"id":910302,"name":"演示室乙","bind_shihuicode":"DEMO-B"}],"code":"0","error":""}""")
        assertEquals(2, rooms!!.size)
        assertEquals("910301", rooms[0].id)
        assertEquals("演示室甲", rooms[0].name)
        assertEquals("DEMO-A", rooms[0].code)
    }

    @Test fun parsesRoomBalanceAndPayList() {
        val info = ElepayJson.parseRoomInfo("""{"data":{"bind_state":0,"bind_sushe":"","sushe":{"id":"fixture-room-a","shequ":"样例社区","louhao":"示例楼","fangjianhao":"演示室甲","code":"DEMO-A","state":1},"balance":"8.75","rechargelist":["13","17","29"]},"code":"0","error":""}""")
        assertNotNull(info)
        assertEquals(8750L, info!!.balanceMilli)
        assertEquals("元", info.unitName)
        assertEquals("fixture-room-a", info.roomId)
        assertEquals("样例社区", info.shequ)
        assertEquals("示例楼", info.louhao)
        assertEquals("演示室甲", info.fangjianhao)
        assertEquals("DEMO-A", info.code)
        assertEquals(1, info.state)
        assertEquals(listOf("13", "17", "29"), info.rechargeOptions)

        val pays = ElepayJson.parsePayList("""{"data":[{"sushe":"演示室甲","money":"17","time":"2001-02-02 04:05"},{"sushe":"演示室甲","money":"13","time":"2001-02-03 04:05"},{"money":"x","time":"bad"}],"code":"0","error":""}""")
        assertEquals(2, pays!!.size)
        assertEquals(13000L, pays[0].moneyMilli)
        assertEquals(17000L, pays[1].moneyMilli)
        assertEquals("演示室甲", pays[0].roomText)
    }

    @Test fun errorResponsesReturnNullAndMessage() {
        val err = """{"data":null,"code":"-1","error":"不是房间"}"""
        assertNull(ElepayJson.parseRoomInfo(err))
        assertEquals("不是房间", ElepayJson.errorMessage(err))
        assertNull(ElepayJson.parsePayList(err))
        assertNull(ElepayJson.parseRoomInfo("""{"data":{"balance":"abc"},"code":"0"}"""))
        assertTrue(ElepayJson.parseFloors("""{"data":[],"code":"0"}""")!!.isEmpty())
    }

    @Test fun balanceAndDateTimeParsing() {
        assertEquals(12600L, parseBalanceMilli("12.6"))
        assertEquals(0L, parseBalanceMilli("0.00"))
        assertEquals(-3500L, parseBalanceMilli("-3.5"))
        assertEquals(1234560L, parseBalanceMilli("1,234.56"))
        assertNull(parseBalanceMilli("abc"))
        val expected = LocalDateTime.of(2001, 2, 3, 4, 5).atZone(SCHOOL_ZONE).toInstant().toEpochMilli()
        assertEquals(expected, parseSchoolDateTime("2001-02-03 04:05"))
        assertNull(parseSchoolDateTime("2001/02/03 04:05"))
    }
}
