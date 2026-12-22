package com.hebeu.jw.ui

import com.hebeu.jw.data.model.FreeRoom
import com.hebeu.jw.data.model.LoadResult
import com.hebeu.jw.data.model.RoomOption
import com.hebeu.jw.data.model.RoomQuery

internal fun roomBuildingOptions(rooms: List<FreeRoom>): List<RoomOption> = rooms.map { it.building.trim() }
    .filter(String::isNotEmpty).distinct().sorted().map { RoomOption(it, it) }

/** 分校区查询可能部分成功，缺少校区名称时按本次查询范围补齐，避免同名教室互相覆盖。 */
internal fun mergeRoomResults(
    query: RoomQuery,
    campuses: List<RoomOption>,
    results: List<LoadResult<List<FreeRoom>>>,
    previous: RoomsUiState,
): RoomsUiState {
    val successful = results.filterIsInstance<LoadResult.Ok<List<FreeRoom>>>()
    if (successful.isEmpty()) {
        val error = results.filterIsInstance<LoadResult.Err>().firstOrNull()?.message ?: "查询失败"
        return if (previous.query == query && previous.rooms.isNotEmpty()) {
            previous.copy(loading = false, error = null, warning = "刷新失败：$error")
        } else RoomsUiState(error = error, query = query)
    }

    val all = query.campusId.isBlank()
    val missing = mutableListOf<String>()
    var mismatched = false
    val rooms = results.flatMapIndexed { index, result ->
        val campus = if (all) campuses.getOrNull(index) else campuses.find { it.value == query.campusId }
        if (all && campus != null && (result !is LoadResult.Ok || result.warning != null)) missing += campus.label
        if (result !is LoadResult.Ok) emptyList() else result.data.mapNotNull { room ->
            val reported = room.campus.trim()
            val reportedCampus = campuses.firstOrNull { it.label == reported || it.value == reported }
            when {
                campus == null -> room
                reportedCampus != null && reportedCampus != campus -> { mismatched = true; null }
                reported.isBlank() || reportedCampus == campus -> room.copy(campus = campus.label)
                else -> { mismatched = true; null }
            }
        }
    }.distinctBy { listOf(it.name, it.campus, it.building, it.code) }
    val warning = when {
        missing.isNotEmpty() -> "以下校区本次未核对：" + missing.joinToString("、")
        mismatched -> "教务接口返回了不符合校区条件的记录，已排除，请核对结果"
        all && campuses.isEmpty() -> "校区范围待核对，当前仅显示接口返回的教室"
        else -> successful.firstNotNullOfOrNull { it.warning }
    }
    return RoomsUiState(rooms = rooms, query = query, fromCache = successful.any { it.fromCache },
        warning = warning, updatedAt = successful.minOf { it.updatedAt })
}
