package com.hebeu.jw.freetime

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.BarcodeFormat

internal object FreeQr {
    fun render(text: String): Bitmap {
        require(text.length in 1..FreeTime.LIMIT)
        val grid = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 512, 512, mapOf(EncodeHintType.MARGIN to 4))
        val pixels = IntArray(grid.width * grid.height) { i ->
            if (grid[i % grid.width, i / grid.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
        return Bitmap.createBitmap(pixels, grid.width, grid.height, Bitmap.Config.ARGB_8888)
    }

    /** Bounded private reads only; no remote URL retrieval nor saving imported images. */
    fun readImage(resolver: ContentResolver, uri: Uri): String {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT) { "请选择本地图片。" }
        val maxBytes = 16 * 1024 * 1024
        val raw = requireNotNull(resolver.openInputStream(uri)).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                require(out.size() + n <= maxBytes) { "图片太大，请先裁剪二维码。" }
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
        val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, opt)
        require(opt.outWidth in 1..32000 && opt.outHeight in 1..32000) { "无法读取图片，请选择二维码截图。" }
        opt.inJustDecodeBounds = false
        var sample = 1
        while (maxOf(opt.outWidth, opt.outHeight) / sample > 1800) sample *= 2
        opt.inSampleSize = sample
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(raw, 0, raw.size, opt)) { "图片解码失败。" }
        return try { decode(bitmap) } finally { bitmap.recycle() }
    }

    private fun decode(bitmap: Bitmap): String {
        val w = bitmap.width; val h = bitmap.height
        require(w.toLong() * h <= 3_300_000)
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val image = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, pixels)))
        return try { QRCodeReader().decode(image, mapOf(DecodeHintType.TRY_HARDER to true)).text }
        catch (_: com.google.zxing.ReaderException) { throw IllegalArgumentException("没有识别到二维码，请裁剪清晰图片再试。") }
    }
}
