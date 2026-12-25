package com.hebeu.jw.ui

import java.io.File
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TimetableShareFilesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun write(text: String, fmt: TimetableShareFiles.Format = TimetableShareFiles.Format.WEEK): File =
        TimetableShareFiles.create(temp.root, fmt) { it.write(text.toByteArray()) }

    @Test fun delayedReadersKeepTheirOriginalSnapshotForBothFormats() {
        TimetableShareFiles.Format.entries.forEach { format ->
            val first = write("synthetic-a", format)
            val second = write("synthetic-b", format)
            assertNotEquals(first, second)
            assertEquals("synthetic-a", first.readText())
            assertEquals("synthetic-b", second.readText())
            assertTrue(second.name.endsWith(format.suffix))
        }
    }

    @Test fun concurrentSharesNeverOverwriteAnotherSnapshot() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val results = pool.invokeAll((1..24).map { n -> Callable { write("item-$n") } }).map { it.get() }
            assertEquals(24, results.distinct().size)
            results.forEachIndexed { index, file -> assertEquals("item-${index+1}", file.readText()) }
        } finally { pool.shutdownNow() }
    }

    @Test fun cleanupOnlyPrunesExpiredOwnedFilesAndLegacyNames() {
        val old = write("old")
        val sent = write("pending")
        val now = System.currentTimeMillis()
        val expired = now - TimetableShareFiles.RETENTION_MS - 20_000
        fun sample(path: File) = path.apply { writeText("old"); assertTrue(setLastModified(expired)) }
        val unrelated = sample(File(old.parentFile, "other.png"))
        val other = sample(File(temp.root, "exports/other.ics"))
        val legacy = sample(File(temp.root, "exports/week.png"))
        val recentLegacy = File(temp.root, "exports/timetable.ics").apply { writeText("pending") }
        assertTrue(old.setLastModified(expired))
        TimetableShareFiles.prune(temp.root, now)
        assertFalse(old.exists())
        assertFalse(legacy.exists())
        assertEquals("pending", sent.readText())
        assertTrue(unrelated.exists())
        assertTrue(other.exists())
        assertTrue(recentLegacy.exists())
    }

    @Test fun failedOrEmptyWriteDoesNotPublishOrDisturbEarlierShare() {
        val ready = write("first")
        assertThrows(IOException::class.java) {
            TimetableShareFiles.create(temp.root, TimetableShareFiles.Format.WEEK) {
                it.write(1)
                throw IOException("synthetic write failure")
            }
        }
        assertThrows(IllegalStateException::class.java) {
            TimetableShareFiles.create(temp.root, TimetableShareFiles.Format.WEEK) { }
        }
        assertEquals(listOf(ready), ready.parentFile!!.listFiles()!!.toList())
        assertEquals("first", ready.readText())
    }
}
