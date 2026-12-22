package com.hebeu.jw

import com.hebeu.jw.data.HomeLayout
import com.hebeu.jw.data.HomeLayoutStore
import com.hebeu.jw.data.HomeModule
import com.hebeu.jw.data.ServiceDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    @Test fun defaultsHideNoticesButKeepAllModulesEditable() {
        val layout = HomeLayout()
        assertEquals(HomeModule.allIds, layout.modules)
        assertTrue(HomeModule.NOTICES.id in layout.hidden)
        assertFalse(layout.isVisible(HomeModule.NOTICES.id))
        assertTrue(layout.isVisible(HomeModule.COURSE.id))
        assertEquals(ServiceDirectory.DEFAULT_QUICK_ACTIONS, layout.quickActions)
    }

    @Test fun sanitizeFillsNewModulesDeduplicatesAndDropsUnknown() {
        val raw = HomeLayout(
            modules = listOf("tasks", "bogus", "tasks", "quick"),
            hidden = setOf("tasks", "unknown"),
            quickActions = listOf("bogus", "rooms", "rooms", "new_todo"),
        )
        val clean = HomeLayoutStore.sanitize(raw)
        assertEquals(listOf("tasks", "quick"), clean.modules.take(2))
        assertEquals(HomeModule.allIds.size, clean.modules.size)
        assertEquals(setOf("tasks"), clean.hidden)
        assertEquals(listOf("rooms", "new_todo", "parcel_identity", "campus_card"), clean.quickActions)
    }

    @Test fun legacyThreeSlotsPreserveOrderAndFillFromDefaults() {
        assertEquals(
            listOf("rooms", "parcel_identity", "campus_card", "new_todo"),
            HomeLayoutStore.migrateLegacy(listOf("rooms", "bogus", "rooms")).quickActions,
        )
        assertEquals(
            listOf("new_todo", "campus_card", "rooms", "parcel_identity"),
            HomeLayoutStore.migrateLegacy(listOf("new_todo", "campus_card", "rooms")).quickActions,
        )
        assertEquals(
            ServiceDirectory.DEFAULT_QUICK_ACTIONS,
            HomeLayoutStore.migrateLegacy(listOf("unknown", "also_unknown")).quickActions,
        )
    }

    @Test fun moveHideAndQuickSlotSwap() {
        val layout = HomeLayout()
        val moved = HomeLayoutStore.move(layout, HomeModule.QUICK.id, -1)
        assertEquals(HomeModule.QUICK.id, moved.modules.first())
        assertEquals(layout.modules, HomeLayoutStore.move(moved, HomeModule.QUICK.id, 1).modules)
        val hidden = HomeLayoutStore.toggleHidden(layout, HomeModule.COURSE.id)
        assertTrue(HomeModule.COURSE.id in hidden.hidden)
        assertFalse(HomeModule.COURSE.id in HomeLayoutStore.toggleHidden(hidden, HomeModule.COURSE.id).hidden)
        val swapped = HomeLayoutStore.setQuickAction(layout, 0, "campus_card")
        assertEquals(listOf("campus_card", "rooms", "parcel_identity", "new_todo"), swapped.quickActions)
        val replaced = HomeLayoutStore.setQuickAction(layout, 0, "power")
        assertEquals(listOf("power", "rooms", "campus_card", "new_todo"), replaced.quickActions)
        assertEquals(layout, HomeLayoutStore.setQuickAction(layout, 0, "unknown"))
    }

    @Test fun encodeDecodeRoundTripAndGarbageFallsBack() {
        val layout = HomeLayoutStore.setQuickAction(HomeLayoutStore.toggleHidden(HomeLayout(), "power"), 2, "todos")
        val encoded = HomeLayoutStore.encode(layout)
        assertEquals(layout.copy(hidden = layout.hidden), HomeLayoutStore.decode(encoded))
        assertEquals(HomeLayout(), HomeLayoutStore.decode("{not json"))
        assertEquals(HomeLayout(), HomeLayoutStore.decode(null))
        assertTrue(HomeLayoutStore.decode("""{"modules":["course"],"hidden":[],"quickActions":[]}""").modules.contains("tasks"))
    }

    @Test fun defaultShowsNearExamBeforeBalancesButPreservesCustomOrdering() {
        val defaults = HomeLayout()
        val visible = defaults.visibleModules()
        assertTrue(visible.indexOf(HomeModule.UPCOMING) < visible.indexOf(HomeModule.CARD))
        assertTrue(visible.indexOf(HomeModule.UPCOMING) < visible.indexOf(HomeModule.POWER))
        val custom = defaults.copy(modules = listOf(
            "course", "quick", "power", "tasks", "campus_card", "parcels", "upcoming", "notices",
        ))
        assertEquals(custom.modules, HomeLayoutStore.sanitize(custom).modules)
        assertEquals(custom.modules, HomeLayoutStore.decode(HomeLayoutStore.encode(custom)).modules)
    }

    @Test fun existingLayoutGetsCampusCardNextToParcelsWithoutLosingPower() {
        val raw = HomeLayout(modules = listOf("course", "quick", "tasks", "power", "parcels", "upcoming", "notices"))
        val result = HomeLayoutStore.sanitize(raw)
        assertEquals(result.modules.indexOf("parcels") - 1, result.modules.indexOf("campus_card"))
        assertTrue(result.isVisible("power"))
        assertTrue(result.isVisible("campus_card"))
    }
}
