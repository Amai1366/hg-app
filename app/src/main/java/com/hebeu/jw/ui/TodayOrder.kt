package com.hebeu.jw.ui

import com.hebeu.jw.data.HomeModule

internal fun todayOrder(cards: List<HomeModule>, minute: Int, lesson: Int?, due: Long?, examDays: Int?): List<HomeModule> {
    val priorities = buildList {
        if (lesson != null && lesson <= 30) add(HomeModule.COURSE)
        if (due != null && due <= 60) add(HomeModule.TASKS)
        if (examDays == 0) add(HomeModule.UPCOMING)
        if (due != null && (minute >= 17 * 60 || due <= 180)) add(HomeModule.TASKS)
        if (minute >= 17 * 60 && examDays == 1) add(HomeModule.UPCOMING)
    }
    return priorities.distinct().filter { it in cards } + cards.filterNot { it in priorities }
}
