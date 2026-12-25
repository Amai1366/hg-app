package com.hebeu.jw.data.repo

import com.hebeu.jw.data.model.AcademicProgress
import com.hebeu.jw.data.model.ProgressCategory
import com.hebeu.jw.data.model.ProgressCounts
import com.hebeu.jw.data.model.ProgressCourse
import com.hebeu.jw.data.model.FreeRoom
import com.hebeu.jw.data.model.MenuItem
import com.hebeu.jw.data.model.RoomFormOptions
import com.hebeu.jw.data.model.RoomOption
import com.hebeu.jw.data.model.ProfileField
import com.hebeu.jw.data.model.ScheduleData
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.data.model.TermInfo
import com.hebeu.jw.data.model.SCHOOL_ZONE
import com.hebeu.jw.data.parse.parseFreeRooms
import com.hebeu.jw.data.parse.parseSchedule
import com.hebeu.jw.data.parse.parseRoomFormOptions
import com.hebeu.jw.data.parse.parseTermInfo
import com.hebeu.jw.data.parse.text
import com.hebeu.jw.data.remote.ResponseFormatException
import com.hebeu.jw.data.remote.requireSuccessfulResponse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.time.Instant

internal fun schoolDate(time: Long) = Instant.ofEpochMilli(time).atZone(SCHOOL_ZONE).toLocalDate()

private fun objectOf(raw: String) = (runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonObject)
    ?: throw ResponseFormatException("教务接口返回的数据结构无法识别")

internal fun pageSnapshot(items: List<JsonObject>) = buildJsonObject { put("items", JsonArray(items.map { row ->
    JsonObject(row.filterKeys { it !in setOf("zjhm", "sjhm", "sfzh", "lxdh", "txdz", "xh", "xh_id", "yhm", "czr") })
})) }.toString()

internal fun snapshotRows(raw: String): List<JsonObject> =
    (objectOf(raw)["items"] as? JsonArray)?.map { it as? JsonObject ?: throw ResponseFormatException("列表条目无效") }
        ?: throw ResponseFormatException("列表缺少有效的数据数组")

internal fun <T> checkedList(parse: (String) -> List<T>): (String) -> List<T> = { raw ->
    val expected = snapshotRows(raw).size
    val rows = parse(raw)
    if (rows.size != expected) throw ResponseFormatException("列表含无法识别的条目，已识别 " + rows.size + " / " + expected)
    rows
}

internal fun checkTerm(obj: JsonObject, term: Term) {
    val year = obj.text("xnm")
    val number = obj.text("xqm")
    if ((year.isNotEmpty() && year != term.xnm) || (number.isNotEmpty() && number != term.xqm)) {
        throw ResponseFormatException("教务平台返回的学期与查询条件不一致")
    }
}

internal fun checkedSchedule(raw: String, term: Term): ScheduleData {
    val root = objectOf(raw)
    checkTerm(root, term)
    root.requireSuccessfulResponse()
    val normal = (root["kbList"] ?: root["items"]) as? JsonArray
        ?: throw ResponseFormatException("课表缺少课程数组")
    val practical = root["sjkList"]?.let { it as? JsonArray ?: throw ResponseFormatException("实践课数组格式异常") }
    (normal + practical.orEmpty()).forEach {
        checkTerm(it as? JsonObject ?: throw ResponseFormatException("课表含无效课程"), term)
    }
    val schedule = parseSchedule(raw, term)
    if (schedule.sessions.size != normal.size || schedule.practical.size != (practical?.size ?: 0)) {
        throw ResponseFormatException("课表含无法识别的课程")
    }
    val partial = root.text("partialForChanges","hasMore","partial").let { it.equals("true",true) || it=="1" } ||
        (root.text("totalPage","totalPages").toIntOrNull() ?: 1)>1 ||
        (root.text("totalCount","totalResult").toIntOrNull() ?: 0)>normal.size+practical.orEmpty().size
    val declared=root.text("totalCount","totalResult","total").toIntOrNull()
    val completeCount=root.text("officialRowCountChecked")=="true" ||
        (declared!=null && declared==normal.size+practical.orEmpty().size)
    return schedule.copy(partialForChanges=partial || (declared!=null && declared>normal.size+practical.orEmpty().size),
        officialRowCountChecked=completeCount)
}

internal fun checkedRooms(raw: String): List<FreeRoom> {
    val rows = snapshotRows(raw)
    if (rows.any { it.text("cdmc", "cdbh", "mc", "name").isEmpty() }) {
        throw ResponseFormatException("空闲教室列表含无法识别的教室")
    }
    return parseFreeRooms(rows)
}

internal fun termSnapshot(html: String): String {
    val info = parseTermInfo(html) ?: throw ResponseFormatException("未识别到学期选择表单")
    return buildJsonObject {
        put("terms", JsonArray(info.terms.map { JsonPrimitive(it.key) }))
        if (!info.termEstimated) put("term", info.current.key)
        info.currentWeek?.let { put("week", it) }
    }.toString()
}

internal fun readTermSnapshot(raw: String): TermInfo {
    val obj = objectOf(raw)
    fun readTerm(key: String): Term? {
        val parts = key.split('-')
        val year = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it in 1990..2100 } ?: return null
        val number = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..3 } ?: return null
        return Term(year, number)
    }
    val terms = (obj["terms"] as? JsonArray)?.mapNotNull { readTerm((it as? JsonPrimitive)?.content.orEmpty()) }.orEmpty()
    if (terms.isEmpty()) throw ResponseFormatException("没有可用学期选项")
    val current = readTerm(obj.text("term"))?.takeIf { it in terms }
    val week = (obj["week"] as? JsonPrimitive)?.intOrNull?.takeIf { current != null && it in 1..30 }
    val inferred = current ?: Term.heuristic()
    return TermInfo((terms + inferred).distinct(), inferred, week, week == null, current == null)
}

// Keep only the academic fields used in-app. Unknown labels may hold identity documents or contact details.
private val academicProfileLabels = setOf("学号", "姓名", "学院", "所属学院", "院系", "专业", "专业名称", "年级", "班级", "行政班", "学制", "学历层次", "培养层次", "学籍状态")
internal fun profileSnapshot(fields: List<ProfileField>) = buildJsonObject {
    put("profileVersion", 2)
    put("items", JsonArray(fields.filter { it.label in academicProfileLabels }.map {
        buildJsonObject { put("label", it.label); put("value", it.value) }
    }))
}.toString()

internal fun readProfileSnapshot(raw: String): List<ProfileField> =
    snapshotRows(raw).map { ProfileField(it.text("label"), it.text("value")) }.filter { it.label in academicProfileLabels }
        .also { if (it.none { field -> field.label == "学号" && field.value.isNotBlank() }) throw ResponseFormatException("学籍快照缺少身份字段") }

internal fun menuSnapshot(items: List<MenuItem>) = pageSnapshot(items.map {
    buildJsonObject {
        put("title", it.title)
        put("path", it.path)
        put("gn", it.gn)
        put("group", it.group)
    }
})

internal fun readMenuSnapshot(raw: String): List<MenuItem> = snapshotRows(raw).map {
    MenuItem(it.text("title"), it.text("path"), it.text("gn"), it.text("group"), "menu")
}.also { if (it.isEmpty() || it.any { item -> item.title.isBlank() }) throw ResponseFormatException("菜单快照不可用") }

private val SCHEDULE_KEYS = setOf(
    "kcmc", "courseName", "xqj", "xqj2", "weekday", "xqjmc", "xqjmc2", "weekdayName", "jcs", "jcs2", "skjc", "zcd", "zcd2", "qsjsz",
    "xm", "jsxm", "teacher", "cdmc", "cdmc2", "room", "xqmc", "campus", "jxbmc", "jxbmc2",
    "kch", "kch2", "xf", "credit", "jxdm", "jxbh", "bh",
)

internal fun scheduleSnapshot(raw: String, term: Term): String {
    val checked = checkedSchedule(raw, term)
    val root = objectOf(raw)
    fun courses(key: String) = (root[key] as? JsonArray)?.map {
        JsonObject((it as JsonObject).filterKeys { key -> key in SCHEDULE_KEYS })
    } ?: emptyList()
    return buildJsonObject {
        put("xnm", term.xnm)
        put("xqm", term.xqm)
        if (checked.partialForChanges) put("partialForChanges", true)
        if (checked.officialRowCountChecked) put("officialRowCountChecked", true)
        put("kbList", JsonArray(courses(if (root["kbList"] != null) "kbList" else "items")))
        put("sjkList", JsonArray(courses("sjkList")))
    }.toString()
}

internal fun roomFormSnapshot(html: String): String {
    val form = parseRoomFormOptions(html)
    fun options(values: List<RoomOption>) = JsonArray(values.map {
        buildJsonObject { put("value", it.value); put("label", it.label) }
    })
    return buildJsonObject {
        put("campuses", options(form.campuses))
        put("buildings", options(form.buildings))
        put("roomTypes", options(form.roomTypes))
    }.toString()
}

internal fun readRoomFormSnapshot(raw: String): RoomFormOptions {
    val obj = objectOf(raw)
    fun options(key: String): List<RoomOption> {
        val values = obj[key] as? JsonArray ?: throw ResponseFormatException("教室筛选快照不可用")
        return values.map {
            val option = it as? JsonObject ?: throw ResponseFormatException("教室筛选选项不可用")
            val value = option.text("value")
            val label = option.text("label")
            if (value.isBlank() || label.isBlank()) throw ResponseFormatException("教室筛选选项不完整")
            RoomOption(value, label)
        }
    }
    return RoomFormOptions(options("campuses"), options("buildings"), options("roomTypes"))
}

internal fun progressSnapshot(progress: AcademicProgress): String {
    if (progress.isEmpty) throw ResponseFormatException("学业情况页没有可识别的数据")
    return buildJsonObject {
        progress.gpa?.let { put("gpa", it) }
        put("program", progress.program)
        progress.counts?.let { counts ->
            put("counts", buildJsonObject {
                put("plannedTotal", counts.plannedTotal)
                put("passed", counts.passed)
                put("failed", counts.failed)
                put("notTaken", counts.notTaken)
                put("studying", counts.studying)
                put("outsidePassed", counts.outsidePassed)
                put("outsideFailed", counts.outsideFailed)
            })
        }
        put("categories", JsonArray(progress.categories.map { category ->
            buildJsonObject {
                put("id", category.id)
                put("title", category.title)
                put("required", category.required)
                category.earned?.let { put("earned", it) }
                put("status", category.status)
                put("courses", JsonArray(category.courses.map { course ->
                    buildJsonObject {
                        put("title", course.title)
                        put("code", course.code)
                        put("credits", course.credits)
                        put("score", course.score)
                        put("point", course.point)
                        put("nature", course.nature)
                        put("term", course.term)
                    }
                }))
            }
        }))
    }.toString()
}

internal fun readProgressSnapshot(raw: String): AcademicProgress {
    val obj = objectOf(raw)
    fun JsonObject.number(key: String) = (get(key) as? JsonPrimitive)?.doubleOrNull
    fun JsonObject.children(key: String): List<JsonObject> =
        (get(key) as? JsonArray)?.map { it as? JsonObject ?: throw ResponseFormatException("学业快照条目无效") }.orEmpty()
    val counts = (obj["counts"] as? JsonObject)?.let { row ->
        fun count(key: String) = (row[key] as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
            ?: throw ResponseFormatException("学业快照数量无效")
        ProgressCounts(count("plannedTotal"), count("passed"), count("failed"), count("notTaken"),
            count("studying"), count("outsidePassed"), count("outsideFailed"))
    }
    val categories = obj.children("categories").map { row ->
        val courses = row.children("courses").map {
            ProgressCourse(it.text("title"), it.text("code"), it.text("credits"), it.text("score"),
                it.text("point"), it.text("nature"), it.text("term"))
        }
        val required = row.number("required") ?: throw ResponseFormatException("学业快照学分无效")
        ProgressCategory(row.text("id"), row.text("title"), required, row.number("earned"), row.text("status"), courses)
    }
    return AcademicProgress(obj.number("gpa"), obj.text("program"), counts, categories).also {
        if (it.isEmpty) throw ResponseFormatException("学业快照不可用")
    }
}
