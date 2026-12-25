package com.hebeu.jw.parcel

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Decode at most one image / construct at most one native OCR engine at a time.
private val ocrLock = Mutex()

/** Only the selected content URI is read. No screenshot, OCR transcript or URI is saved or transmitted. */
internal suspend fun readScreenshot(context: Context, uri: Uri): List<LocalPickup> =
    parseScreenshotText(readSelectedScreenshotText(context, uri), System.currentTimeMillis())

internal suspend fun readSelectedScreenshotText(context: Context, uri: Uri): String =
    withContext(Dispatchers.IO) {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT) { "请选择系统图片选择器中的截图" }
        val app = context.applicationContext
        ocrLock.withLock {
            val root = ensureOcrModels(app)
            currentCoroutineContext().ensureActive()
            val bitmap = decodeScreenshot(app.contentResolver, uri)
            val text = try {
                val engine = TessBaseAPI()
                try {
                    check(engine.init(root.absolutePath, "chi_sim+eng", TessBaseAPI.OEM_LSTM_ONLY))
                    engine.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
                    engine.setImage(bitmap)
                    engine.getUTF8Text().orEmpty()
                } finally {
                    engine.recycle()
                }
            } catch (error: LinkageError) {
                throw IllegalStateException("设备无法载入本机文字识别引擎", error)
            } finally {
                bitmap.recycle()
            }
            currentCoroutineContext().ensureActive()
            text
        }
    }

private fun decodeScreenshot(resolver: ContentResolver, uri: Uri): Bitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    val w = options.outWidth.toLong()
    val h = options.outHeight.toLong()
    require(w > 0 && h > 0)
    var sample = 1
    while (true) {
        val scaledW = (w + sample - 1) / sample
        val scaledH = (h + sample - 1) / sample
        if (maxOf(scaledW, scaledH) <= 3200 && scaledW * scaledH <= 4_000_000) break
        sample *= 2
    }
    options.apply {
        inJustDecodeBounds = false
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return requireNotNull(resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) })
}

// Tesseract often adds Western word spaces inside Chinese labels. Keep line breaks,
// code characters and boundaries between Latin tokens exactly as recognized.
private val betweenHan = Regex("(?<=[\\u3400-\\u9fff])[ \\t]+(?=[\\u3400-\\u9fff])")

// Sparse-text OCR may split a full-width colon into ";:". Correct this only after
// an explicit pickup label and before an alphanumeric character, never in the code itself.
private val splitLabelColon = Regex(
    "(取件码|取货码|提货码|取包码|取件编号|提取码)[ \\t]*;[ \\t]*:(?=[ \\t]*[A-Za-z0-9])"
)

internal fun parseScreenshotText(raw: String, at: Long): List<LocalPickup> {
    val text = betweenHan.replace(PickupImport.normalize(raw), "")
    return PickupImport.parse(splitLabelColon.replace(text, "$1:"), "截图", at, automatic = false)
}

internal val screenshotModelHashes = mapOf(
    "chi_sim" to "a5fcb6f0db1e1d6d8522f39db4e848f05984669172e584e8d76b6b3141e1f730",
    "eng" to "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
)

/** Tesseract needs paths. Install only public, packaged language models in private cache, atomically. */
private fun ensureOcrModels(context: Context): File {
    val root = File(context.cacheDir, "ocr-models/fast-4.1.0")
    val tessdata = File(root, "tessdata")
    check(tessdata.mkdirs() || tessdata.isDirectory)
    for ((language, expected) in screenshotModelHashes) {
        val name = "$language.traineddata"
        val target = File(tessdata, name)
        if (target.isFile && target.inputStream().use { digestHex(it) } == expected) continue
        val tmp = File.createTempFile("model-", ".part", tessdata)
        try {
            val hash = context.assets.open("ocr/tessdata/$name").use { asset ->
                tmp.outputStream().use { output -> digestHex(asset) { it.copyTo(output) } }
            }
            check(hash == expected) { "OCR 语言模型校验失败" }
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }
    return root
}

private fun digestHex(input: InputStream, consume: (InputStream) -> Unit = { stream ->
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (stream.read(buffer) != -1) { /* update digest without retaining the model */ }
}): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(input, digest).use(consume)
    return digest.digest().joinToString("") { "%02x".format(it) }
}
