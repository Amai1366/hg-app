package com.hebeu.jw.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 今日页可排序、可隐藏的模块。顺序即默认展示顺序：主卡 → 随手办 → 今天要做 → 近期考试 → 生活速览。 */
enum class HomeModule(val id: String, val title: String, val description: String) {
    COURSE("course", "课程主卡", "下一节、上课中或明日首课"),
    QUICK("quick", "随手办", "四个可替换的快捷动作"),
    TASKS("tasks", "今天要做", "逾期与今天截止的作业待办"),
    UPCOMING("upcoming", "近期安排", "未来 7 天的考试等安排"),
    CARD("campus_card", "校园卡", "打开官方易校园应用，不在 HUE 内显示付款码"),
    PARCELS("parcels", "待取快递", "查看已记录件数与平台代取入口"),
    POWER("power", "宿舍用电", "设置宿舍，查看余量、查询时间与估算天数"),
    NOTICES("notices", "教务通知", "最新一条教务通知"),
    ;

    companion object {
        val allIds: List<String> = entries.map { it.id }
        fun byId(id: String): HomeModule? = entries.firstOrNull { it.id == id }
    }
}

@Serializable
data class HomeLayout(
    val modules: List<String> = HomeModule.allIds,
    val hidden: Set<String> = DEFAULT_HIDDEN,
    val quickActions: List<String> = ServiceDirectory.DEFAULT_QUICK_ACTIONS,
    val smartOrder: Boolean = true,
    val collapseEmpty: Boolean = true,
) {
    fun isVisible(id: String): Boolean = id in modules && id !in hidden
    fun orderedModules(): List<HomeModule> = modules.mapNotNull { HomeModule.byId(it) }
    fun visibleModules(): List<HomeModule> = orderedModules().filter { it.id !in hidden }

    companion object {
        /** 教务通知默认归属学习页，不在今日首屏占位；可在编辑首页中重新显示。 */
        val DEFAULT_HIDDEN: Set<String> = setOf(HomeModule.NOTICES.id, HomeModule.CARD.id)
    }
}

object HomeLayoutStore {
    const val KEY = "home_layout_v1"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** 兼容旧方案的三槽位：保留顺序、去重、跳过未知值，并从默认动作补齐空位。 */
    fun migrateLegacy(legacy: List<String>, available: List<String> = ServiceDirectory.pinnableIds()): HomeLayout {
        val allowed = available.toSet()
        val out = ArrayList<String>()
        for (id in legacy) {
            if (id in allowed && id !in out && out.size < 4) out.add(id)
        }
        for (id in ServiceDirectory.DEFAULT_QUICK_ACTIONS) {
            if (out.size >= 4) break
            if (id in allowed && id !in out) out.add(id)
        }
        for (id in available) {
            if (out.size >= 4) break
            if (id !in out) out.add(id)
        }
        return HomeLayout(quickActions = out)
    }

    /** 规整任意输入：补齐新增模块、去掉重复/未知模块、快捷动作固定四个。 */
    fun sanitize(raw: HomeLayout, available: List<String> = ServiceDirectory.pinnableIds()): HomeLayout {
        val known = HomeModule.allIds.toSet()
        val modules = ArrayList<String>()
        for (id in raw.modules) if (id in known && id !in modules) modules.add(id)
        if (HomeModule.CARD.id !in modules && HomeModule.PARCELS.id in modules) {
            modules.add(modules.indexOf(HomeModule.PARCELS.id), HomeModule.CARD.id)
        }
        for (id in HomeModule.allIds) if (id !in modules) modules.add(id)
        val hidden = raw.hidden.filterTo(HashSet()) { it in known }
        val allowed = available.toSet()
        val quick = ArrayList<String>()
        for (id in raw.quickActions) if (id in allowed && id !in quick && quick.size < 4) quick.add(id)
        for (id in ServiceDirectory.DEFAULT_QUICK_ACTIONS) {
            if (quick.size >= 4) break
            if (id in allowed && id !in quick) quick.add(id)
        }
        for (id in available) {
            if (quick.size >= 4) break
            if (id !in quick) quick.add(id)
        }
        return raw.copy(modules = modules, hidden = hidden, quickActions = quick)
    }

    fun decode(raw: String?, legacyQuick: List<String>? = null): HomeLayout {
        if (raw != null) {
            val parsed = runCatching { json.decodeFromString<HomeLayout>(raw) }.getOrNull()
            if (parsed != null) return sanitize(parsed)
        }
        if (legacyQuick != null) return migrateLegacy(legacyQuick)
        return HomeLayout()
    }

    fun encode(layout: HomeLayout): String = json.encodeToString(sanitize(layout))

    fun load(prefs: SharedPreferences): HomeLayout = decode(prefs.getString(KEY, null))

    fun save(prefs: SharedPreferences, layout: HomeLayout) {
        prefs.edit { putString(KEY, encode(layout)) }
    }

    /** Restore needs an acknowledged disk write, unlike a normal layout adjustment. */
    internal fun commitRestore(prefs: SharedPreferences, layout: HomeLayout): Boolean =
        prefs.edit().putString(KEY, encode(layout)).commit()

    /** 上移 / 下移模块（替代拖拽）。 */
    fun move(layout: HomeLayout, id: String, delta: Int): HomeLayout {
        val list = layout.modules.toMutableList()
        val index = list.indexOf(id)
        if (index < 0) return layout
        val target = (index + delta).coerceIn(0, list.size - 1)
        if (target == index) return layout
        val moved = list.removeAt(index)
        list.add(target, moved)
        return layout.copy(modules = list)
    }

    fun toggleHidden(layout: HomeLayout, id: String): HomeLayout =
        if (id in layout.hidden) layout.copy(hidden = layout.hidden - id) else layout.copy(hidden = layout.hidden + id)

    /** 替换某个快捷槽；同一动作不能重复占用两个槽位。 */
    fun setQuickAction(layout: HomeLayout, slot: Int, actionId: String): HomeLayout {
        if (slot !in 0..3) return layout
        if (actionId !in ServiceDirectory.pinnableIds()) return layout
        val list = layout.quickActions.toMutableList()
        val existing = list.indexOf(actionId)
        if (existing == slot) return layout
        if (existing >= 0) {
            val previous = list[slot]
            list[slot] = actionId
            list[existing] = previous
        } else {
            list[slot] = actionId
        }
        return layout.copy(quickActions = list)
    }

    fun reset(): HomeLayout = HomeLayout()
}
