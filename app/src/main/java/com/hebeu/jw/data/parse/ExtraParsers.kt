package com.hebeu.jw.data.parse

import com.hebeu.jw.data.model.AcademicProgress
import com.hebeu.jw.data.model.EvaluationItem
import com.hebeu.jw.data.model.FreeRoom
import com.hebeu.jw.data.model.ProgressCategory
import com.hebeu.jw.data.model.ProgressCounts
import com.hebeu.jw.data.model.ProgressCourse
import com.hebeu.jw.data.model.RoomFormOptions
import com.hebeu.jw.data.model.RoomOption
import com.hebeu.jw.data.model.SelectedCourse
import com.hebeu.jw.data.model.Term
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

private val extraJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** 学生个人敏感字段：即使出现在通用返回里也不带入展示层。 */
private val SENSITIVE_KEYS = setOf("zjhm", "sjhm", "sfzh", "lxdh", "txdz", "xh", "xh_id", "yhm", "czr")

private fun JsonObject.safeRaw(): Map<String, String> =
    rawMap().filterKeys { !isInternalKey(it) && it !in SENSITIVE_KEYS }.filterValues { it.length <= 120 }

private fun JsonArray.objects(): List<JsonObject> = mapNotNull { it as? JsonObject }

private fun itemsOf(jsonText: String): List<JsonObject> {
    val root = extraJson.parseToJsonElement(jsonText)
    return ((root as? JsonObject)?.get("items") as? JsonArray)?.objects() ?: (root as? JsonArray)?.objects() ?: emptyList()
}

private fun termTitle(xnm: String, xqm: String): String {
    val t = Term.from(xnm, xqm) ?: return ""
    return "${t.year}-${t.year + 1} 学年第${Term.cn(t.number)}学期"
}

// ------------------------------------------------------------------ 空闲教室（N2155）

/** 解析空闲教室 jqGrid 行（字段名以正方返回为准，做多候选兜底）。 */
fun parseFreeRooms(items: List<JsonObject>): List<FreeRoom> {
    val out = ArrayList<FreeRoom>()
    for (o in items) {
        val raw = o.safeRaw()
        val name = o.text("cdmc", "cdbh", "mc", "name")
        if (name.isEmpty()) continue
        out.add(
            FreeRoom(
                name = name,
                code = o.text("cdbh", "code"),
                campus = o.text("xqmc", "xqhmc", "cdxqmc", "xqm", "xqh_id"),
                building = o.text("lhmc", "jxlmc", "jxl", "lh", "jxl_id"),
                type = o.text("cdlbmc", "cdjylxmc", "cdlxmc", "lxmc"),
                seats = o.text("zws", "kxzws", "zws1", "seat"),
                raw = raw,
            )
        )
    }
    return out.distinctBy { listOf(it.name, it.code, it.campus, it.building) }
}

/** 从空闲教室页面（N2155）的筛选表单解析校区 / 教学楼 / 教室类别选项。 */
fun parseRoomFormOptions(html: String): RoomFormOptions {
    fun opts(name: String): List<RoomOption> =
        extractSelectOptions(html, name)
            .map { RoomOption(it.value.trim(), it.label.trim()) }
            .filter { it.value.isNotEmpty() && it.label.isNotEmpty() && !it.label.contains("全部") }
            .distinctBy { it.value }
    return RoomFormOptions(
        campuses = opts("xqh_id"),
        buildings = opts("lh"),
        roomTypes = opts("cdlb_id"),
    )
}

// ------------------------------------------------------------------ 我的选课（选课结果，N255010）

fun parseSelectedCourses(jsonText: String): List<SelectedCourse> {
    return itemsOf(jsonText).mapIndexedNotNull { idx, o ->
        val name = o.text("kcmc", "courseName")
        if (name.isEmpty()) return@mapIndexedNotNull null
        val xnm = o.text("xnm")
        val xqm = o.text("xqm")
        val key = Term.from(xnm, xqm)?.key ?: ""
        SelectedCourse(
            name = name,
            className = o.text("jxbmc"),
            teacher = o.text("jsmc", "xm", "jsxm"),
            credit = o.text("xf"),
            nature = o.text("kcxzmc", "kcxz"),
            category = o.text("kclbmc", "kcfl"),
            kind = o.text("kklxmc"),
            status = o.text("kkztmc", "xjztmc"),
            payStatus = o.text("sfjf", "jfzt"),
            selectedAt = o.text("xksj"),
            termLabel = termTitle(xnm, xqm).ifEmpty { o.text("xnmc") },
            termKey = key,
            campus = o.text("xqhmc", "xqmc"),
            college = o.text("kkxymc", "jgmc"),
            code = o.text("kch"),
            raw = o.safeRaw(),
            order = idx,
        )
    }
}

// ------------------------------------------------------------------ 教学评价（N401605）

fun parseEvaluations(jsonText: String): List<EvaluationItem> {
    return itemsOf(jsonText).mapIndexedNotNull { idx, o ->
        val name = o.text("kcmc", "courseName")
        if (name.isEmpty()) return@mapIndexedNotNull null
        val status = when (o.text("tjzt")) {
            "1" -> "已评"
            "0", "-1" -> "未评"
            else -> o.text("tjztmc")
        }
        EvaluationItem(
            courseName = name,
            className = o.text("jxbmc"),
            teacher = o.text("jzgmc", "xm", "jsxm"),
            teacherTitle = o.text("zcmc"),
            college = o.text("jgmc"),
            status = status,
            termLabel = termTitle(o.text("xnm"), o.text("xqm")),
            raw = o.safeRaw(),
            order = idx,
        )
    }
}

// ------------------------------------------------------------------ 学业情况（N105515）

fun parseAcademicProgress(html: String): AcademicProgress {
    if (html.isBlank()) return AcademicProgress()
    return AcademicProgress(
        gpa = parseProgressGpa(html),
        counts = parseProgressCounts(html),
        categories = parseProgressCategories(html),
    )
}

private fun parseProgressGpa(html: String): Double? {
    // 官方 GPA 紧跟在 <a name="showGpa">…</a> 后面
    val anchor = Regex(
        """<a[^>]*name\s*=\s*["']showGpa["'][^>]*>.*?</a>([^<]{0,60})""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    ).find(html)
    if (anchor != null) {
        Regex("""^\s*[:：]?\s*(\d+(?:\.\d+)?)(?![\d.])""").find(HtmlUtil.clean(anchor.groupValues[1]))?.groupValues?.get(1)?.toDoubleOrNull()
            ?.takeIf { it in 0.0..5.0 }?.let { return it }
    }
    val plain = HtmlUtil.clean(html)
    Regex(
        """(?:(?:平均学分绩点|总平均绩点|平均绩点)(?:\s*[（(]\s*GPA\s*[）)])?|GPA\s*[）)]?)\s*[:：]?\s*(\d+(?:\.\d+)?)(?![\d.])""",
        RegexOption.IGNORE_CASE,
    ).find(plain)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it in 0.0..5.0 }?.let { return it }
    return null
}

private fun parseProgressCounts(html: String): ProgressCounts? {
    val box = Regex(
        """<[^>]*id\s*=\s*["']alertBox["'][^>]*>(.*?)</div>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    ).find(html)?.groupValues?.get(1) ?: html
    val text = HtmlUtil.clean(box)
    val m = Regex(
        """计划总课程\s*(\d+)\s*门.*?通过\s*(\d+)\s*门.*?未通过\s*(\d+)\s*门.*?未修\s*(\d+)\s*门.*?在读\s*(\d+)\s*门.*?计划外.*?通过\s*(\d+)\s*门.*?未通过\s*(\d+)\s*门""",
    ).find(text) ?: return null
    return ProgressCounts(
        plannedTotal = m.groupValues[1].toIntOrNull() ?: 0,
        passed = m.groupValues[2].toIntOrNull() ?: 0,
        failed = m.groupValues[3].toIntOrNull() ?: 0,
        notTaken = m.groupValues[4].toIntOrNull() ?: 0,
        studying = m.groupValues[5].toIntOrNull() ?: 0,
        outsidePassed = m.groupValues[6].toIntOrNull() ?: 0,
        outsideFailed = m.groupValues[7].toIntOrNull() ?: 0,
    )
}

private fun parseProgressCategories(html: String): List<ProgressCategory> {
    val titles = Regex("""<p\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html).filter { m ->
        val tag = m.value
        val cls = HtmlUtil.attr(tag, "class").orEmpty()
        cls.split(Regex("\\s+")).any { it == "title1" } && !HtmlUtil.attr(tag, "yqzdxf").isNullOrBlank()
    }.toList()
    if (titles.isEmpty()) return emptyList()

    val out = ArrayList<ProgressCategory>()
    val seen = HashSet<String>()
    for ((index, m) in titles.withIndex()) {
        val tag = m.value
        val required = HtmlUtil.attr(tag, "yqzdxf")?.toDoubleOrNull() ?: continue
        val earned = HtmlUtil.attr(tag, "yxxf")?.toDoubleOrNull()
        val close = html.indexOf("</p>", m.range.last + 1, ignoreCase = true).let { if (it < 0) m.range.last + 1 else it }
        val inner = html.substring(m.range.last + 1, close)
        // A span may wrap the name, not just the trailing credit badge.
        val title = progressText(inner)
            .replace(Regex("""要求学分\s*[:：].*$"""), "")
            .trim()
        if (title.isEmpty()) continue

        val nextStart = titles.getOrNull(index + 1)?.range?.first ?: minOf(html.length, close + 40_000)
        val segment = if (nextStart > close) html.substring(close, nextStart.coerceIn(0, html.length)) else ""
        val before = html.substring(maxOf(0, m.range.first - 800), m.range.first)
        val id = HtmlUtil.attr(tag, "id")?.takeIf { it.isNotBlank() }
            ?: Regex("""xfyqjd_id\s*=\s*["']([^"']+)["']""").find(before)?.groupValues?.get(1)
            ?: "cat_${index}_${title.hashCode()}"
        if (!seen.add(id)) continue
        val status = Regex(
            """id\s*=\s*["']xfzt[^"']*["'][^>]*title\s*=\s*["']([^"']*)["']""",
            RegexOption.IGNORE_CASE,
        ).find(segment)?.groupValues?.get(1).orEmpty()
        out.add(
            ProgressCategory(
                id = id,
                title = title,
                required = required,
                earned = earned,
                status = status,
                courses = parseProgressCourses(segment),
            )
        )
    }
    return out
}

private val progressFormatting = Regex("""</?(?:span|font|strong|em|i|b|small)\b[^>]*>""", RegexOption.IGNORE_CASE)

private fun progressText(raw: String): String {
    val text = HtmlUtil.clean(raw)
    // Some templates escape a formatting fragment once more before placing it in a cell.
    // Only strip known presentation tags, preserving literal comparisons such as x < y.
    val unescaped = if ('&' in text) HtmlUtil.decodeEntities(text) else text
    return progressFormatting.replace(unescaped, "").trim()
}

private fun parseProgressCourses(segment: String): List<ProgressCourse> {
    if (!segment.contains("more_con")) return emptyList()
    val table = Regex(
        """<div[^>]*class\s*=\s*["'][^"']*more_con[^"']*["'][^>]*>(.*?)</table>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    ).find(segment)?.groupValues?.get(1) ?: return emptyList()
    val out = ArrayList<ProgressCourse>()
    for (rm in Regex("""<tr\b[^>]*>(.*?)</tr>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(table)) {
        val cells = Regex("""<t[dh]\b[^>]*>(.*?)</t[dh]>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .findAll(rm.groupValues[1]).map { progressText(it.groupValues[1]) }.toList()
        if (cells.size < 13) continue
        val title = cells[5]
        if (title.isEmpty() || title == "课程名称") continue
        out.add(
            ProgressCourse(
                title = title,
                code = cells.getOrNull(3).orEmpty(),
                credits = cells.getOrNull(8).orEmpty(),
                score = cells.getOrNull(12).orEmpty().ifEmpty { cells.getOrNull(10).orEmpty() },
                point = cells.getOrNull(11).orEmpty(),
                nature = cells.getOrNull(7).orEmpty(),
                term = listOf(cells.getOrNull(1).orEmpty(), cells.getOrNull(2).orEmpty())
                    .filter { it.isNotEmpty() }.joinToString(" "),
            )
        )
    }
    return out
}
