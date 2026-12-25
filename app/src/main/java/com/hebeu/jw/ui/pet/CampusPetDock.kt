// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.pet

import android.content.SharedPreferences
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Only the pet itself owns pointer input; the transparent area never intercepts search or scrolling. */
@Composable
internal fun HomePetDock(
    prefs: SharedPreferences, pet: CampusPetState, art: Dp, largeText: Boolean,
    onOpenAssistant: () -> Unit, modifier: Modifier = Modifier,
    speech: @Composable (Dp, Modifier) -> Unit,
) {
    BoxWithConstraints(modifier) {
        val dock = PetDock.forHeader(maxWidth.value, maxHeight.value, art.value, largeText)
        val profile = LocalPetProfile.current
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        var draft by remember(dock, profile, pet.kind) { mutableStateOf<PetPerch?>(null) }
        val at = draft ?: profile?.perch ?: PetPerch()
        val x = dock.leftAt(at)
        val drag = if (profile == null) Modifier else Modifier.pointerInput(profile, dock, rtl, pet.kind) {
            detectDragGestures(
                onDragStart = { draft = profile.perch },
                onDragCancel = { draft = null },
                onDragEnd = { draft?.let(profile::position); draft = null },
            ) { change, amount ->
                change.consume()
                val dx = amount.x.toDp().value * (if (rtl) -1f else 1f)
                draft = dock.move(draft ?: profile.perch, dx, amount.y.toDp().value)
            }
        }
        CampusPetOnHero(
            prefs = prefs, pet = pet, artSize = art, onOpenAssistant = onOpenAssistant,
            dragGesture = drag, modifier = Modifier.align(Alignment.TopStart).offset(x.dp, dock.topAt(at).dp),
        )
        val bubbleWidth = (maxWidth.value - x - art.value - 8f).coerceIn(0f, 72f).dp
        if (bubbleWidth >= 48.dp) {
            speech(bubbleWidth, Modifier.align(Alignment.TopEnd).padding(top = 52.dp, end = 4.dp))
        }
    }
}
