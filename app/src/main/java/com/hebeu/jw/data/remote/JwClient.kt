package com.hebeu.jw.data.remote

import com.hebeu.jw.data.parse.HtmlUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

open class HttpFailure(
    message: String,
    val status: Int? = null,
    val retryAfter: String? = null,
) : IOException(message)
class ResponseFormatException(message: String) : HttpFailure(message)
class SessionExpiredException(message: String = "登录状态已过期") : IOException(message)

data class HttpResult(
    val code: Int,
    val url: String,
    val body: String,
    val contentType: String = "",
    val location: String? = null,
    val retryAfter: String? = null,
)

data class JqPage(val items: List<JsonObject>, val total: Int?, val totalPage: Int?)

class JwClient(
    val cookieJar: PersistentCookieJar,
    private val baseUrl: String = BASE,
) {
    private data class LoginForm(val csrf: String, val encrypt: Boolean, val captchaRequired: Boolean)
    private var loginForm: LoginForm? = null

    private val client = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    private val submissionClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    fun close() {
        cookieJar.retire()
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
    }

    private suspend fun <T> execute(request: Request, submission: Boolean = false, read: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = (if (submission) submissionClient else client).newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use(read)
                        if (continuation.isActive) continuation.resume(result)
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                }
            })
        }

    private fun request(path: String, referer: String?) = Request.Builder()
        .url(if (path.startsWith("http")) path else baseUrl + path)
        .header("User-Agent", UA)
        .header("Accept-Language", "zh-CN,zh;q=0.9")
        .apply { if (referer != null) header("Referer", referer.replace(BASE, baseUrl)) }

    private fun result(response: Response) = HttpResult(
        response.code, response.request.url.toString(), response.body?.string().orEmpty(),
        response.header("Content-Type").orEmpty(), response.header("Location"), response.header("Retry-After"),
    )

    suspend fun get(path: String, referer: String? = null): HttpResult =
        execute(request(path, referer).get().build(), read = ::result)

    suspend fun postForm(
        path: String,
        params: List<Pair<String, String>>,
        referer: String? = null,
        xhr: Boolean = true,
        noRedirect: Boolean = false,
    ): HttpResult {
        val form = FormBody.Builder()
        params.forEach { (key, value) -> form.add(key, value) }
        val body = form.build()
        val requestBody = if (noRedirect) object : okhttp3.RequestBody() {
            override fun contentType() = body.contentType()
            override fun contentLength() = body.contentLength()
            override fun writeTo(sink: okio.BufferedSink) = body.writeTo(sink)
            override fun isOneShot() = true
        } else body
        val request = request(path, referer).header("Origin", baseUrl).post(requestBody)
        if (xhr) {
            request.header("X-Requested-With", "XMLHttpRequest")
            request.header("Accept", "application/json, text/javascript, */*; q=0.01")
        }
        return execute(request.build(), noRedirect, ::result)
    }

    /** Decode the original bytes before the native progress parser sees any text. */
    internal suspend fun academicProgressHtml(): String {
        val req = request(PROGRESS_PATH, HOME).get().build()
        return execute(req) { response ->
            val actual = response.request.url
            if (actual.scheme != req.url.scheme || actual.host != req.url.host || actual.port != req.url.port) {
                throw ResponseFormatException("学业情况未返回教务原页面，请稍后重试")
            }
            if (actual.encodedPath == "/xtgl/login_slogin.html") throw SessionExpiredException()
            val metadata = HttpResult(response.code, actual.toString(), "", response.header("Content-Type").orEmpty(),
                response.header("Location"), response.header("Retry-After"))
            if (!response.isSuccessful) metadata.requireBusinessPage()
            if (actual.encodedPath != req.url.encodedPath) {
                throw ResponseFormatException("教务返回了其他页面，未读取学业情况，请重试或查看原网页")
            }
            val html = ProgressPageEncoding.decode(response.body?.bytes() ?: byteArrayOf(), metadata.contentType)
            val page = metadata.copy(body = html).requireBusinessPage().body
            // A 200 JSON status message or proxy text is not an official academic record.
            if (!page.trimStart().startsWith('<') || metadata.contentType.substringBefore(';').trim().endsWith("json", true)) {
                throw ResponseFormatException("学校未返回学业情况网页，请刷新或查看下方教务原网页")
            }
            page
        }
    }

    suspend fun probeLoginPage() { fetchLoginForm() }

    private suspend fun fetchLoginForm(): LoginForm {
        val result = get("/xtgl/login_slogin.html?t=" + System.currentTimeMillis())
        if (result.code !in 200..299) throw HttpFailure("暂时无法打开教务登录页", result.code)
        val hidden = HtmlUtil.hiddenInputs(result.body)
        val csrf = hidden["csrftoken"]?.takeIf(String::isNotBlank)
            ?: throw ResponseFormatException("教务登录页缺少表单信息，请稍后再试")
        return LoginForm(csrf, hidden["mmsfjm"] != "0", SessionResponses.hasCaptcha(result.body))
    }

    private suspend fun fetchPublicKey(): Pair<String, String> {
        val result = get("/xtgl/login_getPublicKey.html?time=" + System.currentTimeMillis(), LOGIN_PAGE)
        if (result.code !in 200..299) throw HttpFailure("暂时无法获取教务登录公钥", result.code)
        val obj = runCatching { Json.parseToJsonElement(result.body) as? JsonObject }.getOrNull()
        val modulus = (obj?.get("modulus") as? JsonPrimitive)?.content.orEmpty()
        val exponent = (obj?.get("exponent") as? JsonPrimitive)?.content.orEmpty()
        if (modulus.isBlank() || exponent.isBlank()) throw ResponseFormatException("教务登录公钥格式异常")
        return modulus to exponent
    }

    suspend fun fetchCaptcha(): ByteArray? {
        if (loginForm == null) loginForm = fetchLoginForm()
        return execute(request("/kaptcha?time=" + System.currentTimeMillis(), LOGIN_PAGE).get().build()) { response ->
            if (response.isSuccessful && response.header("Content-Type").orEmpty().startsWith("image/", true)) {
                response.body?.bytes()?.takeIf { it.isNotEmpty() }
            } else null
        }
    }

    /** 只提交一次。读取响应失败后仍保留本轮 Cookie 供只读核对。 */
    suspend fun submitLogin(username: String, password: String, captcha: String?, onSubmitting: () -> Unit): LoginSubmission {
        val page = (loginForm ?: fetchLoginForm()).also { loginForm = it }
        if (page.captchaRequired && captcha.isNullOrBlank()) return LoginSubmission.NeedsInput("请输入验证码")
        val encrypted = if (!page.encrypt) password else {
            val (modulus, exponent) = fetchPublicKey()
            try {
                RsaCrypto.encrypt(password, modulus, exponent)
            } catch (_: Exception) {
                throw ResponseFormatException("教务登录公钥无法使用")
            }
        }
        val form = mutableListOf(
            "csrftoken" to page.csrf, "language" to "zh_CN", "ydType" to "",
            "yhm" to username, "mm" to encrypted, "mm" to encrypted,
        )
        if (!captcha.isNullOrBlank()) form.add("yzm" to captcha)
        loginForm = null
        onSubmitting()
        return try {
            SessionResponses.submission(postForm(
                "/xtgl/login_slogin.html?time=" + System.currentTimeMillis(),
                form, LOGIN_PAGE, xhr = false, noRedirect = true,
            ))
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            LoginSubmission.Pending
        }
    }

    suspend fun checkSession(username: String): SessionDecision {
        val home = get(HOME_PATH)
        if (SessionResponses.expired(home)) return SessionDecision.Expired
        if (home.code != 200 || home.body.isBlank()) return SessionDecision.Unrecognized
        return SessionResponses.checkProfile(get(PROFILE_PATH), username, baseUrl + PROFILE_PATH)
    }

    suspend fun postJqPage(
        path: String,
        params: List<Pair<String, String>>,
        pageSize: Int = 200,
        page: Int = 1,
        sortName: String = "",
        sortOrder: String = "asc",
    ): JqPage {
        val form = params + listOf(
            "_search" to "false", "queryModel.showCount" to pageSize.toString(),
            "queryModel.currentPage" to page.toString(), "queryModel.sortName" to sortName,
            "queryModel.sortOrder" to sortOrder,
        )
        return parseJqPage(postForm(path, form, HOME).requireBusinessPage().body, page, pageSize)
    }

    suspend fun postJqAll(
        path: String,
        params: List<Pair<String, String>>,
        pageSize: Int = 200,
        maxPages: Int = 10,
        sortName: String = "",
        sortOrder: String = "asc",
    ): Pair<List<JsonObject>, Int> = collectJqPages(pageSize, maxPages) {
        postJqPage(path, params, pageSize, it, sortName, sortOrder)
    }

    companion object {
        const val BASE = "https://jwglxxfwpt.hebeu.edu.cn"
        const val PROGRESS_PATH = "/xsxy/xsxyqk_cxXsxyqkIndex.html?gnmkdm=N105515&layout=default"
        const val HOME_PATH = "/xtgl/index_initMenu.html?jsdm=xs"
        const val PROFILE_PATH = "/xsxxxggl/xsgrxxwh_cxXsgrxx.html?doType=query&gnmkdm=N100801"
        const val HOME = BASE + HOME_PATH
        const val LOGIN_PAGE = "$BASE/xtgl/login_slogin.html"
        const val UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
