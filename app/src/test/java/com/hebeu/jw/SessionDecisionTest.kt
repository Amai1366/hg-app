package com.hebeu.jw

import com.hebeu.jw.data.remote.HttpResult
import com.hebeu.jw.data.remote.JwClient
import com.hebeu.jw.data.remote.LoginSubmission
import com.hebeu.jw.data.remote.SessionDecision
import com.hebeu.jw.data.remote.SessionResponses
import org.junit.Assert.*
import org.junit.Test

class SessionDecisionTest {
    private val profile = JwClient.BASE + JwClient.PROFILE_PATH

    @Test fun redirectScriptUnrecognizedFormAndServiceFailureArePending() {
        val responses = listOf(
            HttpResult(302, JwClient.LOGIN_PAGE, "", location = JwClient.HOME),
            HttpResult(302, JwClient.LOGIN_PAGE, ""),
            HttpResult(200, JwClient.LOGIN_PAGE, "<script>location.href='home'</script>"),
            HttpResult(200, JwClient.LOGIN_PAGE, LocalSchool.LOGIN_FORM),
            HttpResult(503, JwClient.LOGIN_PAGE, LocalSchool.LOGIN_FORM),
        )
        assertTrue(responses.all { SessionResponses.submission(it) == LoginSubmission.Pending })
    }

    @Test fun networkOrUnknownContentDoesNotEstablishIdentity() {
        listOf(503 to "<h1>维护</h1>", 200 to "", 200 to "<p>欢迎</p>", 403 to "denied").forEach { (code, body) ->
            assertEquals(SessionDecision.Unrecognized, SessionResponses.checkProfile(HttpResult(code, profile, body), "a", profile))
        }
        val wrongId = "<table><tr><td>学号</td><td>b</td></tr><tr><td>姓名</td><td>同学</td></tr></table>"
        assertEquals(SessionDecision.Mismatch, SessionResponses.checkProfile(HttpResult(200, profile, wrongId), "a", profile))
    }

    @Test fun lateLoginFormDetectedAndPlainForbiddenKeepsScope() {
        assertTrue(SessionResponses.expired(HttpResult(200, profile, " ".repeat(500) + LocalSchool.LOGIN_FORM)))
        assertFalse(SessionResponses.expired(HttpResult(403, profile, "无权限")))
        assertFalse(SessionResponses.expired(HttpResult(503, profile, LocalSchool.LOGIN_FORM)))
    }
}
