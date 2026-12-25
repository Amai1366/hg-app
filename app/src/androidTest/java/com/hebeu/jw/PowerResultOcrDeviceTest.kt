package com.hebeu.jw.power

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

/** Public network build, synthetic screenshot; verifies real on-device Tesseract and the result parser. */
class PowerResultOcrDeviceTest {
    @Test fun recognizesRoomAndBalanceWithoutUsingTheRechargeValue() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "exports")
        check(dir.mkdirs() || dir.isDirectory)
        val file = File.createTempFile("power-ocr-test-", ".png", dir)
        try {
            val bitmap = Bitmap.createBitmap(1000, 640, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.WHITE)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 66f }
                canvas.drawText("房间：308", 52f, 130f, paint)
                canvas.drawText("余额：12.60元", 52f, 277f, paint)
                canvas.drawText("充值金额：50元", 52f, 420f, paint)
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { bitmap.recycle() }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
            assertEquals(listOf(PowerResult("308",12600,"元")), readPowerScreenshot(context,uri))
        } finally { file.delete() }
    }
    @Test fun doesNotFollowNetworkOrFileUris() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (uri in listOf("https://example.invalid/power.png","file:///not-a-screenshot.png")) {
            assertTrue(runCatching { readPowerScreenshot(context,Uri.parse(uri)) }.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
