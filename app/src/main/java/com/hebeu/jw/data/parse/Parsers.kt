package com.hebeu.jw.data.parse

import com.hebeu.jw.data.model.CourseSession
import com.hebeu.jw.data.model.ExamItem
import com.hebeu.jw.data.model.GenericRow
import com.hebeu.jw.data.model.GradeItem
import com.hebeu.jw.data.model.GradeStats
import com.hebeu.jw.data.model.MenuItem
import com.hebeu.jw.data.model.NoticeItem
import com.hebeu.jw.data.model.ProfileField
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.model.TermInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

private val json = Json { ignoreUnknownKeys = true; isLenient = true }

// ------------------------------------------------------------------ JSON 辅助

fun JsonObject.text(vararg keys: String): String {
    for (k in keys) {
        val el = this[k] ?: continue
        if (el is JsonNull) continue
        if (el !is JsonPrimitive) continue
        val s = el.content.trim()
        if (s.isNotEmpty()) return s
    }
    return ""
}

fun JsonObject.rawMap(): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    for ((k, v) in this) {
        if (v is JsonPrimitive && v !is JsonNull) {
            val c = v.content.trim()
            if (c.isNotEmpty()) out[k] = c
        }
    }
    return out
}

// ------------------------------------------------------------------ 周次 / 节次

object WeekParser {
    private val range = Regex("""(\d+)\s*[-~—–至]\s*(\d+)""")
    private val single = Regex("""\d+""")

    /** 解析 "1-16周(单)"、"1-8,10-16周" 之类的周次描述。 */
    fun parse(zcd: String?): Set<Int> {
        if (zcd.isNullOrBlank()) return emptySet()
        val result = sortedSetOf<Int>()
        val text = zcd.replace("，", ",").replace("；", ",").replace(";", ",").replace("、", ",")
        for (rawPart in text.split(",")) {
            val part = rawPart.trim()
            if (part.isEmpty()) continue
            val odd = part.contains("单")
            val even = part.contains("双")
            val r = range.find(part)
            val weeks: List<Int> = if (r != null) {
                val a = r.groupValues[1].toIntOrNull() ?: continue
                val b = r.groupValues[2].toIntOrNull() ?: continue
                // 先限制区间再枚举，异常输入不能触发超大集合分配。
                if (a !in 1..30 || b !in 1..30) continue
                (minOf(a, b)..maxOf(a, b)).toList()
            } else {
                single.findAll(part).mapNotNull { it.value.toIntOrNull() }.toList()
            }
            for (w in weeks) {
                if (w !in 1..30) continue
                if (odd && w % 2 == 0) continue
                if (even && w % 2 == 1) continue
                result.add(w)
            }
        }
        return result
    }

    /** 解析 "1-2" / "3-4节" / "5" 之类的节次描述。 */
    fun parsePeriods(jcs: String?): Pair<Int, Int>? {
        val s = jcs?.trim().orEmpty()
        if (s.isEmpty()) return null
        val r = range.find(s)
        if (r != null) {
            val a = r.groupValues[1].toIntOrNull() ?: return null
            val b = r.groupValues[2].toIntOrNull() ?: return null
            val start = minOf(a, b)
            val end = maxOf(a, b)
            if (start !in 1..14 || end > 14) return null
            return start to end
        }
        val n = single.find(s)?.value?.toIntOrNull() ?: return null
        if (n !in 1..14) return null
        return n to n
    }

    fun weekdayOf(o: JsonObject): Int {
        o.text("xqj", "xqj2", "weekday").toIntOrNull()?.let { if (it in 1..7) return it }
        val name = o.text("xqjmc", "xqjmc2", "weekdayName")
        val idx = listOf("一", "二", "三", "四", "五", "六", "日", "天").indexOfFirst { name.contains(it) }
        return if (idx >= 0) {
            if (idx == 7) 7 else idx + 1
        } else 0
    }
}

// ------------------------------------------------------------------ 课表

fun scheduleLooksValid(jsonText: String): Boolean {
    val t = jsonText.trim()
    if (!t.startsWith("{")) return t.startsWith("[")
    val obj = runCatching { json.parseToJsonElement(t) as? JsonObject }.getOrNull() ?: return false
    return obj.containsKey("kbList") || obj.containsKey("items")
}

fun parseSchedule(jsonText: String, term: Term): ScheduleData {
    val root = json.parseToJsonElement(jsonText)
    val obj = root as? JsonObject
    val kbArr = (obj?.get("kbList") as? JsonArray) ?: (obj?.get("items") as? JsonArray) ?: (root as? JsonArray)
    val sessions = kbArr?.mapNotNull { el -> (el as? JsonObject)?.let { parseCourse(it, false) } } ?: emptyList()
    val sjkArr = obj?.get("sjkList") as? JsonArray
    val practical = sjkArr?.mapNotNull { el -> (el as? JsonObject)?.let { parseCourse(it, true) } } ?: emptyList()
    return ScheduleData(term = term, sessions = sessions, practical = practical, rawJson = jsonText)
}

private fun parseCourse(o: JsonObject, practical: Boolean): CourseSession? {
    val name = o.text("kcmc", "courseName")
    if (name.isEmpty()) return null
    val weekday = WeekParser.weekdayOf(o)
    val periods = WeekParser.parsePeriods(o.text("jcs", "jcs2", "skjc"))
    val zcd = o.text("zcd", "zcd2").ifBlank { if (practical) o.text("qsjsz") else "" }
    if (!practical && (weekday !in 1..7 || periods == null)) return null
    return CourseSession(
        name = name,
        teacher = o.text("xm", "jsxm", "teacher"),
        weekday = weekday,
        startPeriod = periods?.first ?: 0,
        endPeriod = periods?.second ?: 0,
        weeks = WeekParser.parse(zcd),
        weeksRaw = zcd,
        room = o.text("cdmc", "cdmc2", "room"),
        campus = o.text("xqmc", "campus"),
        className = o.text("jxbmc", "jxbmc2"),
        courseCode = o.text("kch", "kch2"),
        credit = o.text("xf", "credit"),
        groupName = o.text("jxdm", "jxbh", "bh"),
    )
}

// ------------------------------------------------------------------ 成绩

fun prettyTermLabel(label: String): String {
    val t = Term.fromLabel(label) ?: return label
    return "${t.year}-${t.year + 1} 学年第${Term.cn(t.number)}学期"
}

fun termSortKey(label: String): String {
    val t = Term.fromLabel(label) ?: return label
    return "${t.year}-${t.number}"
}

fun parseGrades(jsonText: String): List<GradeItem> {
    val root = json.parseToJsonElement(jsonText)
    val arr = ((root as? JsonObject)?.get("items") as? JsonArray) ?: (root as? JsonArray) ?: return emptyList()
    return arr.mapIndexedNotNull { idx, el -> (el as? JsonObject)?.let { parseGrade(it, idx) } }
}

private fun parseGrade(o: JsonObject, idx: Int): GradeItem? {
    val name = o.text("kcmc", "kcmc2", "courseName")
    if (name.isEmpty()) return null
    val score = o.text("cj", "cj2", "zcj", "score")
    val gpa = o.text("jd", "gpa", "xfjd").toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
    val credit = o.text("xf", "credit", "xf2").toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
    val rawTerm = o.text("kksj", "kksj2", "term")
    val xnm = o.text("xnm", "xnm2")
    val xqm = o.text("xqm", "xqm2")
    val termLabel = when {
        rawTerm.isNotEmpty() -> rawTerm
        xnm.isNotEmpty() -> Term.from(xnm, xqm)?.let { "${it.year}-${it.year + 1} 学年第${Term.cn(it.number)}学期" } ?: xnm
        else -> ""
    }
    return GradeItem(
        courseName = name,
        courseCode = o.text("kch", "kch2"),
        score = score,
        scoreValue = score.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 },
        gpa = gpa,
        credit = credit,
        termLabel = prettyTermLabel(termLabel),
        termKey = termSortKey(termLabel),
        nature = o.text("kcxz", "kcxz2", "kcxzmc"),
        category = o.text("kcgs", "kcgs2", "kcgsmc"),
        examType = o.text("khfs", "ksfs", "xsfs"),
        teacher = o.text("jsxm", "teacher"),
        hours = o.text("zhxs", "zxs", "xs"),
        raw = o.rawMap() - "xm",
        order = idx,
    )
}

fun computeStats(grades: List<GradeItem>): GradeStats {
    val numeric = grades.filter { it.scoreValue != null }
    val wSum = numeric.sumOf { (it.scoreValue ?: 0.0) * (it.credit ?: 0.0) }
    val wCredit = numeric.sumOf { it.credit ?: 0.0 }
    val weightedAvg = when {
        wCredit > 0 -> wSum / wCredit
        else -> null
    }
    val gpaRows = grades.filter { it.gpa != null && (it.passed || it.failed) }
    val gSum = gpaRows.sumOf { (it.gpa ?: 0.0) * (it.credit ?: 0.0) }
    val gCredit = gpaRows.sumOf { it.credit ?: 0.0 }
    val avgGpa = when {
        gCredit > 0 -> gSum / gCredit
        else -> null
    }
    return GradeStats(
        weightedAvg = weightedAvg,
        avgGpa = avgGpa,
        totalCredits = grades.sumOf { it.credit ?: 0.0 },
        passedCredits = grades.filter { it.passed }.sumOf { it.credit ?: 0.0 },
        courseCount = grades.size,
        failCount = grades.count { it.failed },
        scoredCount = numeric.size, weightedCount = numeric.count { (it.credit ?: 0.0) > 0 },
        gpaCount = gpaRows.size, weightedGpaCount = gpaRows.count { (it.credit ?: 0.0) > 0 },
    )
}

// ------------------------------------------------------------------ 考试

fun parseExams(jsonText: String): List<ExamItem> {
    val root = json.parseToJsonElement(jsonText)
    val arr = ((root as? JsonObject)?.get("items") as? JsonArray) ?: (root as? JsonArray) ?: return emptyList()
    return arr.mapIndexedNotNull { idx, el -> (el as? JsonObject)?.let { parseExam(it, idx) } }
        .sortedWith(compareBy<ExamItem> { it.date.ifEmpty { "9999" } }.thenBy { it.startTime }.thenBy { it.order })
}

private fun parseExam(o: JsonObject, idx: Int): ExamItem? {
    val name = o.text("kcmc", "kcmc2", "courseName")
    if (name.isEmpty()) return null
    val rawTime = o.text("kssj", "kssjms", "ksrqmc", "time")
    val rawDate = o.text("ksrq", "ksrq2", "date")
    val date = examDate(rawDate).ifBlank { examDate(rawTime) }
    val times = examTimes(rawTime.ifBlank { rawDate })
    val start = times.firstOrNull().orEmpty()
    val end = (examTimes(o.text("jssj", "ksjssj")).firstOrNull() ?: times.getOrNull(1))
        ?.takeIf { it > start }.orEmpty()
    val jxl = o.text("jxlmc", "jxl")
    val cd = o.text("cdmc", "cd", "ksdd", "jsmc")
    val room = if (jxl.isNotEmpty() && cd.isNotEmpty() && !cd.contains(jxl)) "$jxl $cd" else cd.ifEmpty { jxl }
    return ExamItem(
        courseName = name,
        courseCode = o.text("kch", "kch2"),
        time = listOf(rawDate, rawTime).filter { it.isNotEmpty() }.distinct().joinToString(" "),
        date = date,
        startTime = start,
        endTime = end,
        room = room,
        seat = o.text("zwh", "zwhmc", "zw"),
        examName = o.text("ksmc", "ksmc2", "kslxmc", "examName"),
        campus = o.text("xqmc", "xqmc2"),
        teacher = o.text("xm", "jsxm", "jxbmc"),
        raw = o.rawMap(),
        order = idx,
    )
}

private val datePattern = Regex("""(?<!\d)(\d{4})\s*[-/年.]\s*(\d{1,2})\s*[-/月.]\s*(\d{1,2})(?!\d)""")
private val timePattern = Regex("""(?<![\d:])(\d{1,2}):(\d{2})(?!\d)""")

private fun examDate(text: String): String {
    val parts = datePattern.find(text)?.groupValues ?: return ""
    return runCatching { java.time.LocalDate.of(parts[1].toInt(), parts[2].toInt(), parts[3].toInt()).toString() }
        .getOrDefault("")
}

private fun examTimes(text: String): List<String> =
    timePattern.findAll(text.replace('：', ':')).take(2).map { match ->
        val (hour, minute) = match.destructured
        if (hour.toInt() in 0..23 && minute.toInt() in 0..59) hour.padStart(2, '0') + ":" + minute else ""
    }.toList()

// ------------------------------------------------------------------ 个人信息

fun parseProfile(html: String): List<ProfileField> {
    val out = LinkedHashMap<String, String>()

    val labelRegex = Regex("""<label[^>]*>(.*?)</label>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    val staticRegex = Regex(
        """<[a-z]+[^>]*class=["'][^"']*form-control-static[^"']*["'][^>]*>(.*?)</[a-z]+>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    val statics = staticRegex.findAll(html).map { it.range.first to HtmlUtil.clean(it.groupValues[1]) }.toList()
    val labels = labelRegex.findAll(html).toList()
    for ((index, lm) in labels.withIndex()) {
        val key = HtmlUtil.clean(lm.groupValues[1]).trimEnd('：', ':')
        if (key.isEmpty() || key.length > 24) continue
        val nextLabel = labels.getOrNull(index + 1)?.range?.first ?: html.length
        val next = statics.firstOrNull { it.first in (lm.range.last + 1) until nextLabel && it.first - lm.range.last < 700 } ?: continue
        if (next.second.isNotEmpty()) out.putIfAbsent(key, next.second)
    }

    if (out.size < 3) {
        val rowRegex = Regex("""<tr[^>]*>(.*?)</tr>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val cellRegex = Regex("""<t[hd][^>]*>(.*?)</t[hd]>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        for (rm in rowRegex.findAll(html)) {
            val cells = cellRegex.findAll(rm.groupValues[1]).map { HtmlUtil.clean(it.groupValues[1]) }.toList()
            var i = 0
            while (i + 1 < cells.size) {
                val k = cells[i].trimEnd('：', ':')
                val v = cells[i + 1]
                if (k.isNotEmpty() && k.length <= 24 && v.isNotEmpty()) out.putIfAbsent(k, v)
                i += 2
            }
        }
    }
    return out.map { ProfileField(it.key, it.value) }
}

// ------------------------------------------------------------------ 菜单

fun groupOfPath(path: String): String {
    val seg = path.trimStart('/').substringBefore('/')
    return when (seg) {
        "kbcx", "kbdy" -> "学习"
        "cjcx" -> "成绩"
        "kwgl" -> "考试"
        "xsxk", "xkcx" -> "选课"
        "xspjgl" -> "教学评价"
        "xspyfagl", "jxzxjhgl" -> "培养方案"
        "xsxxxggl", "xjkp", "xjyj", "xsxy" -> "学籍信息"
        "jcydgl" -> "教材"
        "cdjy" -> "教室"
        "bygl", "xsbysjgl", "xbysjgl" -> "毕业"
        else -> "其他"
    }
}

fun parseMenu(html: String): List<MenuItem> {
    val out = LinkedHashMap<String, MenuItem>()
    val aRegex = Regex("""<a\b([^>]*)>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    val pathRegex = Regex("""/?([a-zA-Z0-9_]+/[a-zA-Z0-9_]+\.html(?:\?[^'"\s)]*)?)""")
    for (m in aRegex.findAll(html)) {
        val attrs = m.groupValues[1]
        val tag = "<a $attrs>"
        val inner = HtmlUtil.clean(m.groupValues[2])
        val onclick = HtmlUtil.attr(tag, "onclick").orEmpty()
        val href = HtmlUtil.attr(tag, "href").orEmpty()
        val blob = "$onclick $href"
        val pm = pathRegex.find(blob) ?: continue
        var path = pm.groupValues[1]
        if (!path.startsWith("/")) path = "/$path"
        if (path.contains("login_slogin") || path.contains("index_initMenu") || path.contains("logout") || path.contains("init_cxBrowser")) continue

        var title = inner
        if (title.isEmpty() || title.length > 30) {
            title = Regex("""['"]([^'"]*[\u4e00-\u9fa5][^'"]*)['"]""").find(onclick)?.groupValues?.get(1)?.trim().orEmpty()
        }
        if (title.isEmpty() || title.length > 30) continue
        val gn = Regex("""gnmkdm=([A-Za-z0-9]+)""").find(blob)?.groupValues?.get(1).orEmpty()
        val item = MenuItem(title = title, path = path, gn = gn, group = groupOfPath(path), source = "menu")
        if (!out.containsKey(path)) out[path] = item
    }
    return out.values.toList()
}

// ------------------------------------------------------------------ 学期 / 当前周

data class SelectOption(val value: String, val label: String, val selected: Boolean)

fun extractSelectOptions(html: String, name: String): List<SelectOption> {
    val sel = Regex(
        """<select\b[^>]*\bname\s*=\s*["']${Regex.escape(name)}["'][^>]*>(.*?)</select>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    ).find(html) ?: return emptyList()
    val out = ArrayList<SelectOption>()
    for (m in Regex("""<option\b([^>]*)>(.*?)</option>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(sel.groupValues[1])) {
        val attrs = m.groupValues[1]
        val value = HtmlUtil.attr("<option $attrs>", "value") ?: HtmlUtil.clean(m.groupValues[2])
        val selected = Regex("""\bselected\b""", RegexOption.IGNORE_CASE).containsMatchIn(attrs)
        out.add(SelectOption(value.trim(), HtmlUtil.clean(m.groupValues[2]), selected))
    }
    return out
}

fun parseCurrentWeek(html: String): Int? {
    for (match in Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html)) {
        val tag = match.value
        if (listOf("id", "name").any { HtmlUtil.attr(tag, it).equals("dqzc", true) }) {
            HtmlUtil.attr(tag, "value")?.trim()?.toIntOrNull()?.takeIf { it in 1..30 }?.let { return it }
        }
    }
    val script = Regex("""\b(?:var|const|let)\s+dqzc\s*=\s*["']?(\d{1,2})(?!\d)""")
    script.find(html)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..30 }?.let { return it }
    extractSelectOptions(html, "zc").firstOrNull { it.selected }?.value?.toIntOrNull()?.let { if (it in 1..30) return it }
    return null
}

fun parseTermInfo(html: String): TermInfo? {
    val years = extractSelectOptions(html, "xnm")
    val termsSel = extractSelectOptions(html, "xqm")
    val numbers = termsSel.mapNotNull { sel ->
        when (sel.value.trim()) {
            "3" -> 1
            "12" -> 2
            "16" -> 3
            else -> null
        }
    }.distinct().ifEmpty { listOf(1, 2) }

    val terms = ArrayList<Term>()
    for (y in years) {
        val year = y.value.trim().toIntOrNull() ?: continue
        if (year < 1990 || year > 2100) continue
        for (n in numbers) terms.add(Term(year, n))
    }
    if (terms.isEmpty()) return null

    val selYear = years.filter { it.selected }.singleOrNull()?.value?.trim()
    val selNum = when (termsSel.filter { it.selected }.singleOrNull()?.value?.trim()) {
        "3" -> 1
        "12" -> 2
        "16" -> 3
        else -> null
    }
    val confirmed = selYear?.toIntOrNull()?.let { y -> selNum?.let { n -> Term(y, n) } }?.takeIf { it in terms }
    val current = confirmed ?: Term.heuristic()
    val week = if (confirmed == null) null else parseCurrentWeek(html)
    val sorted = terms.distinct().sortedWith(compareByDescending<Term> { it.year }.thenByDescending { it.number })
    return TermInfo(terms = (sorted + current).distinct(), current = current, currentWeek = week, weekEstimated = week == null, termEstimated = confirmed == null)
}

// ------------------------------------------------------------------ 通知

fun parseNotices(jsonText: String?, html: String?): List<NoticeItem> {
    val out = ArrayList<NoticeItem>()
    if (!jsonText.isNullOrBlank()) {
        runCatching {
            val root = json.parseToJsonElement(jsonText)
            val arr = ((root as? JsonObject)?.get("items") as? JsonArray) ?: (root as? JsonArray)
            arr?.forEach { el ->
                val o = el as? JsonObject ?: return@forEach
                val title = o.text("bt", "title", "xwbt", "xxbt", "noticeTitle")
                if (title.isEmpty()) return@forEach
                // 正方通知栏正文在 xxnr 字段里，取到后可直接原生阅读，不必再跳网页。
                val fullContent = o.text("xxnr", "nr", "zw", "content", "zy")
                val content = fullContent.take(64_000)
                val date = o.text("cjsj", "fbsj", "fbrq", "fbsjstr", "time", "rq").take(19)
                val url = o.text("url", "wz", "lj", "link")
                val explicitId = o.text("id", "w_id", "xwid", "tzggid", "noticeId")
                val id = explicitId.ifEmpty {
                    java.util.UUID.nameUUIDFromBytes(listOf(title, date, url, content.takeIf { date.isEmpty() && url.isEmpty() }.orEmpty()).joinToString("\u0000").toByteArray()).toString()
                }
                out.add(
                    NoticeItem(
                        id = id, title = title, date = date, url = url,
                        summary = content.take(200), content = content, truncated = fullContent.length > content.length, serverId = explicitId.isNotBlank(),
                    )
                )
            }
        }
    }
    if (out.isEmpty() && !html.isNullOrBlank()) {
        val aRegex = Regex("""<a\b([^>]*)>(.*?)</a>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        for (m in aRegex.findAll(html)) {
            val tag = "<a ${m.groupValues[1]}>"
            val title = HtmlUtil.clean(m.groupValues[2])
            val href = HtmlUtil.attr(tag, "href").orEmpty()
            if (title.length < 8 || title.length > 90) continue
            if (!(href.contains("View") || href.contains("view") || href.contains("xw") || href.contains("tzgg") || href.contains("notice") || href.contains("dbsy"))) continue
            val id = Regex("""(?:xwid|id|wid)=([A-Za-z0-9\-]+)""").find(href)?.groupValues?.get(1) ?: href.hashCode().toString()
            val url = when {
                href.startsWith("http") -> href
                href.startsWith("/") -> href
                else -> "/xtgl/$href"
            }
            out.add(NoticeItem(id = id, title = title, url = url))
        }
    }
    return out.distinctBy { it.id }
}

// ------------------------------------------------------------------ 通用 jqGrid 列表

val FIELD_LABELS: Map<String, String> = mapOf(
    "kcmc" to "课程名称", "kch" to "课程代码", "kcbm" to "课程编码", "xf" to "学分", "jd" to "绩点", "cj" to "成绩",
    "kksj" to "开课学期", "kcxz" to "课程性质", "kcgs" to "课程归属", "jxbmc" to "教学班", "xm" to "教师", "jsxm" to "教师",
    "zcd" to "周次", "jcs" to "节次", "cdmc" to "教室", "xqmc" to "校区", "xqj" to "星期", "xqjmc" to "星期",
    "kssj" to "考试时间", "ksrq" to "考试日期", "zwh" to "座位号", "ksmc" to "考试名称", "ksfs" to "考试方式",
    "bt" to "标题", "fbsj" to "发布时间", "cjsj" to "创建时间", "fbrq" to "发布日期",
    "xh" to "学号", "zymc" to "专业", "bjmc" to "班级", "yxmc" to "学院", "xy" to "学院", "zy" to "专业", "bj" to "班级",
    "njdm" to "年级", "nj" to "年级", "pycc" to "培养层次", "xznx" to "学制", "rxrq" to "入学日期", "xb" to "性别",
    "mz" to "民族", "zzmm" to "政治面貌", "csrq" to "出生日期", "sfzh" to "身份证号", "lxdh" to "联系电话", "txdz" to "通讯地址",
    "bz" to "备注", "sm" to "说明", "pymb" to "培养模板", "fz" to "分值", "zxs" to "总学时", "zhxs" to "总学时", "khfs" to "考核方式",
    "xsfs" to "修读方式", "ggxh" to "规格型号", "zz" to "作者", "cbs" to "出版社", "isbn" to "ISBN", "dj" to "单价", "sl" to "数量",
    "skxq" to "上课星期", "skjc" to "上课节次", "jcmc" to "节次名称", "rjmc" to "节次", "jssj" to "结束时间", "sksj" to "上课时间",
    "dd" to "地点", "sxr" to "使用人", "syyy" to "使用原因", "zt" to "状态", "sj" to "时间", "nr" to "内容", "lx" to "类型",
    "mc" to "名称", "dm" to "代码", "yq" to "校区", "kkbm" to "开课部门", "kkxy" to "开课学院", "ksxz" to "考试性质",
    "jxbz" to "教学班组成", "bkmc" to "板块名称", "kzmc" to "课程组", "zyfx" to "专业方向", "sfyx" to "是否有效",
    "lhmc" to "教学楼", "cdbh" to "教室编号", "cdlbmc" to "教室类别", "cdejlmc" to "教室二级类别", "cdjylxmc" to "教室类型",
    "zws" to "座位数", "kxzws" to "可用座位", "lh" to "教学楼",
    "xnmc" to "学年", "xqhmc" to "校区", "kkxymc" to "开课学院", "jsxx" to "教师信息", "rwzxs" to "任务周学时",
    "qsjsz" to "起止周", "xkbjmc" to "选课班级", "kklxmc" to "课程类型", "kkztmc" to "开课状态", "sfjf" to "是否缴费",
    "tjztmc" to "评价状态", "zcmc" to "职称", "jzgmc" to "教师", "xksj" to "选课时间",
)

private val TITLE_KEYS = listOf("kcmc", "mc", "bt", "title", "xwbt", "jcmc", "cdmc", "xm", "name", "zymc", "bjmc")

private val INTERNAL_KEY_PATTERNS = listOf(
    Regex("""^id$"""),
    Regex("""_id$"""),
    Regex("""^(jx|kc|cd|xq|zy|bh|jg|nj|kk|py|fx|xs|bj)[0-9a-z_]*id$"""),
    Regex("""^querymodel"""),
    Regex("""^total"""),
    Regex("""^row"""),
    Regex("""^rn$"""),
    Regex("""^index$"""),
)

fun isInternalKey(key: String): Boolean {
    val k = key.lowercase()
    if (FIELD_LABELS.containsKey(k)) return false
    return INTERNAL_KEY_PATTERNS.any { it.containsMatchIn(k) }
}

fun parseGenericRows(items: List<JsonObject>): List<GenericRow> {
    return items.map { o ->
        val raw = o.rawMap().filterKeys { !isInternalKey(it) }.filterValues { it.length <= 140 }
        val titleKey = TITLE_KEYS.firstOrNull { raw[it].orEmpty().isNotEmpty() }
        val title = titleKey?.let { raw[it] } ?: raw.values.firstOrNull().orEmpty().ifEmpty { "未命名" }
        val fields = raw.entries.filter { it.key != titleKey }.map { (k, v) -> (FIELD_LABELS[k] ?: k) to v }
        GenericRow(title = title, fields = fields, raw = raw)
    }
}
