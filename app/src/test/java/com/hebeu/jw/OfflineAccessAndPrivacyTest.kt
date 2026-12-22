package com.hebeu.jw

import com.hebeu.jw.data.local.CacheStore
import com.hebeu.jw.data.model.ProfileField
import com.hebeu.jw.data.repo.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineAccessAndPrivacyTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun verifiedRestoreMayOfferPreviewButNeverAnOnlineLease() = runBlocking {
        LocalSchool().use { school ->
            school.home = { it.reply(503, "offline") }
            val valid = SavedSession("20260001", LocalSchool.VERIFIED_COOKIE, null, verifiedLocally = true)
            val account = school.auth(MemorySession(valid))
            account.restore()
            assertEquals(valid.username, (account.state.value as AuthState.LoggedOut).offlineOwner)
            assertNull(account.lease())
            val legacy = school.auth(MemorySession(valid.copy(verifiedLocally = false)))
            legacy.restore()
            assertNull((legacy.state.value as AuthState.LoggedOut).offlineOwner)
            account.switchAccount()
            assertNull((account.state.value as AuthState.LoggedOut).offlineOwner)
            assertEquals(0, school.submissions.get())
        }
    }

    @Test fun rejectedIdentityAndExplicitExitNeverOfferOfflinePreview() = runBlocking {
        LocalSchool().use { school ->
            school.profile = { it.profile("another") }
            val record = SavedSession("20260001", LocalSchool.VERIFIED_COOKIE, null, true)
            val bad = school.auth(MemorySession(record))
            bad.restore()
            assertNull((bad.state.value as AuthState.LoggedOut).offlineOwner)
            val exited = school.auth(MemorySession(record).apply { exited = true })
            exited.restore()
            assertNull((exited.state.value as AuthState.LoggedOut).offlineOwner)
        }
    }

    @Test fun readOnlyCacheLookupNeverCrossesOwners() {
        val cache = CacheStore(temp.newFolder())
        val term = """{"terms":["2026-1"],"term":"2026-1","week":3}"""
        val course = """{"xnm":"2026","xqm":"3","kbList":[{"kcmc":"Synthetic course","xqj":"1","jcs":"1-2","zcd":"1-16"}]}"""
        val g = cache.generation()
        cache.write("1:A:terms", term, "terms", g)
        cache.write("1:A:schedule:2026-1", course, "schedule", g)
        cache.write("1:B:terms", term, "terms", g)
        assertEquals("Synthetic course", readOfflinePreview(cache, "A", emptyList()).courses.single().name)
        assertTrue(readOfflinePreview(cache, "B", emptyList()).courses.isEmpty())
    }

    @Test fun profileCacheKeepsOnlyAcademicFieldsAndMigratesOldSnapshot() {
        val cache = CacheStore(temp.newFolder())
        val g = cache.generation()
        val raw = profileSnapshot(listOf(ProfileField("学号", "synthetic"), ProfileField("家庭地址", "private_marker")))
        assertFalse(raw.contains("private_marker"))
        val old = """{"items":[{"label":"学号","value":"synthetic"},{"label":"家庭地址","value":"private_marker"}]}"""
        assertEquals(listOf("学号"), readProfileSnapshot(old).map { it.label })
        cache.write("1:A:profile", old, "old", g)
        cache.write("1:B:profile", raw, "new", g)
        cache.dropLegacyProfile("A")
        cache.dropLegacyProfile("B")
        assertNull(cache.read("1:A:profile", g))
        assertEquals(raw, cache.read("1:B:profile", g)?.raw)
    }
}
