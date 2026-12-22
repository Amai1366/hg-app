package com.hebeu.jw.data.local

import android.content.SharedPreferences
import com.hebeu.jw.data.repo.SavedSession
import com.hebeu.jw.data.repo.SessionStorage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class AndroidSessionStorage(
    private val prefs: SharedPreferences,
    private val secure: SecureStore,
) : SessionStorage {
    override val username: String? get() = prefs.getString("username", null)
    override val remember: Boolean get() = prefs.getBoolean("remember_password", true)
    override val exited: Boolean get() = prefs.getBoolean("explicit_exit", false)
    override val exitCleanupPending: Boolean get() = prefs.getBoolean("exit_cleanup_pending", exited)

    override fun read(): SavedSession? {
        if (exited || prefs.getBoolean("session_blocked", false)) return null
        val record = secure.get(KEY)
        if (record == null && !prefs.getBoolean("session_migrated", false)) {
            val user = username?.takeIf(String::isNotBlank) ?: return null
            val cookies = secure.get("cookies").orEmpty()
            val password = secure.get("password")?.takeIf { remember && it.isNotEmpty() }
            return SavedSession(user, cookies, password).takeIf { cookies.isNotBlank() || password != null }
        }
        if (record == null) return null
        val obj = runCatching { Json.parseToJsonElement(record) as? JsonObject }.getOrNull() ?: return null
        val user = (obj["username"] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) ?: return null
        val cookies = (obj["cookies"] as? JsonPrimitive)?.content.orEmpty()
        val password = (obj["password"] as? JsonPrimitive)?.content?.takeIf { remember && it.isNotEmpty() }
        return SavedSession(user, cookies, password, verifiedLocally = (obj["localVerified"] as? JsonPrimitive)?.content == "true" && user == username)
    }

    override fun save(session: SavedSession, remember: Boolean): Boolean {
        // 阻断旧记录。完整加密记录写入成功后才允许跨进程恢复。
        val blocked = prefs.edit().putBoolean("session_blocked", true).putBoolean("session_migrated", true).commit()
        val payload = buildJsonObject {
            put("username", session.username)
            put("localVerified", session.verifiedLocally)
            put("cookies", session.cookies)
            session.password?.let { put("password", it) }
        }
        val stored = blocked && secure.put(KEY, payload.toString())
        secure.remove("password")
        secure.remove("cookies")
        val committed = prefs.edit()
            .putString("username", session.username)
            .putBoolean("remember_password", remember)
            .putBoolean("explicit_exit", false)
            .putBoolean("exit_cleanup_pending", false)
            .putBoolean("session_blocked", !stored)
            .commit()
        return stored && committed
    }

    override fun invalidate(explicitExit: Boolean) {
        val edit = prefs.edit().putBoolean("session_blocked", true).putBoolean("session_migrated", true)
        if (explicitExit) edit.putBoolean("explicit_exit", true).putBoolean("exit_cleanup_pending", true)
        edit.commit()
        secure.remove(KEY)
        secure.remove("password")
        secure.remove("cookies")
    }

    override fun finishExitCleanup() {
        prefs.edit().putBoolean("exit_cleanup_pending", false).commit()
    }

    override fun forgetPassword() {
        val current = read()
        prefs.edit().putBoolean("remember_password", false).commit()
        if (current != null) save(current.copy(password = null), remember = false)
        secure.remove("password")
    }

    private companion object {
        const val KEY = "verified_session"
    }
}
