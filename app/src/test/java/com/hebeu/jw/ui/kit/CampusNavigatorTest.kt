// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.kit

import org.junit.Assert.*
import org.junit.Test

class CampusNavigatorTest {
    @Test fun repeatedSelectionDoesNotCreateASecondBackStep() {
        val nav = CampusNavigator(listOf("home"))
        nav.push("settings")
        nav.push("settings")
        assertEquals(listOf("home", "settings"), nav.stack)
        assertTrue(nav.pop())
        assertFalse(nav.canPop)
        assertFalse(nav.pop())
        assertEquals(listOf("home"), nav.stack)
    }

    @Test fun parentSurvivesDeepNavigationAndTabChangeReturnsToRoot() {
        val nav = CampusNavigator(listOf("home", "search"))
        nav.push("rooms")
        assertTrue(nav.pop())
        assertEquals("search", nav.stack.last())
        nav.push("grades")
        while (nav.canPop) nav.pop()
        assertEquals(listOf("home"), nav.stack)
    }
}
