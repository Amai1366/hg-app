package com.hebeu.jw.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.*
import androidx.core.content.FileProvider
import com.hebeu.jw.schedule.Occurrence
import java.io.File
import java.io.OutputStream

internal fun timetableSendIntent(ctx: Context, file: File, mime: String, displayName: String): Intent {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file, displayName)
    return Intent(Intent.ACTION_SEND).setType(mime).apply {
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData(displayName, arrayOf(mime), ClipData.Item(uri))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

internal fun writeWeekImage(out: OutputStream, week: Int, courses: List<Occurrence>) {
    require(courses.size in 1..80)
    val days = courses.groupBy { it.date }.toSortedMap()
    require(days.size <= 7)
    // All colors are opaque; RGB_565 caps the largest supported image at ~16 MiB.
    val bitmap = Bitmap.createBitmap(1080, 210 + days.size * 98 + courses.size * 85, Bitmap.Config.RGB_565)
    try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(242,248,245))
        val pen = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG)
        fun line(text: String, x: Float, y: Float, size: Float, width: Float, bold: Boolean = false) {
            pen.textSize = size
            pen.isFakeBoldText = bold
            pen.color = if (bold) Color.rgb(28,61,55) else Color.rgb(48,106,95)
            val fitted = android.text.TextUtils.ellipsize(text,pen,width,android.text.TextUtils.TruncateAt.END)
            canvas.drawText(fitted.toString(), x,y,pen)
        }
        line("HUE   /   第 ${week} 周课表",54f,103f,58f,970f,true)
        var y = 144f
        for ((day, rows) in days) {
            y += 98f
            line("${day.monthValue} 月 ${day.dayOfMonth} 日   周${"一二三四五六日"[day.dayOfWeek.value-1]}",54f,y,36f,940f,true)
            for (row in rows.sortedBy { it.startPeriod }) {
                y += 85f
                pen.color = Color.WHITE
                canvas.drawRoundRect(45f,y-57,1035f,y+19,18f,18f,pen)
                line(row.periodText,68f,y,30f,195f)
                line(row.name,265f,y,32f,495f,true)
                line(row.room,768f,y,28f,245f)
            }
        }
        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out))
    } finally {
        bitmap.recycle()
    }
}
