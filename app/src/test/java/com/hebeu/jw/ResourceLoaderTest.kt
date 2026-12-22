package com.hebeu.jw

import com.hebeu.jw.data.model.LoadResult
import com.hebeu.jw.ui.ResourceLoader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class ResourceLoaderTest {
    @Test fun successfulEmptyListKeepsItsTimestampWhenRefreshFails() = runBlocking {
        val stamp = System.currentTimeMillis()
        var calls = 0
        val loader = ResourceLoader<List<String>>(emptyList(), 60_000, { launch(block = it) }) {
            if (++calls == 1) LoadResult.Ok(emptyList(), updatedAt = stamp) else LoadResult.Err("离线")
        }
        loader.load()
        loader.load()
        yield()
        loader.load()
        assertEquals(1, calls)
        loader.load(force = true)
        yield()
        assertEquals(stamp, loader.state.value.updatedAt)
        assertNull(loader.state.value.error)
        assertTrue(loader.state.value.warning.orEmpty().contains("离线"))
        assertFalse(loader.state.value.loading)
    }

    @Test fun resettingAccountCancelsLateResults() = runBlocking {
        val response = CompletableDeferred<String>()
        val loader = ResourceLoader("", 1000, { launch(block = it) }) { LoadResult.Ok(response.await()) }
        loader.load()
        yield()
        loader.reset()
        response.complete("旧账号")
        yield()
        assertEquals("", loader.state.value.data)
        assertTrue(loader.state.value.loading)
    }

    @Test fun pendingLoginFormFailureCanBeRetriedWithoutDuplicatingSubmission() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, true)
            val old = checkNotNull(auth.lease())
            school.loginForm = "<main>维护中</main>"
            assertFalse(auth.reauthenticate(old))
            assertEquals(1, school.submissions.get())
            school.loginForm = LocalSchool.LOGIN_FORM
            assertTrue(auth.reauthenticate(old, confirmExisting = true))
            assertEquals(2, school.submissions.get())
        }
    }
}
