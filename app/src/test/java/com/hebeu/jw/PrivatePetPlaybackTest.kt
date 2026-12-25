// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw

import com.hebeu.jw.ui.pet.CampusPetKind
import com.hebeu.jw.ui.pet.CampusPetMotion
import com.hebeu.jw.ui.pet.PetClip
import com.hebeu.jw.ui.pet.campusPetChoices
import com.hebeu.jw.ui.pet.campusPetVisibleKind
import com.hebeu.jw.ui.pet.privatePetClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivatePetPlaybackTest {
    @Test fun privateChoiceMapsLegacyRagdollToWhiteCatWithoutChangingPublicChoices() {
        assertEquals(listOf(CampusPetKind.CAT, CampusPetKind.BEAR), campusPetChoices(true))
        assertEquals(CampusPetKind.CAT, campusPetVisibleKind(CampusPetKind.RABBIT, true))
        assertEquals(CampusPetKind.RABBIT, campusPetVisibleKind(CampusPetKind.RABBIT, false))
        assertEquals(CampusPetKind.entries, campusPetChoices(false))
    }

    @Test fun atlasOffsetsAreBoundedAndAdvanceToNextRow() {
        assertEquals(0, PetClip.IDLE.sourceOffset(-1).x)
        assertEquals(0, PetClip.IDLE.sourceOffset(-1).y)
        assertEquals(1344, PetClip.IDLE.sourceOffset(7).x)
        assertEquals(0, PetClip.IDLE.sourceOffset(8).x)
        assertEquals(192, PetClip.IDLE.sourceOffset(8).y)
        assertEquals(PetClip.IDLE.sourceOffset(116), PetClip.IDLE.sourceOffset(1000))
    }

    @Test fun allMotionRequestsSelectBoundedOriginalClips() {
        assertEquals(PetClip.IDLE, privatePetClip(CampusPetMotion.IDLE, 0))
        assertEquals(PetClip.TAP, privatePetClip(CampusPetMotion.PET, 1))
        assertEquals(PetClip.GROOM, privatePetClip(CampusPetMotion.PET, 3))
        assertEquals(PetClip.GREET, privatePetClip(CampusPetMotion.GREET, 2))
        assertEquals(PetClip.IDLE2, privatePetClip(CampusPetMotion.THINK, 2))
        assertEquals(PetClip.HAPPY, privatePetClip(CampusPetMotion.HAPPY, 2))
        assertTrue(PetClip.IDLE.durationMillis in 9500L..10000L)
        assertTrue(PetClip.TAP.durationMillis < 6500L)
    }
}
