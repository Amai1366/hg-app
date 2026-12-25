// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.assistant

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.hebeu.jw.parcel.readSelectedScreenshotText
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StudyMaterialDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun sample(suffix: String, block: suspend (File,Uri) -> Unit) = runBlocking {
        val dir = File(context.cacheDir, "exports")
        check(dir.mkdirs() || dir.isDirectory)
        val file = File.createTempFile("desk-test-",suffix,dir)
        try {
            block(file,FileProvider.getUriForFile(context,context.packageName+".files",file))
        } finally { file.delete() }
    }

    @Test fun slideOrderAndSpeakerNotes() = sample(".pptx") { file,uri ->
        ZipOutputStream(file.outputStream()).use { zip ->
            listOf("ppt/slides/slide10.xml" to "第二段","ppt/notesSlides/notesSlide1.xml" to "不读取备注",
                "ppt/slides/slide2.xml" to "第一段").forEach { (name,line) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write("""<a:p xmlns:a="urn:test"><a:r><a:t>$line</a:t></a:r></a:p>""".toByteArray())
                zip.closeEntry()
            }
        }
        val result = importNotes(context,uri)
        assertTrue(result.startsWith("第一段") && result.endsWith("第二段") && "备注" !in result)
    }

    @Test fun noticeFromSyntheticImage() = sample(".png") { file,uri ->
        val bitmap = Bitmap.createBitmap(1350,420,Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.BLACK; textSize=72f }
            canvas.drawText("明天 15:00 提交作业",72f,205f,paint)
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
        } finally { bitmap.recycle() }
        val today = LocalDate.of(2026,12,24)
        val draft = AssistantRules.noticeDraft(readSelectedScreenshotText(context,uri),today)
        assertEquals(today.plusDays(1),draft.date)
        assertEquals(LocalTime.of(15,0),draft.time)
        assertTrue(draft.homework)
    }
}
