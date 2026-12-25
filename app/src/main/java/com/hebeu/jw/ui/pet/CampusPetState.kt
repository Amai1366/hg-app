// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.pet

import android.content.SharedPreferences
import com.hebeu.jw.BuildConfig

internal enum class CampusPetAction { PET, GREET }

/** Local, account-independent companionship. No streaks, decay, reminders or school data. */
internal data class CampusPetState(
    val interactions: Int = 0,
    val collapsed: Boolean = false,
    val kind: CampusPetKind = CampusPetKind.CAT,
) {
    // Legacy collapsed preference becomes true hide; the AI chooser always restores it.
    val hidden: Boolean get() = collapsed
    fun select(kind: CampusPetKind): CampusPetState = copy(kind = kind, collapsed = false)
    fun hide(): CampusPetState = copy(collapsed = true)
    fun interact(): CampusPetState = copy(interactions = (interactions.coerceAtLeast(0).toLong() + 1L)
        .coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
}

/** The state is small and device-local; a pet survives navigation and process restarts. */
internal object CampusPetStore {
    private const val KEY_COUNT = "campus_pet_interactions"
    private const val KEY_COLLAPSED = "campus_pet_collapsed"
    private const val KEY_KIND = "campus_pet_kind"

    fun load(prefs: SharedPreferences): CampusPetState = CampusPetState(
        interactions = prefs.getInt(KEY_COUNT, 0).coerceAtLeast(0),
        collapsed = prefs.getBoolean(KEY_COLLAPSED, false),
        kind = campusPetVisibleKind(campusPetKindFromStored(prefs.getString(KEY_KIND, null)), BuildConfig.PRIVATE_PET_ART),
    )

    fun isPetKey(key: String?): Boolean = key == null || key in setOf(KEY_COUNT, KEY_COLLAPSED, KEY_KIND)
    fun update(prefs: SharedPreferences, change: (CampusPetState) -> CampusPetState): CampusPetState =
        change(load(prefs)).also { save(prefs, it) }

    fun save(prefs: SharedPreferences, state: CampusPetState) {
        prefs.edit().putInt(KEY_COUNT, state.interactions).putBoolean(KEY_COLLAPSED, state.collapsed)
            .putString(KEY_KIND, state.kind.name).apply()
    }
}

internal fun campusPetGreeting(nowMinutes: Int): String = when (nowMinutes) {
    in 5 * 60 until 11 * 60 -> "早呀，今天也慢慢来。"
    in 11 * 60 until 14 * 60 -> "午好，记得好好吃饭。"
    in 14 * 60 until 19 * 60 -> "下午好，见到你真开心。"
    else -> "辛苦啦，给自己一点休息。"
}

internal fun campusPetResponse(action: CampusPetAction, count: Int): String {
    val replies = when (action) {
        CampusPetAction.PET -> listOf("呼噜呼噜，喜欢！", "蹭蹭你～", "今天也是软乎乎的。")
        CampusPetAction.GREET -> listOf("你好呀，我在这里！", "一起过好今天吧。", "送你一点小小的好运。")
    }
    return replies[(count.coerceAtLeast(1) - 1) % replies.size]
}

internal fun campusPetKindFromStored(value: String?): CampusPetKind =
    CampusPetKind.entries.firstOrNull { it.name == value } ?: CampusPetKind.CAT

internal fun campusPetVisibleKind(kind: CampusPetKind, privateArt: Boolean): CampusPetKind =
    if (privateArt && kind == CampusPetKind.RABBIT) CampusPetKind.CAT else kind

internal fun campusPetChoices(privateArt: Boolean): List<CampusPetKind> =
    if (privateArt) listOf(CampusPetKind.CAT, CampusPetKind.BEAR) else CampusPetKind.entries

internal val CampusPetKind.partnerName: String get() = when (campusPetVisibleKind(this, BuildConfig.PRIVATE_PET_ART)) {
    CampusPetKind.CAT -> if (BuildConfig.PRIVATE_PET_ART) "小河" else "小河"
    CampusPetKind.RABBIT -> "云朵"
    CampusPetKind.BEAR -> if (BuildConfig.PRIVATE_PET_ART) "团团" else "团团"
}

internal val CampusPetKind.speciesName: String get() = when (campusPetVisibleKind(this, BuildConfig.PRIVATE_PET_ART)) {
    CampusPetKind.CAT -> if (BuildConfig.PRIVATE_PET_ART) "白猫" else "橘猫"
    CampusPetKind.RABBIT -> "布偶猫"
    CampusPetKind.BEAR -> "小黑猫"
}

/** Resolve one recognized gesture, not low-level pointer events. Compose defers click while
 * waiting for double-click, so the double tap never increments affection or opens the card. */
internal enum class CampusPetGesture { TAP, DOUBLE_TAP }
internal fun dispatchCampusPetGesture(gesture: CampusPetGesture, interact: () -> Unit, openAssistant: () -> Unit) =
    when (gesture) {
        CampusPetGesture.TAP -> interact()
        CampusPetGesture.DOUBLE_TAP -> openAssistant()
    }
