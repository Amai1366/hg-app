package com.hebeu.jw

import com.hebeu.jw.data.local.CacheStore
import com.hebeu.jw.data.model.AcademicProgress
import com.hebeu.jw.data.model.ProgressCategory
import com.hebeu.jw.data.model.ProgressCounts
import com.hebeu.jw.data.model.ProgressCourse
import com.hebeu.jw.data.model.LoadResult
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.repo.JwRepository
import com.hebeu.jw.data.repo.checkedSchedule
import com.hebeu.jw.data.repo.progressSnapshot
import com.hebeu.jw.data.repo.readProgressSnapshot
import com.hebeu.jw.data.remote.JqPage
import com.hebeu.jw.data.remote.ResponseFormatException
import com.hebeu.jw.data.remote.collectJqPages
import com.hebeu.jw.data.remote.parseJqPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ResourceStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun explicitBusinessFailuresNeverBecomeEmptySnapshots() {
        val term = Term(2026, 1)
        assertTrue(checkedSchedule("""{"error":false,"kbList":[]}""", term).sessions.isEmpty())
        for (flag in listOf(""""error":{"message":"维护"}""", """"success":0""", """"exception":"异常"""")) {
            assertThrows(ResponseFormatException::class.java) { checkedSchedule("""{$flag,"kbList":[]}""", term) }
            assertThrows(ResponseFormatException::class.java) { parseJqPage("""{$flag,"items":[],"totalResult":0}""", 1, 10) }
        }
    }

    @Test fun invalidGradeResponsesKeepPreviousSnapshotUntilConfirmedEmpty() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, true)
            var now = 10_000L
            val repository = JwRepository(CacheStore(temporary.newFolder()) { now }, auth)
            var body = (1..35).joinToString(",", """{"totalResult":35,"items":[""", "]}") {
                """{"kcmc":"课程$it","cj":"81"}"""
            }
            school.query = { it.reply(200, body, "application/json") }
            val original = repository.getGrades(true) as LoadResult.Ok
            assertEquals(35, original.data.size)
            for (wrong in listOf("", "{}", """{"error":"维护"}""", """{"items":null}""",
                """{"items":[{"unexpected":1}],"totalResult":1}""", """{"items":[],"totalResult":35}""",
                LocalSchool.LOGIN_FORM,
            )) {
                body = wrong
                now += 100
                val preserved = repository.getGrades(true) as LoadResult.Ok
                assertEquals(original.data, preserved.data)
                assertEquals(original.updatedAt, preserved.updatedAt)
                assertNotNull(preserved.warning)
            }
            body = """{"items":[],"totalResult":0}"""
            val empty = repository.getGrades(true) as LoadResult.Ok
            assertTrue(empty.data.isEmpty())
            assertEquals(now, empty.updatedAt)
        }
    }

    @Test fun sharedForcedGradeQueryAndClearRejectsLateResponse() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, false)
            val cache = CacheStore(temporary.newFolder())
            val repository = JwRepository(cache, auth)
            val began = CountDownLatch(1)
            val read = CountDownLatch(1)
            val calls = AtomicInteger()
            school.query = {
                calls.incrementAndGet()
                began.countDown()
                read.await(5, TimeUnit.SECONDS)
                it.reply(200, """{"items":[{"kcmc":"课程"}],"totalResult":1}""")
            }
            val first = async(Dispatchers.IO) { runCatching { repository.getGrades(true) } }
            assertTrue(began.await(5, TimeUnit.SECONDS))
            val second = async(Dispatchers.IO) { runCatching { repository.getGrades(true) } }
            kotlinx.coroutines.delay(100)
            cache.clear()
            read.countDown()
            assertTrue(first.await().isFailure)
            assertTrue(second.await().isFailure)
            assertEquals(1, calls.get())
            assertEquals(0, cache.count())
        }
    }

    @Test fun accountScopedDiskKeysAndOldDirectoriesStayIsolated() {
        val root = temporary.newFolder()
        val old = root.resolve("jw_cache").apply { mkdirs() }.resolve("old.json")
        old.writeText("old")
        val first = CacheStore(root) { 70_000 }
        val generation = first.generation()
        assertTrue(first.write("A-B:grades", "old snapshot", "/grades", generation)!!.second)
        assertTrue(first.write("A_B:grades", "other snapshot", "/grades", generation)!!.second)
        val reopened = CacheStore(root)
        assertEquals("old snapshot", reopened.read("A-B:grades", reopened.generation())?.raw)
        assertEquals("other snapshot", reopened.read("A_B:grades", reopened.generation())?.raw)
        assertNull(reopened.read("old", reopened.generation()))
        reopened.clear()
        assertFalse(old.exists())
        assertNull(reopened.write("A-B:grades", "late", "/grades", generation))
    }

    @Test fun incompatibleTermsAndPartialScheduleRowsAreRejected() {
        val term = Term(2026, 1)
        listOf("{}", """{"kbList":[],"sjkList":null}""", """{"xnm":"2025","kbList":[]}""",
            """{"kbList":[{"kcmc":"缺节次"}]}""").forEach {
            assertThrows(ResponseFormatException::class.java) { checkedSchedule(it, term) }
        }
        assertTrue(checkedSchedule("""{"kbList":[],"sjkList":[]}""", term).sessions.isEmpty())
    }

    @Test fun totalsDuplicatePagesAndMissingPagesFailBeforePublication() = runBlocking {
        val first = parseJqPage("""{"items":[{"id":"1"}],"totalResult":2,"totalPage":2}""", 1, 1)
        val second = parseJqPage("""{"items":[{"id":"2"}],"totalResult":2,"totalPage":2}""", 2, 1)
        assertEquals(2, collectJqPages(1, 2) { if (it == 1) first else second }.second)
        assertThrows(ResponseFormatException::class.java) {
            runBlocking { collectJqPages(1, 2) { first } }
        }
        assertThrows(ResponseFormatException::class.java) {
            runBlocking { collectJqPages(1, 2) { if (it == 1) first else JqPage(emptyList(), 2, 2) } }
        }
        assertThrows(ResponseFormatException::class.java) {
            runBlocking { collectJqPages(1, 1) { first } }
        }
        Unit
    }

    @Test fun equivalentBackupUsedOnlyForUnsupportedScheduleResponse() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, false)
            val repository = JwRepository(CacheStore(temporary.newFolder()), auth)
            val calls = AtomicInteger()
            var code = 200
            var primary = "{}"
            school.query = {
                calls.incrementAndGet()
                if (it.path.endsWith("cxXsgrkb.html")) it.reply(code, primary)
                else it.reply(200, """{"kbList":[]}""")
            }
            assertTrue(repository.getSchedule(Term(2026, 1), true) is LoadResult.Ok)
            assertEquals(2, calls.get())
            primary = """{"kbList":[]}"""
            assertTrue(repository.getSchedule(Term(2026, 1), true) is LoadResult.Ok)
            assertEquals(3, calls.get())
            code = 403
            val fallback = repository.getSchedule(Term(2026, 1), true) as LoadResult.Ok
            assertNotNull(fallback.warning)
            assertEquals(4, calls.get())
        }
    }

    @Test fun forcedRetryHonorsServerRetryAfterAndKeepsSnapshotTime() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, false)
            val repository = JwRepository(CacheStore(temporary.newFolder()), auth)
            val calls = AtomicInteger()
            school.query = {
                val call = calls.incrementAndGet()
                if (call == 1) it.reply(200, "{\"kbList\":[]}")
                else {
                    it.response.setHeader("Retry-After", "10")
                    it.reply(429, "slow down")
                }
            }
            val term = Term(2026, 1)
            val initial = repository.getSchedule(term, true) as LoadResult.Ok
            assertNotNull(initial.source)
            assertNotNull((repository.getSchedule(term, true) as LoadResult.Ok).warning)
            val held = repository.getSchedule(term, true) as LoadResult.Ok
            assertEquals(initial.updatedAt, held.updatedAt)
            assertEquals(2, calls.get())
        }
    }

    @Test fun scheduleProjectionRetainsKnownAliasesAndRemovesUnrelatedFields() {
        val term = Term(2026, 1)
        val raw = """{"kbList":[{"courseName":"课","xqj2":"4","jcs2":"1-2","zcd2":"3周","xh_id":"private"}]}"""
        val projected = com.hebeu.jw.data.repo.scheduleSnapshot(raw, term)
        assertFalse(projected.contains("private"))
        assertEquals(4, checkedSchedule(projected, term).sessions.single().weekday)
    }

    @Test fun academicSnapshotPreservesDisplayedCreditAndCourseDetails() {
        val progress = AcademicProgress(3.4, "合成培养方案", ProgressCounts(plannedTotal = 2, passed = 1), listOf(
            ProgressCategory("category", "选修课程", 4.0, 2.0, "待修", listOf(
                ProgressCourse("课程", "code", "2", "85", "3.5", "选修", "2026-2027第一学期"),
            )),
        ))
        assertEquals(progress, readProgressSnapshot(progressSnapshot(progress)))
    }

}
