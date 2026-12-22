package com.hebeu.jw.assistant

import com.hebeu.jw.data.model.FreeRoom

/** Translate only known campus nicknames; do not invent a building ID for unknown local names. */
internal object RoomSemantics {
    private val aliases = listOf(
        Regex("第一(?:公共)?教学楼西|基础一(?:栋)?西|基一西|J01\\s*西", RegexOption.IGNORE_CASE) to "J01西",
        Regex("第一(?:公共)?教学楼东|基础一(?:栋)?东|基一东|J01\\s*东", RegexOption.IGNORE_CASE) to "J01东",
        Regex("第一(?:公共)?教学楼|基础一(?:教学楼)?|J01(?![0-9东西])", RegexOption.IGNORE_CASE) to "J01",
    )
    fun campus(value: String): String = when (value.trim()) {
        "主校区", "本部", "新校区" -> "新校区"
        else -> value.trim()
    }
    fun campusIn(question: String): String = when {
        Regex("主校区|本部|新校区").containsMatchIn(question) -> "新校区"
        "丛台校区" in question -> "丛台校区"
        "东校区" in question -> "东校区"
        "老校区" in question -> "老校区"
        else -> ""
    }
    fun buildingIn(question: String): String = aliases.firstOrNull { (pattern, _) -> pattern.containsMatchIn(question) }?.second
        ?: Regex("(?i)J\\d{2}[东西南北]?(?!\\d)").find(question)?.value?.uppercase().orEmpty()
    fun building(value: String): String = buildingIn(value).ifBlank { value.trim() }
    fun roomIn(question: String): String = Regex("(?i)J\\d{2}[东西南北]?\\d{3,4}(?!\\d)")
        .find(question)?.value?.uppercase().orEmpty()

    fun floorIn(question: String): Int? {
        val match = Regex("(?<!基础)(?<!\\d)(?:第|负)?([一二两三四五六七八九十]|[1-9]\\d?)(?:楼|层)(?!栋)").find(question) ?: return null
        if (match.value.startsWith("负")) return null
        return match.groupValues[1].toIntOrNull() ?: when (match.groupValues[1]) {
            "两" -> 2
            else -> "一二三四五六七八九十".indexOf(match.groupValues[1]) + 1
        }
    }
    fun rangeIn(question: String): IntRange? = when {
        Regex("上午|早上|明早").containsMatchIn(question) -> 1..4
        Regex("下午").containsMatchIn(question) -> 5..8
        Regex("晚上|明晚|晚间").containsMatchIn(question) -> 9..12
        "全天" in question -> 1..12
        else -> null
    }

    private fun normalized(s: String): String = s.lowercase().replace(Regex("[\\s()（）【】\\[\\]·—_-]+"), "")
    fun matchesBuilding(room: FreeRoom, building: String): Boolean {
        if (building.isBlank()) return true
        val target = normalized(building)
        val matchingCode = Regex("(?i)J\\d{2}[东西南北]?").matches(building)
        return if (matchingCode) {
            normalized(room.name).startsWith(target) || normalized(room.code).startsWith(target) ||
                normalized(this.building(room.building)) == target
        } else normalized(room.building).contains(target)
    }

    /** Use explicit floor metadata if present, otherwise conventional three/four-digit room suffix. */
    fun roomFloor(room: FreeRoom): Int? {
        room.raw.entries.firstOrNull { it.key.lowercase() in setOf("lc", "lcmc", "floor", "楼层") }
            ?.value?.let { raw ->
                raw.trim().toIntOrNull()?.let { if (it > 0) return it }
                floorIn(raw)?.let { if (it > 0) return it }
            }
        val suffix = Regex("(?<!\\d)([1-9]\\d{2,3})\\s*$").find(room.name.trim())?.groupValues?.get(1) ?: return null
        return suffix.dropLast(2).toIntOrNull()
    }

    data class Selection(val rooms: List<FreeRoom>, val unknownFloors: Int)
    fun filter(rooms: List<FreeRoom>, building: String, floor: Int?, keyword: String): Selection {
        val needle = normalized(keyword)
        val matched = rooms.filter {
            matchesBuilding(it, building) && (needle.isBlank() ||
                normalized("${it.campus} ${it.building} ${it.name} ${it.code} ${it.type}").contains(needle))
        }
        return if (floor == null) Selection(matched, 0) else Selection(
            matched.filter { roomFloor(it) == floor }, matched.count { roomFloor(it) == null },
        )
    }
}
