// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.pet

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import java.security.MessageDigest

// x is relative to the original perch, not to the physical screen. Both endpoints stay inside
// the date/search corridor; y measures top to bottom within the actual measured header.
internal data class PetPerch(val x: Float = 0f, val y: Float = 1f) {
    fun safe() = PetPerch(if (x.isFinite()) x.coerceIn(-1f, 1f) else 0f,
        if (y.isFinite()) y.coerceIn(0f, 1f) else 1f)
}

internal data class PetDock(val left: Float, val home: Float, val right: Float, val bottom: Float) {
    fun leftAt(p: PetPerch): Float = home + p.safe().x * (if (p.safe().x < 0f) home-left else right-home)
    fun topAt(p: PetPerch): Float = bottom * p.safe().y
    fun move(start: PetPerch, dx: Float, dy: Float): PetPerch {
        val x = (leftAt(start) + dx).coerceIn(left, right)
        val span = if (x < home) home - left else right - home
        return PetPerch(if (dx == 0f) start.x else if (span > 0f) (x - home) / span else 0f,
            if (bottom > 0f) (topAt(start) + dy) / bottom else start.y).safe()
    }
    companion object {
        fun forHeader(width: Float, height: Float, art: Float, largeText: Boolean): PetDock {
            val right = (width - art - 56f).coerceAtLeast(0f)
            val home = (width - art - (if (width < 320f || largeText) 84f else 94f)).coerceIn(0f, right)
            val textWidth = (width * (if (largeText) .48f else .39f)).coerceIn(108f, 216f)
            val left = maxOf(textWidth + 6f, home - 72f).coerceIn(0f, home)
            return PetDock(left, home, right, (height - art).coerceAtLeast(0f))
        }
    }
}

// Deliberately reject control/bidi/zero-width text even if it would disappear after trimming.
// Limit Unicode code points rather than UTF-16 units so ordinary emoji need not count twice.
internal fun petNicknameError(raw: String): String? {
    val normalized = raw.trim()
    if (normalized.isEmpty()) return "请输入昵称"
    if (normalized.codePointCount(0, normalized.length) > 12) return "昵称最多 12 个字"
    var i = 0
    var visible = false
    while (i < raw.length) {
        val cp = raw.codePointAt(i)
        val type = Character.getType(cp)
        if (type in setOf(Character.CONTROL.toInt(), Character.FORMAT.toInt(),
                Character.SURROGATE.toInt(), Character.LINE_SEPARATOR.toInt(), Character.PARAGRAPH_SEPARATOR.toInt()))
            return "昵称不能含换行或不可见控制字符"
        if (!Character.isWhitespace(cp) && !Character.isSpaceChar(cp) &&
            type !in setOf(Character.NON_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt())) visible = true
        i += Character.charCount(cp)
    }
    return if (visible) null else "昵称需要有可见文字或表情"
}

internal fun petProfileScope(username: String, demo: Boolean): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(username.toByteArray(Charsets.UTF_8))
    return "pet_profile_${if (demo) "demo" else "student"}_" + digest.joinToString("") { "%02x".format(it) } + "_"
}

internal class PetProfile(
    private val prefs: SharedPreferences, internal val scope: String,
    private val allowLocalWrite: () -> Boolean = { true },
) {
    // A nickname is private to its account and animal. Legacy style/interaction-count preferences
    // remain device settings; no private nickname or placement is ever written to their keys.
    private fun readNames() = CampusPetKind.entries.mapNotNull { kind ->
        prefs.getString(scope + kind.name, null)?.takeIf { petNicknameError(it) == null }?.let { kind to it }
    }.toMap()
    var names by mutableStateOf(readNames())
        private set
    private fun readPerch() = PetPerch(prefs.getFloat(scope + "x", 0f), prefs.getFloat(scope + "y", 1f)).safe()
    var perch by mutableStateOf(readPerch())
        private set
    fun display(kind: CampusPetKind) = names[kind] ?: kind.partnerName
    fun rename(kind: CampusPetKind, name: String) {
        if (!allowLocalWrite()) return
        if (petNicknameError(name) != null) return
        prefs.edit().putString(scope + kind.name, name.trim()).apply()
        names = readNames()
    }
    fun resetName(kind: CampusPetKind) {
        if (!allowLocalWrite()) return
        prefs.edit().remove(scope + kind.name).apply()
        names = readNames()
    }
    fun position(value: PetPerch) {
        if (!allowLocalWrite()) return
        val safe = value.safe()
        val edit = prefs.edit()
        if (safe == PetPerch()) edit.remove(scope + "x").remove(scope + "y")
        else edit.putFloat(scope + "x", safe.x).putFloat(scope + "y", safe.y)
        edit.apply()
        perch = safe
    }
    fun refresh() { names = readNames(); perch = readPerch() }
}

/** Commit all names and coordinates together; normal UI follows the preference listener. */
internal fun commitPetRestore(prefs: SharedPreferences, owner: String, demo: Boolean,
    names: Map<String, String>, perch: PetPerch): Boolean {
    val scope = petProfileScope(owner, demo)
    require(names.keys.all { key -> CampusPetKind.entries.any { it.name == key } })
    require(names.values.all { petNicknameError(it) == null })
    val editor = prefs.edit()
    CampusPetKind.entries.forEach { kind ->
        val name = names[kind.name]
        if (name == null) editor.remove(scope + kind.name) else editor.putString(scope + kind.name, name.trim())
    }
    val safe = perch.safe()
    return editor.putFloat(scope + "x", safe.x).putFloat(scope + "y", safe.y).commit()
}

internal val LocalPetProfile = staticCompositionLocalOf<PetProfile?> { null }

@Composable
internal fun rememberPetProfile(prefs: SharedPreferences, username: String, demo: Boolean,
    allowLocalWrite: () -> Boolean = { true },
): PetProfile {
    val canWrite by rememberUpdatedState(allowLocalWrite)
    val profile = remember(prefs, username, demo) { PetProfile(prefs, petProfileScope(username, demo)) { canWrite() } }
    DisposableEffect(profile) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key.startsWith(profile.scope)) profile.refresh()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        profile.refresh()
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return profile
}
