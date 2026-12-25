package com.hebeu.jw.data.remote

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** N105515 is a legacy HTML page, not a UTF-8 JSON API. Only this endpoint uses this decoder. */
internal object ProgressPageEncoding {
    private val gb by lazy { Charset.forName("GB18030") }
    private val charsetName = Regex("""\bcharset\s*=\s*["']?\s*([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
    private val meta = Regex("""<meta\b[^>]{0,600}>""", RegexOption.IGNORE_CASE)
    private val vocabulary = listOf("学业情况", "平均学分绩点", "平均绩点", "要求学分", "计划总课程", "课程名称", "培养方案")

    fun decode(bytes: ByteArray, contentType: String): String {
        if (bytes.isEmpty()) return ""
        // A BOM is part of the byte stream and overrides stale HTTP / document metadata.
        fun starts(vararg prefix: Int) = bytes.size >= prefix.size &&
            prefix.indices.all { (bytes[it].toInt() and 255) == prefix[it] }
        val marked = when {
            starts(0xef, 0xbb, 0xbf) -> Charsets.UTF_8 to 3
            starts(0xff, 0xfe) -> Charsets.UTF_16LE to 2
            starts(0xfe, 0xff) -> Charsets.UTF_16BE to 2
            else -> null
        }
        if (marked != null) return strict(bytes, marked.first, marked.second) ?: invalid()

        val utf = strict(bytes, Charsets.UTF_8)
        // Most school responses are UTF-8; an unambiguous Chinese label is a better
        // signal than a proxy's incorrect charset header, and needs no second decode.
        if (utf != null && (vocabulary.any { it in utf } || bytes.all { it >= 0 })) return utf
        val head = String(bytes, 0, minOf(bytes.size, 8192), Charsets.ISO_8859_1)
        fun declaration(text: String) = when (charsetName.find(text)?.groupValues?.get(1)?.lowercase()) {
            "gbk", "gb2312", "gb18030", "gb_2312-80", "cp936", "ms936", "windows-936" -> gb
            "utf-8", "utf8" -> Charsets.UTF_8
            else -> null
        }
        val declared = meta.findAll(head).firstNotNullOfOrNull { declaration(it.value) } ?: declaration(contentType)
        val legacy = strict(bytes, gb)
        if (legacy != null && vocabulary.any { it in legacy }) return legacy
        return when {
            // Don't repair already-corrupted UTF-8 (e.g. literal U+FFFD) as Chinese text.
            declared == gb && legacy != null -> legacy
            utf != null -> utf
            else -> invalid()
        }
    }

    private fun strict(bytes: ByteArray, cs: Charset, skip: Int = 0): String? = try {
        cs.newDecoder().decode(ByteBuffer.wrap(bytes, skip, bytes.size - skip)).toString().takeUnless { text ->
            text.any { it == '\uFFFD' || (it.isISOControl() && it !in "\t\n\r\u000C") }
        }
    } catch (_: CharacterCodingException) {
        null
    }

    private fun invalid(): Nothing = throw ResponseFormatException("无法识别学校学业页面的文字编码，请重试或查看下方教务原网页")
}