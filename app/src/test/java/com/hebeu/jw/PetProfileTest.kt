// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw

import com.hebeu.jw.ui.pet.*
import org.junit.Assert.*
import org.junit.Test

class PetProfileTest {
    @Test fun nicknameChecksCodePointsAndRejectsInvisibleAndBidiText() {
        assertNull(petNicknameError(" 白桃🐾 "))
        assertNull(petNicknameError("🐈".repeat(12)))
        assertNotNull(petNicknameError("🐈".repeat(13)))
        for (s in listOf("", "   ", "\uFE0F", "\u202E白猫", "喵\n", "猫\u0000")) {
            assertNotNull(petNicknameError(s))
        }
    }
    @Test fun personalAndDemoProfilesNeverShareUserNamesOrHashCodeCollisions() {
        assertEquals("FB".hashCode(), "Ea".hashCode())
        assertNotEquals(petProfileScope("FB", false), petProfileScope("Ea", false))
        assertNotEquals(petProfileScope("same", true), petProfileScope("same", false))
        assertEquals(petProfileScope("same", false), petProfileScope("same", false))
    }
    @Test fun dragClampsToHeaderAndRescalesAfterRotationOrTextScaling() {
        for ((w,h) in listOf(240f to 82f, 360f to 96f, 720f to 72f)) {
            for (large in listOf(true, false)) {
                val art = if (large || w < 320f) 58f else if (w >= 600f) 60f else 78f
                val d = PetDock.forHeader(w,h,art,large)
                assertTrue(d.left >= 0f && d.left <= d.home && d.home <= d.right)
                assertTrue(d.right + art <= w - 56f)
                for (p in listOf(PetPerch(), PetPerch(-1f,0f), PetPerch(1f,.3f), PetPerch(Float.NaN, Float.POSITIVE_INFINITY))) {
                    assertTrue(d.leftAt(p) in d.left..d.right)
                    assertTrue(d.topAt(p) in 0f..(h - art))
                }
                val farLeft = d.move(PetPerch(), -1000f, -1000f)
                assertEquals(d.left, d.leftAt(farLeft), .001f)
                assertEquals(0f, d.topAt(farLeft), .001f)
                val farRight = d.move(farLeft, 1000f, 1000f)
                assertEquals(d.right, d.leftAt(farRight), .001f)
                assertEquals(h-art, d.topAt(farRight), .001f)
            }
        }
    }
    @Test fun smallDragIsOneToOneInDpAndResetMatchesOriginalPerch() {
        val d = PetDock.forHeader(390f, 96f, 78f, false)
        val half = d.move(PetPerch(), -22f, -8f)
        assertEquals(d.home - 22, d.leftAt(half), .001f)
        assertEquals(10f, d.topAt(half), .001f)
        assertEquals(PetPerch(), d.move(half, 22f, 8f))
    }
}
