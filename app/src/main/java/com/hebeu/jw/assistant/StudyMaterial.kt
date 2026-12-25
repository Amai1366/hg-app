// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.assistant

import android.content.Context
import android.net.Uri
import android.os.Build
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class Drill(val prompt: String, val answer: String, val original: String)
internal fun StudyNote.sentences() = text.split(Regex("[。！？；\\n]+")).map { it.trim() }.filter { it.length >= 4 }.distinct()

internal fun StudyNote.drills(): List<Drill> = sentences().mapNotNull { line ->
    val key = Regex("""^(.{2,18}?)(?:是指|是|指的是|：|:|为|包括|等于|=)""").find(line)?.groupValues?.get(1)
        ?: Regex("""[A-Za-z][A-Za-z0-9_-]{2,}|[\u4e00-\u9fa5]{2,4}""").find(line)?.value
    if (key == null || line.length-key.length<3) null else Drill(line.replace(key,"____"),key,line)
}.distinctBy { it.answer }.take(10)

internal fun StudyNote.review(keyword: String): String {
    val rows = sentences()
    val words = text.windowed(2).groupingBy { it }.eachCount()
    val ranked = if (keyword.isBlank()) rows.map { line ->
        line to (line.take(120).windowed(2).sumOf { words[it] ?: 0 }.toDouble()/line.length.coerceAtLeast(12) +
            if (Regex("定义|公式|是指|包括|定理|：").containsMatchIn(line)) 2 else 0)
    }.sortedByDescending { it.second }.map { it.first } else rows.filter { it.contains(keyword.trim(),ignoreCase=true) }
    return ranked.take(8).mapIndexed { i,line -> "${i+1}. ${line.take(280)}" }.joinToString("\n\n").ifBlank { "未找到匹配段落，请换个关键词。" }
}

internal suspend fun importNotes(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    require(uri.scheme == "content")
    val resolver = context.contentResolver
    val type = resolver.getType(uri).orEmpty()
    val content = when {
        type == "application/pdf" && Build.VERSION.SDK_INT >= 35 -> {
            resolver.openFileDescriptor(uri,"r")!!.use { fd ->
                android.graphics.pdf.PdfRenderer(fd).use { doc ->
                    buildString {
                        for (i in 0 until minOf(80,doc.pageCount)) {
                            doc.openPage(i).use { page -> page.textContents.forEach { appendLine(it.text) } }
                            if (length>20000) break
                        }
                    }
                }
            }
        }
        type.startsWith("text/") -> resolver.openInputStream(uri)!!.bufferedReader().use { reader ->
            val buf = CharArray(20001)
            var size = 0
            while (size < buf.size) {
                val n = reader.read(buf,size,buf.size-size)
                if (n<=0) break
                size += n
            }
            String(buf,0,size)
        }
        "openxmlformats" in type -> ZipInputStream(resolver.openInputStream(uri)!!).use { zip ->
            val pages = sortedMapOf<Int,String>()
            val buf = ByteArray(8192)
            var total = 0
            repeat(1500) {
                val entry = zip.nextEntry ?: return@use pages.values.joinToString("\n")
                val page = Regex("""ppt/slides/slide(\d+)\.xml""").matchEntire(entry.name)?.groupValues?.get(1)?.toIntOrNull()
                    ?: if (entry.name=="word/document.xml") 0 else null
                val bytes = java.io.ByteArrayOutputStream()
                while (true) {
                    val n = zip.read(buf)
                    if (n<0) break
                    total += n
                    require(total<=32*1024*1024)
                    if (page!=null) bytes.write(buf,0,n)
                }
                if (page!=null) {
                    val xml = bytes.toString("UTF-8")
                    require("<!DOCTYPE" !in xml)
                    val parser = android.util.Xml.newPullParser()
                    parser.setInput(xml.reader())
                    pages[page] = buildString {
                        while (parser.next()!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT && length<20001) {
                            if (parser.eventType==org.xmlpull.v1.XmlPullParser.START_TAG && parser.name=="t") append(parser.nextText())
                            if (parser.eventType==org.xmlpull.v1.XmlPullParser.END_TAG && parser.name=="p") appendLine()
                        }
                    }
                }
            }
            error("材料过大")
        }
        else -> error("格式不支持")
    }
    content.trim().also { require(it.isNotBlank()) }
}
