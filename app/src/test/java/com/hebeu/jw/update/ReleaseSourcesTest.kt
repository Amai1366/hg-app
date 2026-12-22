package com.hebeu.jw.update

import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

/** Reserved fixture coordinates; the transport in these tests never contacts either forge. */
class ReleaseSourcesTest {
    private val gh = "https://github.com/fixture/release-only/releases"
    private val gitee = "https://gitee.com/fixture/release-only"
    private val stable = "$gh/latest/download/version.json"
    private val mirror = "$gitee/raw/main/version.json"
    private val apk = "$gh/download/v1.2.0/app.apk"
    private val apkMirror = "$gitee/releases/download/v1.2.0/app.apk"
    private val bytes = "test archive".toByteArray()
    private val hash = sha256Hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun metadata(mirrors: String? = null, url: String = apk): UpdateMetadata {
        val field = mirrors?.let { ""","apkMirrors":$it""" }.orEmpty()
        return parseUpdateMetadata("""{"versionCode":3,"versionName":"1.2.0","apkUrl":"$url","sha256":"$hash","sizeBytes":${bytes.size},"notes":"fix"$field}""", true)
    }

    @Test fun releaseSourcesOverrideLegacyAndAreBounded() {
        assertTrue(configuredUpdateSources("", "").isEmpty())
        assertEquals("https://old.invalid/api/v1/update.json", configuredUpdateSources("", "https://old.invalid").single().url.toString())
        val sources = configuredUpdateSources("$mirror,$stable", "https://feedback.invalid")
        assertEquals(listOf(mirror, stable), sources.map { it.url.toString() })
        assertTrue(sources.all { it.publicRelease })
        for (bad in listOf("$stable,$stable", "$stable,$mirror,$apk,$apkMirror", "$stable,", ",$stable",
            stable.replace("https:", "http:"), stable.replace("github.com", "github.com.attacker.invalid"),
            stable.replace("github.com", "name@github.com"), stable.replace("github.com", "@github.com"),
            stable.replace("github.com", "github.com:444"), "$stable?token=secret", "$stable#fragment",
            "https://github.com", "https://127.0.0.1/private")) {
            assertThrows(UpdateFailure::class.java) { configuredUpdateSources(bad, "") }
        }
    }

    @Test fun optionalMirrorsAreOrderedAndAllMembersAreValidated() {
        assertTrue(metadata().apkMirrors.isEmpty())
        val m = metadata("""["$apkMirror"]""")
        assertTrue(m.publicRelease)
        assertEquals(listOf(apkMirror), m.apkMirrors.map { it.toString() })
        val invalid = listOf("null", "{}", "7", "[1]", "[false]", """["$apk"]""",
            """["$apkMirror","$apkMirror"]""", """["$apkMirror","$mirror","$stable"]""",
            """["http://gitee.com/fixture/a"]""", """["https://user@gitee.com/fixture/a"]""",
            """["$apkMirror?s=123"]""", """["https://somewhere.invalid/x.apk"]""")
        for (value in invalid) assertThrows(UpdateFailure::class.java) { metadata(value) }
        assertThrows(UpdateFailure::class.java) { metadata(url = "https://untrusted.invalid/file.apk") }
    }

    @Test fun releaseRedirectsFollowOnlyProviderHttpsAndNeverCopyCredentials() {
        val requests = mutableListOf<Request>()
        // The terminal interceptor supplies responses without I/O, including the signed CDN hop.
        val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .addInterceptor(ReleaseRedirects).addInterceptor { chain ->
                val req = chain.request()
                requests += req
                val location = when (requests.size) {
                    1 -> "$gh/download/v1.2.0/version.json"
                    2 -> "https://release-assets.githubusercontent.com/asset?sig=temp"
                    else -> null
                }
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("fixture")
                    .code(if (location == null) 200 else 302).body("{}".toResponseBody())
                    .apply { if (location != null) header("Location", location) }.build()
            }.build()
        val request = Request.Builder().url(stable).header("Authorization", "not-for-the-network")
            .header("Cookie", "fake-session=123").header("Referer", "not-for-the-network")
            .header("Accept", "application/json").build()
        client.newCall(request).execute().use { assertEquals(200, it.code) }
        assertEquals(3, requests.size)
        assertEquals("release-assets.githubusercontent.com", requests.last().url.host)
        assertEquals("sig=temp", requests.last().url.query)
        for (hop in requests) assertEquals(setOf("Accept"), hop.headers.names())
    }

    @Test fun rejectsRedirectLoopsUnsafeSchemesAndUnrelatedCdn() {
        val origin = publicReleaseUrl(stable)
        val evil = listOf(null, "", "http://github.com/file", "https://github.com:444/file",
            "https://@github.com/file", "https://alice:123@github.com/file",
            "https://release-assets.githubusercontent.com.evil.invalid/file", "https://gitee.com/file",
            "https://api.github.com/file", "//127.0.0.1/private", "/file#fragment",
            "https://github.com\\@evil.invalid/file")
        for (location in evil) assertThrows(UpdateFailure::class.java) { releaseRedirectTarget(origin, origin, location) }
        val cn = publicReleaseUrl(mirror)
        assertEquals("gitee.com", releaseRedirectTarget(cn, cn, "/fixture/release/raw/main/another.json").host)
        assertEquals("foruda.gitee.com", releaseRedirectTarget(cn, cn, "https://foruda.gitee.com/blob?k=temporary").host)
        assertThrows(UpdateFailure::class.java) { releaseRedirectTarget(cn, cn, "https://objects.githubusercontent.com/file") }

        var hits = 0
        val client = OkHttpClient.Builder().addInterceptor(ReleaseRedirects).addInterceptor { chain ->
            hits++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("fixture")
                .code(307).header("Location", stable).body("".toResponseBody()).build()
        }.build()
        assertThrows(UpdateFailure::class.java) { client.newCall(Request.Builder().url(stable).build()).execute().close() }
        assertEquals(1, hits)
    }

    @Test fun giteeRawCdnIsOnlyAvailableToGiteeManifestRequests() {
        val manifest = publicReleaseUrl(mirror)
        val cdn = "https://raw.giteeusercontent.com/fixture/release-only/main/version.json"
        assertEquals("raw.giteeusercontent.com", releaseRedirectTarget(manifest, manifest, cdn).host)
        for (origin in listOf(stable, apkMirror, mirror.replace("/raw/", "/blob/"), mirror.replace("version.json", "data.json"))) {
            val initial = publicReleaseUrl(origin)
            assertThrows(UpdateFailure::class.java) { releaseRedirectTarget(initial, initial, cdn) }
        }
        assertThrows(UpdateFailure::class.java) { releaseRedirectTarget(manifest, manifest, cdn.replace(".com/", ".com.invalid/")) }
    }

    @Test fun firstUsableSourceWinsAndBadArchiveCannotBypassDigest() = runBlocking {
        val sources = configuredUpdateSources("$stable,$mirror", "")
        val visits = mutableListOf<String>()
        val good = tryUpdateSources(sources) { source ->
            visits += source.url.toString()
            if (source == sources.first()) throw UpdateFailure("404 or invalid manifest")
            metadata("""["$apkMirror"]""")
        }
        assertEquals(listOf(stable, mirror), visits)
        val result = tryUpdateSources(listOf(good.apkUrl) + good.apkMirrors) { url ->
            val download = if (url == good.apkUrl) ByteArray(bytes.size) else bytes
            copyVerifiedArchive(download.inputStream(), null, good)
            url
        }
        assertEquals(apkMirror, result.toString())
        var attempts = 0
        val first = tryUpdateSources(sources) { attempts++; it }
        assertEquals(sources.first(), first)
        assertEquals(1, attempts)
        var cancelledAttempts = 0
        try {
            tryUpdateSources(sources) { cancelledAttempts++; throw CancellationException("user cancelled") }
        } catch (_: CancellationException) {
            assertEquals(1, cancelledAttempts)
        }
    }
}
