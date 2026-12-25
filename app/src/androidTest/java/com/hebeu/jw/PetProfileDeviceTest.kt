// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw

import androidx.test.platform.app.InstrumentationRegistry
import com.hebeu.jw.ui.pet.*
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PetProfileDeviceTest {
    @Test fun restartAccountSwitchAndResetRetainOnlySelectedAccountsData() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = "pet_qa_" + UUID.randomUUID()
        try {
            val prefs = context.getSharedPreferences(namespace, 0)
            fun store(owner: String, demo: Boolean = false) = PetProfile(prefs, petProfileScope(owner, demo))
            val a = store("qa-one")
            a.rename(CampusPetKind.CAT, " 星星🐾 ")
            a.rename(CampusPetKind.BEAR, "黑豆")
            a.position(PetPerch(.7f, .2f))
            assertEquals("星星🐾", store("qa-one").display(CampusPetKind.CAT))
            assertEquals(PetPerch(.7f, .2f), store("qa-one").perch)
            assertTrue(store("qa-two").names.isEmpty())
            assertTrue(store("qa-one", true).names.isEmpty())
            assertEquals(PetPerch(), store("qa-two").perch)
            a.rename(CampusPetKind.CAT, "坏\n名字")
            assertEquals("星星🐾", a.display(CampusPetKind.CAT))
            a.resetName(CampusPetKind.CAT)
            a.position(PetPerch())
            assertEquals(CampusPetKind.CAT.partnerName, store("qa-one").display(CampusPetKind.CAT))
            assertEquals("黑豆", store("qa-one").display(CampusPetKind.BEAR))
            assertEquals(PetPerch(), store("qa-one").perch)
        } finally {
            context.deleteSharedPreferences(namespace)
        }
    }
}
