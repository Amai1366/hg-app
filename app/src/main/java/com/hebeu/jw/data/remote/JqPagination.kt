package com.hebeu.jw.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

internal fun JsonObject.requireSuccessfulResponse() {
    val error = listOf("error", "exception").any { key ->
        val value = get(key) ?: return@any false
        value !is JsonPrimitive || value.content.trim().lowercase() !in setOf("", "false", "0", "null")
    }
    val success = (get("success") as? JsonPrimitive)?.content?.trim()?.lowercase()
    if (error || success == "false" || success == "0") throw ResponseFormatException("教务接口返回错误状态")
}

internal fun parseJqPage(text: String, page: Int, pageSize: Int): JqPage {
    val root = runCatching { Json.parseToJsonElement(text) }.getOrNull()
    val obj = root as? JsonObject
    obj?.requireSuccessfulResponse()
    val array = (obj?.get("items") ?: root) as? JsonArray
        ?: throw ResponseFormatException("教务列表缺少有效的数据数组")
    val items = array.map { it as? JsonObject ?: throw ResponseFormatException("教务列表含无效条目") }
    fun number(key: String) = obj?.get(key)?.let {
        (it as? JsonPrimitive)?.intOrNull?.takeIf { n -> n >= 0 }
            ?: throw ResponseFormatException("教务列表分页字段无效")
    }
    val total = number("totalResult")
    val pages = number("totalPage")?.coerceAtLeast(1)
    val current = number("currentPage")
    if ((current != null && current != page && !(current == 0 && total == 0 && page == 1)) ||
        items.size > pageSize || (total != null && total < items.size) || (pages != null && page > pages) ||
        (items.isEmpty() && page == 1 && (total == null || total > 0 || (pages ?: 1) > 1))
    ) throw ResponseFormatException("教务列表的条数与分页声明不一致")
    return JqPage(items, total, pages)
}

internal suspend fun collectJqPages(
    pageSize: Int,
    maxPages: Int,
    fetch: suspend (Int) -> JqPage,
): Pair<List<JsonObject>, Int> {
    val all = ArrayList<JsonObject>()
    val seen = HashSet<Map<JsonObject, Int>>()
    var total: Int? = null
    var pages: Int? = null
    for (page in 1..maxPages) {
        val result = fetch(page)
        if ((total != null && result.total != null && total != result.total) ||
            (pages != null && result.totalPage != null && pages != result.totalPage) ||
            !seen.add(result.items.groupingBy { it }.eachCount()) || (result.items.isEmpty() && page > 1 && (total != null || pages != null))
        ) throw ResponseFormatException("教务列表分页不完整或重复")
        total = total ?: result.total
        pages = pages ?: result.totalPage
        all.addAll(result.items)
        if (total?.let { all.size > it } == true) throw ResponseFormatException("教务列表超过声明条数")
        val complete = pages?.let { page == it } ?: total?.let { all.size == it } ?: (result.items.size < pageSize)
        if (complete) {
            if (total != null && total != all.size) throw ResponseFormatException("教务列表缺页")
            return all to all.size
        }
        if (result.items.isEmpty()) throw ResponseFormatException("教务列表缺页")
    }
    throw ResponseFormatException("教务列表超过本次分页上限")
}
