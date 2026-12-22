package com.hebeu.jw.parcel

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PickupImportTest {
    private val now = 2 * RETENTION
    private fun parse(text: String, automatic: Boolean = true) =
        PickupImport.parse(text, "菜鸟", now, automatic)

    @Test fun notificationExtractsOnlyNecessaryFields() {
        val row = parse("中通快递尾号1234已到北区驿站，请凭【０３－１２－０８６】取件，电话13800000000").single()
        assertEquals("03-12-086", row.code)
        assertEquals("北区驿站", row.station)
        assertEquals("中通", row.carrier)
        assertEquals("1234", row.tail)
        assertFalse(Json.encodeToString(row).contains("13800000000"))
    }

    @Test fun multiCodeAndSplitLinesPreserveFormatting() {
        assertEquals(listOf("A-02-005", "009822"), parse("取件码：\nA – 02 – 005\n取货码为 009822").map { it.code })
        assertEquals("02-011", parse("包裹已到，请凭02-011取件").single().code)
    }

    @Test fun screenshotRequiresRecognizableCodes() {
        val rows = parse("待取包裹\n2026-12-20\n13800000000\nA-02-005\n03-12-086\n03-12-086\n其他文字", false)
        assertEquals(listOf("A-02-005", "03-12-086"), rows.map { it.code })
        assertTrue(parse("03-12-086").isEmpty())
    }

    @Test fun rejectSecretsOrdersAndCompletedItems() {
        listOf("登录验证码：123456", "快递取件码已失效：12345", "包裹已取走，取件码 01023",
            "凭123456支付快递费", "取餐码：1123", "凭123456兑换好礼", "取件码：13800000000",
            "取件码：SF1234567890123", "快递运单号 100002002", "取件码：****", "身份码：100001",
            "取件码：2026-12-20", "取件码：abcdef", "包裹已退回，取件码1234").forEach {
            assertTrue(it, parse(it).isEmpty())
        }
    }

    @Test fun notificationWithShelfCodeBeforeInstruction() {
        assertEquals("A-02-056", parse("包裹待取\n【A-02-056】请到北区驿站取件").single().code)
        assertTrue(parse("快递提醒：请在2026-12-20前取件").isEmpty())
    }

    @Test fun onlyKnownSourcesAllowed() {
        assertEquals("拼多多", parcelSources["com.xunmeng.pinduoduo"])
        assertEquals("京东", parcelSources["com.jingdong.app.mall"])
        for (pkg in listOf("com.android.mms", "com.tencent.mm", "com.taobao.taobao.fake", "com.android.shell"))
            assertFalse(pkg in parcelSources)
    }

    @Test fun noResurrectionAfterRemovalOrReopening() {
        val row = parse("取件码 A-001").single()
        val list = PickupList().add(listOf(row), now, "event")
        val removed = list.copy(entries = emptyList())
        val restored = Json.decodeFromString<PickupList>(Json.encodeToString(removed))
        assertTrue(restored.add(listOf(row), now + 1000, "event").entries.isEmpty())
        assertFalse(Json.encodeToString(removed).contains("A-001"))
        assertEquals(1, restored.add(listOf(row.copy(at = now + 2000)), now + 2000, "new").entries.size)
    }

    @Test fun duplicatesAndStationGroups() {
        val row = parse("取件码：A-01-002").single().copy(station = "北区驿站")
        val other = row.copy(id = "other", station = "南区驿站")
        val list = PickupList().add(listOf(row, other), now).add(listOf(row.copy(id = "retry")), now)
        val state = ParcelState(parcels = list.entries.map { it.asParcel() })
        assertEquals(2, state.pendingGroups(now).size)
        assertEquals(2, state.parcels.size)
        assertTrue(state.visibleParcels(now + RETENTION).all { it.code?.value == null })
    }

    @Test fun expiredAndClearedEventsStayHidden() {
        val row = parse("取件码：12345").single()
        assertTrue(PickupList(clearedAt = now).add(listOf(row), now + 100, "late").entries.isEmpty())
        assertTrue(PickupList().add(listOf(row), now + RETENTION, "old").entries.isEmpty())
        val expired = PickupList().add(listOf(row), now, "at").recent(now + RETENTION)
        assertTrue(expired.entries.isEmpty() && expired.seen.isEmpty())
    }
}
