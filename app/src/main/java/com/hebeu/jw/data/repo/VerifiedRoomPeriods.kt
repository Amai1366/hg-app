package com.hebeu.jw.data.repo

import com.hebeu.jw.data.model.FreeRoom
import com.hebeu.jw.data.model.LoadResult

/**
 * Resolve each period separately: a multi-period response alone does not prove that a classroom
 * is available throughout the chosen range. Ambiguous identities and duplicated identifiers cannot
 * establish a match. No fallback to the union if one period fails.
 */
internal fun verifiedPeriodIntersection(
    periods: List<Int>,
    pages: List<LoadResult<List<FreeRoom>>>,
    queryCampus: String,
): LoadResult<List<FreeRoom>> {
    if (periods.isEmpty() || pages.size != periods.size) return LoadResult.Err("所选节次没有完整查询结果")
    pages.forEachIndexed { i, page ->
        if (page is LoadResult.Err) return LoadResult.Err("第${periods[i]}节未能核对：${page.message}", page.sourceUnsupported, page.attemptedAt)
    }
    val successful = pages.filterIsInstance<LoadResult.Ok<List<FreeRoom>>>()
    if (successful.size == 1) return successful.first()
    fun key(r: FreeRoom): List<String>? {
        val campus = r.campus.trim().ifEmpty { queryCampus }
        val code = r.code.trim()
        val building = r.building.trim(); val name = r.name.trim()
        if (campus.isEmpty()) return null
        return when {
            code.isNotEmpty() -> listOf(campus, "id", code, building)
            building.isNotEmpty() && name.isNotEmpty() -> listOf(campus, "name", building, name)
            else -> null
        }
    }
    val maps = successful.map { p -> p.data.distinct().groupBy(::key)
        .filter { (id, matches) -> id != null && matches.size == 1 } }
    val confirmed = maps.first().filterKeys { key -> maps.drop(1).all { key in it } }.values.map { it.single() }
    val warnings = successful.mapIndexedNotNull { i, page -> page.warning?.let { "第${periods[i]}节：$it" } }
    return LoadResult.Ok(confirmed, fromCache = successful.any { it.fromCache },
        updatedAt = successful.minOf { it.updatedAt }, warning = warnings.takeIf { it.isNotEmpty() }?.joinToString("；"),
        source = successful.first().source, attemptedAt = successful.maxOf { it.attemptedAt })
}