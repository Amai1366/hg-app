package com.hebeu.jw

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.hebeu.jw.assistant.ModelStore
import com.hebeu.jw.assistant.StudyDesk
import com.hebeu.jw.data.HomeLayout
import com.hebeu.jw.data.HomeLayoutStore
import com.hebeu.jw.todo.TodoItem
import com.hebeu.jw.todo.TodoStore
import com.hebeu.jw.ui.ArchiveCodec
import com.hebeu.jw.ui.ArchiveWrite
import com.hebeu.jw.ui.PersonalArchive
import com.hebeu.jw.ui.pet.CampusPetKind
import com.hebeu.jw.ui.pet.PetPerch
import com.hebeu.jw.ui.pet.PetProfile
import com.hebeu.jw.ui.pet.commitPetRestore
import com.hebeu.jw.ui.pet.petProfileScope
import com.hebeu.jw.ui.restoreParts
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ArchivePersistenceDeviceTest {
    @Test fun confirmedCategoriesCanBeReopenedWithoutReusingTheOldStores() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val namespace = "hue-v11-archive-test-" + UUID.randomUUID()
        val prefs = context.getSharedPreferences(namespace, Context.MODE_PRIVATE)
        val owner = "synthetic-only"
        val slot = "false:$owner"
        fun newModelStore() = ModelStore(
            { prefs.getString(it,null) }, { k,v -> prefs.edit().putString(k,v).commit() },
            { prefs.edit().remove(it).commit(); Unit })
        val original = PersonalArchive(owner, false, tasks = listOf(TodoItem("q","合成作业",systemReminder=true)),
            layout = HomeLayout(smartOrder=false), memory = "合成记忆",
            names = mapOf(CampusPetKind.CAT.name to "星星"), x = -0.2f, y = 0.4f)
        try {
            val file = ArchiveCodec.open(ArchiveCodec.seal(original, "synthetic-pass"), "synthetic-pass", owner, false)
            val receipt = restoreParts(listOf(
                ArchiveWrite("AI 记忆") { check(newModelStore().commitDeskRestore(slot, StudyDesk(memory=file.memory!!))) },
                ArchiveWrite("待办") { check(TodoStore(prefs).commitRestore(owner,file.tasks!!.map { it.copy(systemReminder=false) })) },
                ArchiveWrite("布局") { check(HomeLayoutStore.commitRestore(prefs,file.layout!!)) },
                ArchiveWrite("伙伴") { check(commitPetRestore(prefs,owner,false,file.names!!,PetPerch(file.x,file.y))) },
            )) { true }
            assertNull(receipt.unconfirmed)
            assertEquals("合成记忆",newModelStore().desk(slot).memory)
            assertTrue(newModelStore().desk("false:other").memory.isEmpty())
            assertEquals(false,TodoStore(prefs).load(owner).single().systemReminder)
            assertEquals(false,HomeLayoutStore.load(prefs).smartOrder)
            val restored = PetProfile(prefs, petProfileScope(owner,false))
            assertEquals("星星",restored.display(CampusPetKind.CAT))
            assertEquals(PetPerch(-0.2f,0.4f),restored.perch)
        } finally {
            context.deleteSharedPreferences(namespace)
        }
    }
}
