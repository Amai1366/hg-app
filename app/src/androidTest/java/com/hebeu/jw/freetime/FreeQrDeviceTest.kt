package com.hebeu.jw.freetime

import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same Android PNG & content-URI path used for camera capture and image import; synthetic fixtures only. */
class FreeQrDeviceTest {
    @Test fun localImageRoundTripAndComparison() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val now = Instant.parse("2026-12-23T08:00:00Z").epochSecond
        val monday = LocalDate.of(2026, 12, 21)
        val own = FreeTime.make(monday, 480, 720, now, listOf(MinuteSpan(480, 600)), emptyList())
        val other = FreeTime.make(monday, 480, 720, now, listOf(MinuteSpan(660, 720)), emptyList())
        val dir = File(context.cacheDir, "exports")
        check(dir.mkdirs() || dir.isDirectory)
        val file = File.createTempFile("synthetic-free-", ".png", dir)
        try {
            val rendered = FreeQr.render(FreeTime.encode(other))
            try { file.outputStream().use { check(rendered.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
            finally { rendered.recycle() }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
            val imported = FreeTime.decode(FreeQr.readImage(context.contentResolver, uri), monday, now)
            assertEquals(other, imported)
            assertEquals(listOf(MinuteSpan(600, 660)), FreeTime.common(listOf(own, imported), monday, now, 60).filter { it.start < 1440 })
        } finally { file.delete() }
    }

    @Test fun refusesNonContentUrisBeforeReading() {
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        for (s in listOf("https://example.invalid/example.png", "file:///invalid.png"))
            assertTrue(runCatching { FreeQr.readImage(resolver, Uri.parse(s)) }.exceptionOrNull() is IllegalArgumentException)
    }
}
