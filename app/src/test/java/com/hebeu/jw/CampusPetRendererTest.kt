// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw

import com.hebeu.jw.ui.pet.CampusPetKind
import com.hebeu.jw.ui.pet.CampusPetMotion
import com.hebeu.jw.ui.pet.CampusPetRenderer
import com.hebeu.jw.ui.pet.PET_FRAME_SIZE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CampusPetRendererTest {
    @Test fun threeTransparentFigurinesHaveShadedVolumeAndStayInsideTheImage() {
        for (kind in CampusPetKind.entries) {
            val image = CampusPetRenderer.render(kind, CampusPetMotion.IDLE, 0)
            assertEquals(PET_FRAME_SIZE * PET_FRAME_SIZE, image.size)
            assertEquals(0, image.first())
            assertEquals(0, image.last())
            val solid = image.filter { it ushr 24 == 255 }
            assertTrue("$kind has substantial geometry", solid.size > 2000)
            assertTrue("$kind uses smooth shading", solid.distinct().size > 100)
            for (i in 0 until PET_FRAME_SIZE) {
                assertEquals("top $kind", 0, image[i])
                assertEquals("bottom $kind", 0, image[image.size - 1 - i])
            }
        }
    }

    @Test fun charactersAndGesturesActuallyChangeTheRender() {
        val cat = CampusPetRenderer.render(CampusPetKind.CAT, CampusPetMotion.IDLE, 0)
        assertFalse(cat.contentEquals(CampusPetRenderer.render(CampusPetKind.RABBIT, CampusPetMotion.IDLE, 0)))
        assertFalse(cat.contentEquals(CampusPetRenderer.render(CampusPetKind.BEAR, CampusPetMotion.IDLE, 0)))
        for (gesture in listOf(CampusPetMotion.PET, CampusPetMotion.GREET, CampusPetMotion.HAPPY, CampusPetMotion.THINK)) {
            assertFalse("pose $gesture", cat.contentEquals(CampusPetRenderer.render(CampusPetKind.CAT, gesture, 8)))
        }
        assertFalse(cat.contentEquals(CampusPetRenderer.render(CampusPetKind.CAT, CampusPetMotion.IDLE, 11)))
        assertTrue(cat.contentEquals(CampusPetRenderer.render(CampusPetKind.CAT, CampusPetMotion.IDLE, 0)))
    }
}
