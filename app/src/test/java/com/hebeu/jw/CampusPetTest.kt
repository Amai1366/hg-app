// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw

import com.hebeu.jw.ui.pet.CampusPetAction
import com.hebeu.jw.ui.pet.CampusPetGesture
import com.hebeu.jw.ui.pet.CampusPetKind
import com.hebeu.jw.ui.pet.campusPetKindFromStored
import com.hebeu.jw.ui.pet.dispatchCampusPetGesture
import com.hebeu.jw.ui.pet.CampusPetState
import com.hebeu.jw.ui.pet.allowedPetResource
import com.hebeu.jw.ui.pet.campusPetGreeting
import com.hebeu.jw.ui.pet.campusPetResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusPetTest {
    @Test fun interactionsStartAtZeroAndAccumulateWithoutStreaks() {
        val first = CampusPetState()
        assertEquals(0, first.interactions)
        assertFalse(first.collapsed)
        assertEquals(1, first.interact().interactions)
        assertEquals(2, first.interact().interact().interactions)
    }

    @Test fun collapsingIsIndependentOfInteractions() {
        val pet = CampusPetState(8)
        val collapsed = pet.copy(collapsed = true)
        assertEquals(8, collapsed.interactions)
        assertTrue(collapsed.interact().collapsed)
        assertEquals(pet, collapsed.copy(collapsed = false))
    }

    @Test fun countCannotOverflowAndRepairsNegativeValues() {
        assertEquals(Int.MAX_VALUE, CampusPetState(Int.MAX_VALUE).interact().interactions)
        assertEquals(1, CampusPetState(-2).interact().interactions)
    }

    @Test fun repliesVaryByActionAndInteractionWithoutNetwork() {
        val pet = CampusPetAction.PET
        val greet = CampusPetAction.GREET
        assertNotEquals(campusPetResponse(pet, 1), campusPetResponse(greet, 1))
        assertNotEquals(campusPetResponse(pet, 1), campusPetResponse(pet, 2))
        assertEquals(campusPetResponse(greet, 1), campusPetResponse(greet, 4))
        assertEquals(campusPetResponse(greet, 1), campusPetResponse(greet, -1))
        assertTrue(campusPetResponse(pet, Int.MAX_VALUE).isNotEmpty())
    }

    @Test fun greetingTracksCampusDayParts() {
        assertTrue(campusPetGreeting(8 * 60).startsWith("早"))
        assertTrue(campusPetGreeting(12 * 60).startsWith("午"))
        assertTrue(campusPetGreeting(16 * 60).startsWith("下午"))
        assertTrue(campusPetGreeting(22 * 60).startsWith("辛苦"))
    }

    @Test fun legacyHiddenPreferenceCanRestoreAnySpeciesWithoutLosingCount() {
        val legacy = CampusPetState(interactions = 42, collapsed = true)
        assertTrue(legacy.hidden)
        assertEquals(CampusPetKind.CAT, legacy.kind)
        val restored = legacy.select(CampusPetKind.RABBIT)
        assertFalse(restored.hidden)
        assertEquals(42, restored.interactions)
        assertEquals(CampusPetKind.RABBIT, restored.kind)
        val hidden = restored.hide()
        assertTrue(hidden.hidden)
        assertEquals(CampusPetKind.RABBIT, hidden.kind)
        assertEquals(42, hidden.interactions)
    }

    @Test fun storedKindsRoundTripAndLegacyOrUnknownDefaultsToCat() {
        CampusPetKind.entries.forEach { kind ->
            assertEquals(kind, campusPetKindFromStored(kind.name))
        }
        assertEquals(CampusPetKind.CAT, campusPetKindFromStored(null))
        assertEquals(CampusPetKind.CAT, campusPetKindFromStored("future-pet"))
    }

    @Test fun recognizedSingleTapAndDoubleTapDispatchMutuallyExclusiveActions() {
        var state = CampusPetState()
        var opens = 0
        val interact = { state = state.interact() }
        val open = { opens++; Unit }
        dispatchCampusPetGesture(CampusPetGesture.TAP, interact, open)
        assertEquals(1, state.interactions)
        assertEquals(0, opens)
        dispatchCampusPetGesture(CampusPetGesture.DOUBLE_TAP, interact, open)
        assertEquals(1, state.interactions)
        assertEquals(1, opens)
    }

    @Test fun offlinePetResourceAllowlistRejectsExternalPathsAndNavigation() {
        val base = "file:///android_asset/kurocat-pet/"
        assertTrue(allowedPetResource(base + "index.html", true))
        assertFalse(allowedPetResource(base + "renderer.js", true))
        assertTrue(allowedPetResource(base + "renderer.js", false))
        assertTrue(allowedPetResource(base + "fallback-cat.png", false))
        assertTrue(allowedPetResource("data:image/png;base64,AA", false))
        assertTrue(allowedPetResource("blob:null/1234", false))
        assertFalse(allowedPetResource("https://example.com/renderer.js", false))
        assertFalse(allowedPetResource("content://provider/private", false))
        assertFalse(allowedPetResource("file:///data/local/tmp/secret.txt", false))
        assertFalse(allowedPetResource(base + "../other.json", false))
        assertFalse(allowedPetResource(base + "%2e%2e/private.json", false))
        assertFalse(allowedPetResource(base + "renderer.js?external", false))
        assertFalse(allowedPetResource("data:text/html,hello", true))
    }
}
