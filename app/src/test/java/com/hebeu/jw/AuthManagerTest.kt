package com.hebeu.jw

import com.hebeu.jw.data.repo.AuthState
import com.hebeu.jw.data.repo.SavedSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AuthManagerTest {
    @Test fun acceptedRedirectIsConfirmedAgainstCurrentStudent() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, false)
            assertEquals("20260001", (auth.state.value as AuthState.LoggedIn).studentId)
            assertEquals(1, school.submissions.get())
            assertEquals(1, school.profileReads.get())
        }
    }

    @Test fun abandonedBodyIsVerifiedAndRetryPerformsNoSecondPost() = runBlocking {
        LocalSchool().use { school ->
            school.submit = { it.dropBodyAfterAcceptingLogin() }
            school.home = { it.reply(503, "maintenance") }
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, true)
            assertTrue((auth.state.value as AuthState.LoggedOut).canConfirm)
            school.home = { it.reply(200, "<main>protected</main>") }
            auth.confirm()
            assertTrue(auth.state.value is AuthState.LoggedIn)
            assertEquals(1, school.submissions.get())
        }
    }

    @Test fun coldStartUnavailableDoesNotUseSavedPassword() = runBlocking {
        LocalSchool().use { school ->
            val store = MemorySession(SavedSession("20260001", LocalSchool.VERIFIED_COOKIE, "saved"))
            school.home = { it.reply(503, "maintenance") }
            val auth = school.auth(store)
            auth.restore()
            assertTrue((auth.state.value as AuthState.LoggedOut).canConfirm)
            assertEquals(0, school.submissions.get())
            assertNotNull(store.session)
        }
    }

    @Test fun restoredCookieConfirmsWithoutSubmittingAndExpiredCookieCanSubmitOnce() = runBlocking {
        LocalSchool().use { school ->
            val store = MemorySession(SavedSession("20260001", LocalSchool.VERIFIED_COOKIE, "saved"))
            val restored = school.auth(store)
            restored.restore()
            assertTrue(restored.state.value is AuthState.LoggedIn)
            assertEquals(0, school.submissions.get())
            val expired = MemorySession(SavedSession("20260001", LocalSchool.VERIFIED_COOKIE.replace("verified", "old"), "saved"))
            val renewed = school.auth(expired)
            renewed.restore()
            assertTrue(renewed.state.value is AuthState.LoggedIn)
            assertEquals(1, school.submissions.get())
        }
    }

    @Test fun explicitRejectionStopsAutomaticSubmissionsAcrossRestart() = runBlocking {
        LocalSchool().use { school ->
            val store = MemorySession(SavedSession("20260001", "", "saved"))
            school.submit = { it.reply(200, LocalSchool.LOGIN_FORM + """<p id="tips">用户名或密码错误</p>""") }
            val auth = school.auth(store)
            auth.restore()
            assertFalse((auth.state.value as AuthState.LoggedOut).canConfirm)
            assertEquals(0, school.profileReads.get())
            school.auth(store).restore()
            assertEquals(1, school.submissions.get())
        }
    }

    @Test fun captchaKeepsFormWithLatestImageAndRequiresUserSubmission() = runBlocking {
        LocalSchool().use { school ->
            school.loginForm = LocalSchool.LOGIN_FORM + """<input name="yzm">"""
            val store = MemorySession(SavedSession("20260001", "", "saved"))
            val auth = school.auth(store)
            auth.restore()
            val pending = auth.state.value as AuthState.LoggedOut
            assertTrue(pending.captchaRequired)
            assertNotNull(pending.captchaImage)
            auth.refreshCaptcha()
            val refreshed = auth.state.value as AuthState.LoggedOut
            assertNotSame(pending.captchaImage, refreshed.captchaImage)
            assertEquals(0, school.submissions.get())
            auth.login("20260001", "synthetic", "1234", false)
            assertTrue(auth.state.value is AuthState.LoggedIn)
            assertEquals(1, school.submissions.get())
        }
    }

    @Test fun mismatchAndSaveFailureCannotAssociatePriorIdentity() = runBlocking {
        LocalSchool().use { school ->
            val store = MemorySession()
            val auth = school.auth(store)
            auth.restore()
            auth.login("20260002", "synthetic", null, true)
            assertTrue(auth.state.value is AuthState.LoggedOut)
            assertNull(store.session)
            store.saveFails = true
            auth.login("20260001", "synthetic", null, true)
            assertNotNull((auth.state.value as AuthState.LoggedIn).warning)
            assertFalse(auth.hasSavedPassword)
            assertNull(store.session)
        }
    }

    @Test fun sixCallersAndLateOldLeaseShareOneRenewal() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, true)
            val old = checkNotNull(auth.lease())
            val values = List(6) { async(Dispatchers.IO) { auth.reauthenticate(old) } }.awaitAll()
            assertTrue(values.all { it })
            assertTrue(auth.reauthenticate(old))
            assertEquals(2, school.submissions.get())
            assertEquals(1L, auth.lease()?.version)
        }
    }

    @Test fun failedRenewalIsSharedAndKeepsCurrentAccount() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, true)
            val old = checkNotNull(auth.lease())
            school.submit = { it.reply(503, "maintenance") }
            school.home = { it.reply(503, "maintenance") }
            assertTrue(List(6) { async { auth.reauthenticate(old) } }.awaitAll().none { it })
            assertFalse(auth.reauthenticate(old))
            assertTrue(auth.state.value is AuthState.LoggedIn)
            assertEquals(2, school.submissions.get())
        }
    }

    @Test fun logoutInvalidatesLateRenewalAndSurvivesNewManager() = runBlocking {
        LocalSchool().use { school ->
            val store = MemorySession()
            val auth = school.auth(store)
            auth.restore()
            auth.login("20260001", "synthetic", null, true)
            val old = checkNotNull(auth.lease())
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            school.submit = {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                it.acceptLogin()
            }
            val pending = async(Dispatchers.IO) { runCatching { auth.reauthenticate(old) }.getOrDefault(false) }
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS))
                auth.logout()
            } finally {
                release.countDown()
            }
            assertFalse(pending.await())
            assertTrue(store.exited)
            assertNull(auth.lease())
            val restarted = school.auth(store)
            restarted.restore()
            assertTrue(restarted.state.value is AuthState.LoggedOut)
            assertEquals(2, school.submissions.get())
        }
    }

    @Test fun unavailableRenewalCanBeConfirmedLaterWithoutAnotherSubmission() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, true)
            val old = checkNotNull(auth.lease())
            school.home = { it.reply(503, "maintenance") }
            assertFalse(auth.reauthenticate(old))
            school.home = { it.reply(200, "<main>protected</main>") }
            assertTrue(auth.reauthenticate(old, confirmExisting = true))
            assertEquals(1L, auth.lease()?.version)
            assertEquals(2, school.submissions.get())
        }
    }

    @Test fun renewalCaptchaStopsAllCallersAndPublishesLatestImage() = runBlocking {
        LocalSchool().use { school ->
            val auth = school.auth()
            auth.restore()
            auth.login("20260001", "synthetic", null, true)
            val old = checkNotNull(auth.lease())
            school.loginForm = LocalSchool.LOGIN_FORM + "<input name=\"yzm\">"
            assertTrue(List(6) { async { runCatching { auth.reauthenticate(old) }.getOrDefault(false) } }.awaitAll().none { it })
            val input = auth.state.value as AuthState.LoggedOut
            assertTrue(input.captchaRequired)
            assertNotNull(input.captchaImage)
            assertEquals(1, school.submissions.get())
        }
    }

    @Test fun interruptedExitCleanupResumesOnlyUntilItFinishes() = runBlocking {
        LocalSchool().use { school ->
            val store = MemorySession(SavedSession("20260001", LocalSchool.VERIFIED_COOKIE, "saved"))
            store.exited = true
            store.exitCleanupPending = true
            var cleanups = 0
            val restarted = school.auth(store) { cleanups++ }
            restarted.restore()
            val nextLaunch = school.auth(store) { cleanups++ }
            nextLaunch.restore()
            assertEquals(1, cleanups)
            assertTrue(store.exited)
            assertFalse(store.exitCleanupPending)
            assertTrue(nextLaunch.state.value is AuthState.LoggedOut)
            assertEquals(0, school.submissions.get())
        }
    }

    @Test fun diagnosticsChecksTheSessionWithoutSubmittingOrChangingIt() = runBlocking {
        LocalSchool().use { school ->
            val store = MemorySession()
            val auth = school.auth(store)
            auth.restore()
            auth.login("20260001", "synthetic", null, true)
            val original = store.session
            val lease = auth.lease()
            val probe = auth.probeConnection()
            assertTrue(probe.all { it.ok == true })
            assertEquals(original, store.session)
            assertSame(lease, auth.lease())
            assertEquals(1, school.submissions.get())
        }
    }

}
