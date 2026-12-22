package com.hebeu.jw

import com.hebeu.jw.data.remote.JwClient
import com.hebeu.jw.ui.SchoolWebTarget
import com.hebeu.jw.ui.schoolWebTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SchoolWebNavigationTest {
    private val base = JwClient.BASE
    private val host = java.net.URI(base).host

    @Test fun schoolLinksKeepTheirPathAndSupportNormalSessionRenewal() {
        for (path in listOf("xtgl/login_slogin.html", "/xtgl/login_slogin.html", "$base/xtgl/login_slogin.html")) {
            assertEquals(SchoolWebTarget.School("$base/xtgl/login_slogin.html"), schoolWebTarget(path))
        }
        assertTrue(schoolWebTarget("https://$host:443/xkgl/choose?q=1#result") is SchoolWebTarget.School)
    }

    @Test fun offOriginHttpsLinksShowTheirActualDestination() {
        for (address in listOf("https://example.org/view", "//example.org/view")) {
            assertEquals(SchoolWebTarget.External("https://example.org/view", "example.org"), schoolWebTarget(address))
        }
        assertEquals("$host:8443", (schoolWebTarget("https://$host:8443/x") as SchoolWebTarget.External).authority)
        assertTrue(schoolWebTarget("https://$host.example.org/login") is SchoolWebTarget.External)
    }

    @Test fun unsafeSchemesCredentialsAndAmbiguousTextNeverLoad() {
        for (input in listOf("", "http://$host/", "javascript:void(0)", "file:///x", "intent://x",
            "https://user@example.org/", "https://@example.org/", "https://bad host/", "https://$host\\x",
            "https://example.org:70000/x", "https://example.org:0/x")) {
            assertEquals(input, SchoolWebTarget.Blocked, schoolWebTarget(input))
        }
    }
}
