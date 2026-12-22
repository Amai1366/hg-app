package com.hebeu.jw.data

/** 五栏导航持久化键：v2 保存路由字符串；旧版保存主标签索引。 */
const val KEY_MAIN_ROUTE = "main_route_v2"
const val KEY_LEGACY_TAB_INDEX = "main_tab_index"

/** 旧版持久化的主标签索引迁移：2 映射学习（并打开成绩），3 映射我的，未知回今日。 */
data class LegacyNavTarget(val route: String, val openGrades: Boolean = false)

fun migrateLegacyTabIndex(index: Int?): LegacyNavTarget = when (index) {
    0 -> LegacyNavTarget("home")
    1 -> LegacyNavTarget("timetable")
    2 -> LegacyNavTarget("study", openGrades = true)
    3 -> LegacyNavTarget("mine")
    else -> LegacyNavTarget("home")
}

fun tabIndexOf(route: String): Int = MainPage.ofRoute(route)?.ordinal ?: 0
