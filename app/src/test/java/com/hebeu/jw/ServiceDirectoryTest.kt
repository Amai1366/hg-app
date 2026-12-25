package com.hebeu.jw

import com.hebeu.jw.data.MainPage
import com.hebeu.jw.data.ServiceDirectory
import com.hebeu.jw.data.ServiceDirectory.withPowerState
import com.hebeu.jw.data.SettingsGroup
import com.hebeu.jw.power.PowerCapabilities
import com.hebeu.jw.power.PowerUiState
import com.hebeu.jw.power.PowerData
import com.hebeu.jw.power.PowerEstimate
import com.hebeu.jw.power.PowerReading
import com.hebeu.jw.power.MeterBinding
import com.hebeu.jw.ui.components.functionIconName
import com.hebeu.jw.data.ServiceAvailability
import com.hebeu.jw.data.model.Dest
import com.hebeu.jw.data.model.MenuItem
import com.hebeu.jw.data.migrateLegacyTabIndex
import com.hebeu.jw.data.tabIndexOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceDirectoryTest {
    @Test fun powerAliasesAllPointToDormElectricity() {
        listOf("电费", "空调", "电量", "空调有电了", "余电").forEach { q ->
            val hits = ServiceDirectory.search(q)
            assertTrue("query=$q", hits.any { it.id == "power" })
            assertEquals("query=$q 应优先指向宿舍用电", "power", hits.first().id)
        }
    }

    @Test fun identityAndParcelAndTodoAreDistinctServices() {
        val identity = ServiceDirectory.search("身份码")
        assertEquals("parcel_identity", identity.first().id)
        assertFalse(identity.first().id == "parcels")
        assertEquals("parcels", ServiceDirectory.search("我的快递").first().id)
        assertEquals("new_todo", ServiceDirectory.search("记作业").first().id)
        assertTrue(ServiceDirectory.search("作业").any { it.id == "todos" })
        assertEquals("campus_card", ServiceDirectory.search("饭卡").first().id)
        assertEquals("rooms", ServiceDirectory.search("空教室").first().id)
        assertEquals("grades", ServiceDirectory.search("成绩").first().id)
        assertEquals("exams", ServiceDirectory.search("考试").first().id)
    }

    @Test fun searchOnlyMatchesFeaturesAndAliases() {
        assertTrue(ServiceDirectory.search("03-12-086").isEmpty())
        assertTrue(ServiceDirectory.search("张三").isEmpty())
        assertEquals(5, ServiceDirectory.local.count { it.dest is Dest.Native && it.dest.route in MainPage.entries.map { p -> p.route } })
        assertEquals(5, MainPage.entries.size)
        assertEquals(listOf("今日", "课表", "学习", "校园", "我的"), MainPage.entries.map { it.label })
    }

    @Test fun everyQuickActionExistsAndIsPinnable() {
        val ids = ServiceDirectory.local.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        ServiceDirectory.DEFAULT_QUICK_ACTIONS.forEach { id ->
            val entry = ServiceDirectory.byId(id)
            assertNotNull(id, entry)
            assertTrue(id, entry!!.pinnable)
        }
        assertEquals(listOf("取件平台", "空闲教室", "考试安排", "记作业"), ServiceDirectory.quickEntries(ServiceDirectory.DEFAULT_QUICK_ACTIONS).map { ServiceDirectory.quickLabel(it) })
        val defaults = ServiceDirectory.DEFAULT_QUICK_ACTIONS
        fun icons(ids: List<String>) = ServiceDirectory.quickEntries(ids).map { functionIconName(it.iconKey) }
        val expected = listOf("qr-code", "door-open", "calendar-check-2", "square-pen")
        assertEquals(expected, icons(defaults))
        assertEquals(expected.reversed(), icons(defaults.reversed()))
        assertEquals("zap", icons(listOf("power") + defaults.drop(1)).first())
        ServiceDirectory.local.filter { it.pinnable }.forEach { assertEquals(it.id, it.iconKey, functionIconName(it.iconKey)) }
        assertEquals("door-open", functionIconName("room"))
        assertEquals("layout-grid", functionIconName("unknown"))
    }

    @Test fun mainStudyServicesUseDirectKnownDestinationsAndSearchRetainsOtherPages() {
        val primary = (ServiceDirectory.STUDY_OFFICE_IDS + ServiceDirectory.STUDY_RESOURCE_IDS)
            .map { ServiceDirectory.byId(it)!! }
        assertEquals(6, primary.size)
        assertEquals(6, primary.map { it.id }.distinct().size)
        assertTrue(primary.all { it.page == MainPage.STUDY })
        assertEquals(Dest.Native("progress"), ServiceDirectory.byId("progress")!!.dest)
        assertEquals(Dest.Native("selected_courses"), ServiceDirectory.byId("selected_courses")!!.dest)
        val selection = ServiceDirectory.search("退课").first()
        assertEquals("course_select", selection.id)
        assertTrue(selection.dest is Dest.Web)
        // The known course-selection web route is not duplicated by a dynamic school menu.
        val dynamic = ServiceDirectory.dynamic(listOf(
            MenuItem("选课", "/xsxk/xsxk_index.html?gnmkdm=N253512", "N253512", "选课"),
            MenuItem("等级考试", "/djks/ksbm_cxIndex.html", "N999", "考试"),
        ))
        assertEquals(listOf("等级考试"), dynamic.map { it.title })
    }

    @Test fun settingsSearchGoesStraightToEachGroup() {
        SettingsGroup.entries.forEach {
            val entry = ServiceDirectory.search(it.title).first()
            assertEquals(it.route, (entry.dest as Dest.Native).route)
        }
        assertTrue(ServiceDirectory.search("壁纸").isEmpty())
        assertTrue(ServiceDirectory.search("迁移").isEmpty())
    }

    @Test fun powerEntryReflectsCapabilitiesBindingAndLastGoodValue() {
        val entry = ServiceDirectory.byId("power")!!
        assertEquals(ServiceAvailability.MANUAL_ONLY, entry.withPowerState(PowerUiState()).availability)
        val auto = PowerUiState(capabilities = PowerCapabilities(canAutoRefresh = true, canBrowseRooms = true))
        assertEquals(ServiceAvailability.NEEDS_CONFIG, entry.withPowerState(auto).availability)
        assertEquals("设置宿舍后自动获取空调余额", entry.withPowerState(auto).subtitle)
        val binding = MeterBinding("test", "elepay", "a", "校区", "楼", room = "A", unitName = "元")
        val bound = auto.copy(data = PowerData(binding = binding))
        assertEquals("正在获取余额", bound.copy(syncing = true).statusText)
        val failed = bound.copy(syncError = "断网")
        assertFalse(failed.balanceText.contains("0"))
        assertTrue(failed.statusText.contains("重试"))
        val reading = PowerReading("r", "a", 1, 1, 12600, "元", "auto")
        val cached = failed.copy(estimate = PowerEstimate(reading, 12600, "元"))
        assertEquals("空调余额 12.6 元", cached.balanceText)
        assertTrue(cached.statusText.contains("上次"))
        assertEquals("演示数据", entry.withPowerState(cached.copy(syncError = null, demo = true)).subtitle)
    }

    @Test fun dynamicMenuOnlyAddsNonNativeWebEntries() {
        val menu = listOf(
            MenuItem("课表查询", "/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151", "N2151", "课表"),
            MenuItem("等级考试", "/djks/ksbm_cxIndex.html", "N999", "考试"),
            MenuItem("重复菜单", "/djks/ksbm_cxIndex.html?x=1", "N999", "考试"),
        )
        val dynamic = ServiceDirectory.dynamic(menu)
        assertEquals(1, dynamic.size)
        val entry = dynamic.single()
        assertEquals("等级考试", entry.title)
        assertEquals(MainPage.STUDY, entry.page)
        assertTrue(entry.dest is Dest.Web)
        assertFalse(entry.pinnable)
        assertTrue(ServiceDirectory.search("等级考试", menu).any { it.title == "等级考试" })
        assertEquals(ServiceDirectory.local.size + 1, ServiceDirectory.all(menu).size)
    }

    @Test fun legacyNavigationMigration() {
        assertEquals("home", migrateLegacyTabIndex(0).route)
        assertEquals("timetable", migrateLegacyTabIndex(1).route)
        val study = migrateLegacyTabIndex(2)
        assertEquals("study", study.route)
        assertTrue(study.openGrades)
        assertEquals("mine", migrateLegacyTabIndex(3).route)
        assertEquals("home", migrateLegacyTabIndex(4).route)
        assertEquals("home", migrateLegacyTabIndex(-1).route)
        assertEquals("home", migrateLegacyTabIndex(null).route)
        assertEquals(listOf(0, 1, 2, 3, 4), MainPage.entries.map { tabIndexOf(it.route) })
        assertEquals(0, tabIndexOf("grades"))
    }
}
