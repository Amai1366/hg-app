package com.hebeu.jw.feedback

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink

internal const val FEEDBACK_DESCRIPTION_LIMIT = 1000
internal const val FEEDBACK_CONTACT_LIMIT = 100

internal enum class FeedbackCategory(val code: String, val label: String) {
    BUG("bug", "功能问题"),
    DATA("data", "数据问题"),
    SUGGESTION("suggestion", "产品建议"),
    OTHER("other", "其他"),
}

/** Only these explicitly shown fields are ever serialized; no account, credentials, logs or device identifiers. */
internal data class FeedbackDraft(
    val category: FeedbackCategory,
    val description: String,
    val contact: String?,
    val appVersion: String,
    val androidApi: Int,
) {
    fun normalized(): FeedbackDraft = copy(
        description = description.trim(),
        contact = contact?.trim()?.takeIf(String::isNotBlank),
        appVersion = appVersion.trim(),
    )

    fun error(): String? {
        val draft = normalized()
        return when {
            draft.description.isBlank() -> "请填写问题描述。"
            draft.description.length > FEEDBACK_DESCRIPTION_LIMIT -> "问题描述最多 1000 字符。"
            (draft.contact?.length ?: 0) > FEEDBACK_CONTACT_LIMIT -> "联系方式最多 100 字符。"
            draft.appVersion.isBlank() || draft.appVersion.length > 64 || draft.androidApi !in 1..1000 -> "无法确认客户端版本信息。"
            sensitiveLabel.containsMatchIn(draft.description) ||
                sensitiveLabel.containsMatchIn(draft.contact.orEmpty()) -> "请移除学号、账号、密码、Cookie、密钥等敏感资料后再反馈。"
            else -> null
        }
    }

    fun json(): String {
        val draft = normalized()
        require(draft.error() == null)
        return buildJsonObject {
            put("category", draft.category.code)
            put("description", draft.description)
            draft.contact?.let { put("contact", it) }
            put("appVersion", draft.appVersion)
            put("androidApi", draft.androidApi)
        }.toString()
    }

    fun copyText(): String {
        val draft = normalized()
        require(draft.error() == null)
        return listOfNotNull(
            "HUE助手问题反馈",
            "类别：${draft.category.label}",
            "描述：${draft.description}",
            draft.contact?.let { "联系方式：$it" },
            "版本：${draft.appVersion}",
            "Android API：${draft.androidApi}",
        ).joinToString("\n")
    }

    companion object {
        // Conservatively catch common labeled credentials without blocking ordinary discussion of login problems.
        private val sensitiveLabel = Regex(
            """(?i)(?:学号|student[ _-]?id)\s*[:：=]\s*\d{5,}|(?:用户名|username|账号|account|密码|password|cookie|session(?:id)?|token|api[ _-]?key|android[ _-]?id|imei)\s*[:：=]\s*[A-Za-z0-9_@.+/=-]{3,}""",
        )
    }
}

internal sealed interface FeedbackResult {
    data class Accepted(val id: String) : FeedbackResult
    data class Failed(val message: String) : FeedbackResult
}

internal fun feedbackEndpoint(baseUrl: String): HttpUrl? {
    val base = baseUrl.trim().toHttpUrlOrNull() ?: return null
    if (!base.isHttps || base.username.isNotEmpty() || base.password.isNotEmpty() ||
        base.query != null || base.fragment != null
    ) return null
    return base.newBuilder().encodedPath(base.encodedPath.trimEnd('/') + "/api/v1/feedback").build()
}

/** Standalone unauthenticated client. Explicit submission only; no redirects, cookie/session reuse or auto retry. */
internal class FeedbackClient(
    baseUrl: String,
    private val demo: Boolean,
    client: OkHttpClient = OkHttpClient(),
) {
    private val endpoint = feedbackEndpoint(baseUrl)
    val canSubmit: Boolean = !demo && endpoint != null
    private val http = client.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .authenticator(Authenticator.NONE)
        .proxyAuthenticator(Authenticator.NONE)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS)
        .build()

    suspend fun submit(draft: FeedbackDraft): FeedbackResult {
        if (demo) return FeedbackResult.Failed("演示模式不会发送反馈。")
        val url = endpoint ?: return FeedbackResult.Failed("尚未配置安全的反馈服务。")
        draft.error()?.let { return FeedbackResult.Failed(it) }
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(OneShotFeedbackBody(draft.json().toRequestBody("application/json; charset=utf-8".toMediaType())))
            .build()
        return suspendCancellableCoroutine { continuation ->
            val call = http.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resume(
                        FeedbackResult.Failed("网络连接失败，未收到提交确认。请稍后重试。"),
                    )
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = response.use {
                        try {
                            parseFeedbackResponse(it)
                        } catch (_: Exception) {
                            FeedbackResult.Failed("未能读取服务端的提交确认，请稍后重试。")
                        }
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }
    }
}

/** POST cannot be replayed by HTTP follow-up logic (including Retry-After: 0 on a 503). */
private class OneShotFeedbackBody(private val delegate: RequestBody) : RequestBody() {
    override fun contentType() = delegate.contentType()
    override fun contentLength() = delegate.contentLength()
    override fun isOneShot() = true
    override fun writeTo(sink: BufferedSink) = delegate.writeTo(sink)
}

private fun parseFeedbackResponse(response: Response): FeedbackResult {
    if (response.code != 201) return FeedbackResult.Failed(when (response.code) {
        400, 422 -> "反馈内容未通过校验，请检查后重试。"
        429 -> "提交过于频繁，请稍后重试。"
        else -> "未收到反馈提交确认（HTTP ${response.code}）。"
    })
    val source = response.body?.source() ?: return FeedbackResult.Failed("反馈服务未返回确认编号。")
    if (source.request(8193L)) return FeedbackResult.Failed("反馈服务的确认响应异常。")
    val payload = Json.parseToJsonElement(source.readUtf8()) as? JsonObject
    val primitive = payload?.get("id") as? JsonPrimitive
    val id = primitive?.takeIf { it.isString }?.content
    return if (id != null && id.isNotBlank() && id.length <= 128 && id.none(Char::isISOControl)) {
        FeedbackResult.Accepted(id)
    } else FeedbackResult.Failed("反馈服务未返回有效确认编号。")
}
