package com.hebeu.jw

import android.content.Intent
import android.graphics.BitmapFactory
import android.provider.OpenableColumns
import androidx.test.platform.app.InstrumentationRegistry
import com.hebeu.jw.schedule.Occurrence
import com.hebeu.jw.ui.TimetableShareFiles
import com.hebeu.jw.ui.timetableSendIntent
import com.hebeu.jw.ui.writeWeekImage
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TimetableShareDeviceTest {
    @Test fun laterShareCannotChangeEarlierPreviewAndOnlyReadGrantIsOffered() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val date = LocalDate.of(2026, 12, 24)
        fun png(week: Int) = TimetableShareFiles.create(ctx.cacheDir, TimetableShareFiles.Format.WEEK) { out ->
            writeWeekImage(out, week, listOf(Occurrence("qa", date, 1, 2, "合成课程$week", room = "测试教室")))
        }
        val a = png(1)
        try {
            val sendA = timetableSendIntent(ctx, a, "image/png", "week-1.png")
            val uriA = sendA.clipData!!.getItemAt(0).uri!!
            val before = a.readBytes()
            val b = png(2)
            try {
                val sendB = timetableSendIntent(ctx, b, "image/png", "week-2.png")
                val uriB = sendB.clipData!!.getItemAt(0).uri!!
                assertNotEquals(uriA, uriB)
                assertEquals(ctx.packageName + ".files", uriA.authority)
                assertEquals(Intent.ACTION_SEND, sendA.action)
                assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, sendA.flags)
                assertEquals("image/png", sendA.type)
                assertEquals("image/png", sendA.clipData!!.description.getMimeType(0))
                @Suppress("DEPRECATION") val stream = sendA.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                assertEquals(uriA, stream)
                val actual = ctx.contentResolver.openInputStream(uriA)!!.use { it.readBytes() }
                assertArrayEquals(before, actual)
                assertFalse(actual.contentEquals(b.readBytes()))
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(actual, 0, actual.size, opts)
                assertEquals(1080, opts.outWidth)
                assertTrue(opts.outHeight > 200)
                val name = ctx.contentResolver.query(uriA, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)!!.use {
                    assertTrue(it.moveToFirst()); it.getString(0)
                }
                assertEquals("week-1.png", name)
            } finally { b.delete() }
        } finally { a.delete() }
    }
}
