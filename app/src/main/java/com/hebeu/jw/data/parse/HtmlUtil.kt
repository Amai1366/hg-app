package com.hebeu.jw.data.parse

object HtmlUtil {
    private val scriptStyle = Regex("(?is)<(script|style)[^>]*>.*?</\\1>")
    private val tag = Regex("(?s)<[^>]+>")
    private val spaces = Regex("\\s+")

    fun clean(input: String?): String {
        if (input.isNullOrEmpty()) return ""
        var s = scriptStyle.replace(input, " ")
        s = tag.replace(s, " ")
        s = decodeEntities(s)
        return spaces.replace(s.replace('\u00A0', ' '), " ").trim()
    }

    fun decodeEntities(s: String): String {
        var out = s
            .replace("&nbsp;", " ")
            .replace("&ensp;", " ")
            .replace("&emsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        out = Regex("&#x([0-9a-fA-F]+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.takeIf { Character.isValidCodePoint(it) && it !in 0xD800..0xDFFF }
                ?.let { String(Character.toChars(it)) } ?: m.value
        }
        out = Regex("&#(\\d+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { Character.isValidCodePoint(it) && it !in 0xD800..0xDFFF }
                ?.let { String(Character.toChars(it)) } ?: m.value
        }
        return out
    }

    /** 读取 HTML 标签里的属性值，支持双引号 / 单引号 / 无引号。 */
    fun attr(tag: String, name: String): String? {
        val r = Regex("""\b${Regex.escape(name)}\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""", RegexOption.IGNORE_CASE)
        val m = r.find(tag) ?: return null
        return m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }
    }

    /** 解析页面里所有 hidden input：name -> value。 */
    fun hiddenInputs(html: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (m in Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html)) {
            val tag = m.value
            val type = attr(tag, "type")?.lowercase() ?: continue
            if (type != "hidden") continue
            val name = attr(tag, "name") ?: continue
            out[name] = attr(tag, "value").orEmpty()
        }
        return out
    }
}
