package com.hebeu.jw.update

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class UpdateProtocolTest {
    private val apk = "synthetic apk bytes".toByteArray()
    private val sha = sha256Hex(MessageDigest.getInstance("SHA-256").digest(apk))

    private fun manifest(
        code: String = "3", version: String = "1.2.0", url: String = "https://download.example.invalid/app-3.apk",
        hash: String = sha, size: String = apk.size.toString(), suffix: String = "",
    ) = """{"versionCode":$code,"versionName":"$version","apkUrl":"$url","sha256":"$hash","sizeBytes":$size,"notes":"修复问题"$suffix}"""

    @Test fun validRootEndpointAndManifest() {
        assertNull(metadataUrl(""))
        assertEquals("https://service.example.invalid/api/v1/update.json", metadataUrl("https://service.example.invalid")!!.toString())
        assertEquals("https://service.example.invalid/api/v1/update.json", metadataUrl("https://service.example.invalid/")!!.toString())
        val meta = parseUpdateMetadata(manifest(hash = sha.uppercase(), suffix = ""","minSdk":26"""))
        assertEquals(3, meta.versionCode)
        assertEquals(26, meta.minSdk)
        assertEquals(sha, meta.sha256)
        assertEquals(apk.size.toLong(), meta.sizeBytes)
        assertEquals("修复问题", meta.notes)
    }

    @Test fun rejectsInsecureOrAmbiguousEndpointsAndInvalidMetadata() {
        listOf("http://service.invalid", "https://user@service.invalid", "https://service.invalid/#fragment",
            "https://service.invalid/?token=1").forEach {
            assertThrows(it, UpdateFailure::class.java) { metadataUrl(it) }
        }
        val malformed = listOf(
            manifest(code = "-1"),
            manifest(code = "\"3\""),
            manifest(code = "0"),
            manifest(url = "http://download.invalid/a.apk"),
            manifest(url = "https://user@download.invalid/a.apk"),
            manifest(url = "https://download.invalid/a.apk?key=1"),
            manifest(url = "https://download.invalid/a.apk#ignored"),
            manifest(hash = "bad"),
            manifest(size = "0"),
            manifest(size = (MAX_UPDATE_BYTES + 1).toString()),
            manifest(suffix = ""","minSdk":"26""""),
            manifest(suffix = ""","force":true"""),
            """{"versionCode":3}""",
        )
        malformed.forEach { assertThrows(UpdateFailure::class.java) { parseUpdateMetadata(it) } }
    }

    @Test fun onlyDocumentedMissingReleaseIsNormal() {
        assertTrue(noPublishedRelease("""{"error":"no_release"}""", 404))
        assertFalse(noPublishedRelease("""{"error":"not_found"}""", 404))
        assertFalse(noPublishedRelease("""{"error":"no_release"}""", 500))
        assertFalse(noPublishedRelease("not json", 404))
        assertFalse(noPublishedRelease("""{"error":"no_release","extra":true}""", 404))
    }

    @Test fun newerOnlyAndCompatible() {
        val meta = parseUpdateMetadata(manifest(suffix = ""","minSdk":28"""))
        assertEquals(UpdateDecision.AVAILABLE, decideUpdate(meta, 2, 35))
        assertEquals(UpdateDecision.CURRENT, decideUpdate(meta, 3, 35))
        assertEquals(UpdateDecision.OLDER, decideUpdate(meta, 4, 35))
        assertEquals(UpdateDecision.INCOMPATIBLE, decideUpdate(meta, 2, 26))
    }

    @Test fun exactBytesAndShaAndBoundedWritesAndCancellation() {
        val meta = parseUpdateMetadata(manifest())
        val output = ByteArrayOutputStream()
        copyVerifiedArchive(ByteArrayInputStream(apk), output, meta)
        assertArrayEquals(apk, output.toByteArray())
        assertThrows(UpdateFailure::class.java) {
            copyVerifiedArchive(ByteArrayInputStream(apk.dropLast(1).toByteArray()), null, meta)
        }
        val tooLong = ByteArrayOutputStream()
        assertThrows(UpdateFailure::class.java) {
            copyVerifiedArchive(ByteArrayInputStream(apk + byteArrayOf(0)), tooLong, meta)
        }
        assertTrue(tooLong.size().toLong() <= meta.sizeBytes)
        assertThrows(UpdateFailure::class.java) {
            copyVerifiedArchive(ByteArrayInputStream(apk), null, meta.copy(sha256 = "0".repeat(64)))
        }
        assertThrows(CancellationException::class.java) {
            copyVerifiedArchive(ByteArrayInputStream(apk), null, meta, active = { false })
        }
    }

    @Test fun rejectDifferentPackageVersionSignerOrUnsupportedSdk() {
        val meta = parseUpdateMetadata(manifest(suffix = ""","minSdk":26"""))
        val installed = UpdateApkIdentity("com.hebeu.jw", 2, "1.1.0", setOf("signer-a"), 26)
        val candidate = UpdateApkIdentity("com.hebeu.jw", 3, "1.2.0", setOf("signer-a"), 26)
        validateArchive(meta, installed, candidate, 35)
        listOf(
            candidate.copy(packageName = "com.other"),
            candidate.copy(versionCode = 2),
            candidate.copy(versionCode = 4),
            candidate.copy(versionName = "fake"),
            candidate.copy(signerDigests = emptySet()),
            candidate.copy(signerDigests = setOf("signer-b")),
            candidate.copy(signerDigests = setOf("signer-a", "signer-b")),
            candidate.copy(minSdk = 36),
            candidate.copy(minSdk = 27),
        ).forEach { invalid -> assertThrows(UpdateFailure::class.java) { validateArchive(meta, installed, invalid, 35) } }
    }

    @Test fun thirtyMinuteCheckAndVersionSpecificSnoozeOrSkip() {
        val now = 100_000_000L
        assertTrue(automaticCheckDue(now, 0))
        assertFalse(automaticCheckDue(now, now - AUTO_CHECK_INTERVAL_MS + 1))
        assertTrue(automaticCheckDue(now, now - AUTO_CHECK_INTERVAL_MS))
        assertTrue(automaticCheckDue(now, now + 5000))
        assertFalse(canAutoPrompt(3, 3, 0, 0, now))
        assertTrue(canAutoPrompt(4, 3, 0, 0, now))
        assertFalse(canAutoPrompt(3, 0, 3, now - 1000, now))
        assertTrue(canAutoPrompt(4, 0, 3, now - 1000, now))
        assertTrue(canAutoPrompt(3, 0, 3, now - REMIND_LATER_INTERVAL_MS, now))
    }
}
