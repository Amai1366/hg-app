package com.hebeu.jw.data.remote

import com.hebeu.jw.data.parse.HtmlUtil
import com.hebeu.jw.data.parse.parseProfile
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

sealed interface LoginSubmission {
    data object Pending : LoginSubmission
    data class NeedsInput(val message: String) : LoginSubmission
    data class Rejected(val message: String) : LoginSubmission
}

sealed interface SessionDecision {
    data class Verified(val studentId: String, val name: String?) : SessionDecision
    data object Expired : SessionDecision
    data object Unrecognized : SessionDecision
    data object Mismatch : SessionDecision
}

internal object SessionResponses {
    private val loginUsername = Regex("""<(?:input)[^>]+\bname\s*=\s*["']yhm["']""", RegexOption.IGNORE_CASE)
    private val loginPassword = Regex("""<input[^>]+\b(?:name\s*=\s*["']mm["']|id\s*=\s*["']hidMm["'])""", RegexOption.IGNORE_CASE)
    private val captcha = Regex("""<(?:input|img)[^>]+\b(?:id|name)\s*=\s*["']yzm(?:Pic)?["']""", RegexOption.IGNORE_CASE)
    private val tips = listOf(
        Regex("""id\s*=\s*["']tips["'][^>]*>(.*?)</p>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)),
        Regex("""class\s*=\s*["'][^"']*alert-danger[^"']*["'][^>]*>(.*?)</div>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)),
    )

    fun hasCaptcha(html: String) = captcha.containsMatchIn(html)
    private fun isLoginForm(html: String) = loginUsername.containsMatchIn(html) && loginPassword.containsMatchIn(html)

    fun submission(result: HttpResult): LoginSubmission {
        if (result.code !in 200..399) return LoginSubmission.Pending
        val tip = tips.firstNotNullOfOrNull { it.find(result.body)?.groupValues?.get(1)?.let(HtmlUtil::clean) }.orEmpty()
        if (tip.contains("验证码") || (isLoginForm(result.body) && hasCaptcha(result.body))) {
            return LoginSubmission.NeedsInput("请填写最新的验证码")
        }
        if (tip.contains("锁定") || tip.contains("停用") || tip.contains("禁用")) {
            return LoginSubmission.Rejected("校方限制了该账号的登录")
        }
        if (tip.contains("密码错误") || tip.contains("密码不正确") || tip.contains("用户名或密码") ||
            tip.contains("用户不存在") || tip.contains("用户名不存在") || tip.contains("账号不存在")
        ) {
            return LoginSubmission.Rejected("校方未接受本次账号或密码，请检查后重试")
        }
        return LoginSubmission.Pending
    }

    fun expired(result: HttpResult): Boolean {
        if (result.code !in 200..399) return false
        return isLoginForm(result.body) ||
            result.code in 300..399 && result.url.toHttpUrlOrNull()?.resolve(result.location.orEmpty())?.encodedPath == "/xtgl/login_slogin.html"
    }

    fun checkProfile(result: HttpResult, expected: String, profileUrl: String): SessionDecision {
        if (expired(result)) return SessionDecision.Expired
        val actual = result.url.toHttpUrlOrNull() ?: return SessionDecision.Unrecognized
        val profile = profileUrl.toHttpUrlOrNull() ?: return SessionDecision.Unrecognized
        if (result.code != 200 || actual.scheme != profile.scheme || actual.host != profile.host ||
            actual.port != profile.port || actual.encodedPath != profile.encodedPath
        ) return SessionDecision.Unrecognized
        val fields = parseProfile(result.body)
        val ids = fields.filter { it.label == "学号" }.map { it.value.trim() }.distinct()
        val name = fields.firstOrNull { it.label == "姓名" }?.value?.trim()
        val id = ids.singleOrNull()?.takeIf { it.matches(Regex("""[A-Za-z0-9_-]+""")) }
        if (id == null || name.isNullOrBlank()) return SessionDecision.Unrecognized
        return if (id == expected) SessionDecision.Verified(id, name) else SessionDecision.Mismatch
    }
}

internal fun HttpResult.requireBusinessPage(): HttpResult {
    if (SessionResponses.expired(this)) throw SessionExpiredException()
    if (code !in 200..299) throw HttpFailure(
        when (code) {
            401, 403 -> "当前账号无法访问该功能（HTTP $code）"
            429 -> "教务平台请求频繁，请稍后再试（HTTP 429）"
            in 500..599 -> "教务平台暂时不可用（HTTP $code）"
            else -> "教务平台请求失败（HTTP $code）"
        },
        status = code,
        retryAfter = retryAfter,
    )
    if (body.isBlank()) throw ResponseFormatException("教务平台返回空内容")
    return this
}
