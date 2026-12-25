package com.hebeu.jw.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ArchiveRestoreTest {
    @Test fun noSuccessBeforeStorageResponds() = runBlocking {
        val permit = CompletableDeferred<Unit>()
        val run = async(start = CoroutineStart.UNDISPATCHED) {
            restoreParts(listOf(ArchiveWrite("课程资料") { permit.await() })) { true }
        }
        assertFalse(run.isCompleted)
        permit.complete(Unit)
        assertEquals(listOf("课程资料"), run.await().confirmed)
    }

    @Test fun failureIsNotSuccessAndStopsLaterCategories() = runBlocking {
        val reached = mutableListOf<String>()
        val result = restoreParts(listOf(
            ArchiveWrite("课程资料") { reached.add("资料") },
            ArchiveWrite("待办") { error("test disk failure") },
            ArchiveWrite("布局") { reached.add("布局") },
        )) { true }
        assertEquals(listOf("资料"), reached)
        assertEquals(listOf("课程资料"), result.confirmed)
        assertEquals("待办", result.unconfirmed)
        assertEquals(listOf("布局"), result.notStarted)
        assertTrue(result.message.contains("恢复未完成"))
    }

    @Test fun accountChangeStopsNextCategory() = runBlocking {
        var same = true
        var second = false
        val result = restoreParts(listOf(
            ArchiveWrite("AI 记忆") { same = false },
            ArchiveWrite("待办") { second = true },
        )) { same }
        assertFalse(second)
        assertEquals("待办", result.unconfirmed)
        assertEquals(listOf("AI 记忆"), result.confirmed)
    }
}
