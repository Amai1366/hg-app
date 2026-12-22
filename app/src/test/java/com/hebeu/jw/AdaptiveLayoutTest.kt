package com.hebeu.jw

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hebeu.jw.ui.adaptive.JwLayout
import com.hebeu.jw.ui.adaptive.JwWindowClass
import com.hebeu.jw.ui.adaptive.jwWindowClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 窗口宽度分级与各形态的布局决策（手机竖屏 / 折叠屏与横屏 / 平板与桌面窗口）。 */
class AdaptiveLayoutTest {

    @Test
    fun phonePortraitWidthsAreCompact() {
        listOf(280f, 320f, 360f, 393f, 412f, 480f, 599.9f).forEach { w ->
            assertEquals("width=$w", JwWindowClass.Compact, jwWindowClass(w))
        }
    }

    @Test
    fun mediumWidthsUseRail() {
        listOf(600f, 673f, 720f, 800f, 839.9f).forEach { w ->
            assertEquals("width=$w", JwWindowClass.Medium, jwWindowClass(w))
        }
        val layout = JwLayout(JwWindowClass.Medium, 720f, 1000f)
        assertTrue(layout.useRail)
        assertFalse(layout.isExpanded)
        assertEquals(88.dp, layout.railWidth)
        assertEquals(680.dp, layout.contentMaxWidth)
        assertEquals(880.dp, layout.timetableMaxWidth)
    }

    @Test
    fun expandedWidthsUseWiderRailAndContent() {
        listOf(840f, 1024f, 1280f, 1600f, 2560f).forEach { w ->
            assertEquals("width=$w", JwWindowClass.Expanded, jwWindowClass(w))
        }
        val layout = JwLayout(JwWindowClass.Expanded, 1280f, 800f)
        assertTrue(layout.useRail)
        assertTrue(layout.isExpanded)
        assertEquals(104.dp, layout.railWidth)
        assertEquals(760.dp, layout.contentMaxWidth)
        assertEquals(1120.dp, layout.timetableMaxWidth)
    }

    @Test
    fun compactKeepsBottomTabsAndFullWidth() {
        val layout = JwLayout(JwWindowClass.Compact, 360f, 800f)
        assertFalse(layout.useRail)
        assertEquals(Dp.Infinity, layout.contentMaxWidth)
        assertEquals(Dp.Infinity, layout.timetableMaxWidth)
        assertEquals(Dp.Infinity, layout.formMaxWidth)
    }

    @Test
    fun timetableGetsAtLeastAsMuchRoomAsListPages() {
        JwWindowClass.entries.forEach { cls ->
            val layout = JwLayout(cls, 0f, 0f)
            if (cls != JwWindowClass.Compact) {
                assertTrue("$cls", layout.timetableMaxWidth > layout.contentMaxWidth)
            }
            assertTrue("$cls", layout.formMaxWidth <= layout.contentMaxWidth)
        }
    }
}
