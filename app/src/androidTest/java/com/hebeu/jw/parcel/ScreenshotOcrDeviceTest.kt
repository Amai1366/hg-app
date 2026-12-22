package com.hebeu.jw.parcel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** End-to-end test on Android: a synthetic image, local content URI, APK assets, native OCR, pickup parser. */
class ScreenshotOcrDeviceTest {
    @Test fun readsLabeledNumericPickupFromSyntheticScreenshot() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "exports")
        check(dir.mkdirs() || dir.isDirectory)
        val file = File.createTempFile("ocr-test-", ".png", dir)
        try {
            val image = Bitmap.createBitmap(1000, 300, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(image)
                canvas.drawColor(Color.WHITE)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 72f }
                canvas.drawText("取件码：483729", 64f, 170f, paint)
                file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                image.recycle()
            }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
            assertEquals(listOf("483729"), readScreenshot(context, uri).map { it.code })
        } finally {
            file.delete()
        }
    }

    @Test fun rejectsNetworkAndFileUrisWithoutReadingThem() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (uri in listOf("https://example.invalid/pickup.png", "file:///not-a-screenshot.png")) {
            assertTrue(runCatching { readScreenshot(context, Uri.parse(uri)) }.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
