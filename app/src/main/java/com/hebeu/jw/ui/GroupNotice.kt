package com.hebeu.jw.ui

/** User-triggered cleanup, editable before extraction. Preserve separate deadlines. */
internal fun groupNotice(raw: String): List<String> {
    val bullet = Regex("""^\s*(?:[（(]?\d{1,2}[、)）]|\d{1,2}\.\s+|[-•●])\s*""")
    val continuation = Regex("^(提交方式|地点|格式|附件|备注|要求|截止时间|请发送|上传至|发送至|交至|提交至|PDF|Word)")
    val rows = mutableListOf<String>()
    raw.replace(Regex("""[；;]\s*(?=\d{1,2}[、)）])"""), "\n").lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach {
        val line = it.replaceFirst(bullet, "")
        if (rows.isNotEmpty() && !bullet.containsMatchIn(it) &&
            (continuation.containsMatchIn(line) || rows.last().lastOrNull() in listOf('，','：',':',','))) {
            rows[rows.lastIndex] += " " + line
        } else if (line.isNotEmpty()) rows.add(line)
    }
    return rows
}

internal fun matchCourse(text: String, courses: List<String>): String {
    val hits = courses.map { it.trim() }.distinct().filter { it.length >= 2 && it in text }
    return hits.singleOrNull().orEmpty()
}

// Split only a second dated instruction to bring something, not a date range.
internal fun splitCarry(text: String): List<String> {
    val boundary = Regex("""[，,。；;]\s*(?=(?:下次(?:上)?课|下节课|[下本这]?(?:周|星期)[一二三四五六日天]|明天|后天)[^，。；]{0,12}(?:携带|带上|带好|带纸))""")
    val parts = text.split(boundary,limit = 2)
    if (parts.size == 2 && "下周" in parts.first() && parts.last().startsWith("周")) {
        // Keep the week explicit when a notice says 下周三提交，周四带纸质版.
        if (Regex("交|作业|截止").containsMatchIn(parts.first())) return listOf(parts.first(),"下"+parts.last())
    }
    return if (parts.size == 2 && Regex("交|作业|截止").containsMatchIn(parts.first())) parts else listOf(text)
}
