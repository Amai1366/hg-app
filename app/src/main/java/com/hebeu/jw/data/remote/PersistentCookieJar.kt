package com.hebeu.jw.data.remote

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/** 一个登录操作或已确认的账号会话独占此 Cookie 容器。 */
class PersistentCookieJar(initial: String? = null) : CookieJar {
    private data class Key(val name: String, val domain: String, val path: String)
    private val cookies = LinkedHashMap<Key, Cookie>()
    private var retired = false

    init {
        initial?.lineSequence()?.forEach { line ->
            val fields = line.split('\t')
            if (fields.size >= 7) runCatching {
                val builder = Cookie.Builder().name(fields[0]).value(fields[1]).path(fields[3])
                if (fields.getOrNull(7) == "false") builder.domain(fields[4]) else builder.hostOnlyDomain(fields[4])
                fields[2].toLongOrNull()?.takeIf { it > 0 && fields.getOrNull(8) != "false" }?.let(builder::expiresAt)
                if (fields[5] == "true") builder.secure()
                if (fields[6] == "true") builder.httpOnly()
                val cookie = builder.build()
                cookies[Key(cookie.name, cookie.domain, cookie.path)] = cookie
            }
        }
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (retired) return
        val now = System.currentTimeMillis()
        for (cookie in cookies) {
            val key = Key(cookie.name, cookie.domain, cookie.path)
            if (cookie.expiresAt <= now) this.cookies.remove(key) else this.cookies[key] = cookie
        }
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        removeExpired()
        return cookies.values.filter { it.matches(url) }.sortedByDescending { it.path.length }
    }

    @Synchronized
    fun all(): List<Cookie> {
        removeExpired()
        return cookies.values.toList()
    }

    @Synchronized
    fun hasSessionCookie(): Boolean {
        removeExpired()
        return cookies.values.any { it.name.equals("JSESSIONID", ignoreCase = true) }
    }

    @Synchronized
    fun retire() {
        retired = true
        cookies.clear()
    }

    @Synchronized
    fun snapshot(): String {
        removeExpired()
        return cookies.values.joinToString("\n") { cookie ->
            listOf(cookie.name, cookie.value, cookie.expiresAt, cookie.path, cookie.domain, cookie.secure,
                cookie.httpOnly, cookie.hostOnly, cookie.persistent).joinToString("\t")
        }
    }

    private fun removeExpired() {
        val now = System.currentTimeMillis()
        cookies.values.removeAll { it.expiresAt <= now }
    }
}
