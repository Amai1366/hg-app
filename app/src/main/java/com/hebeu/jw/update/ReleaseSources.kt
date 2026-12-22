package com.hebeu.jw.update

import java.net.URI
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

internal const val MAX_RELEASE_SOURCES = 3
private const val MAX_RELEASE_REDIRECTS = 4
private val releaseOrigins = setOf("github.com", "raw.githubusercontent.com", "gitee.com")
private val githubTargets = setOf("github.com", "raw.githubusercontent.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
private val giteeTargets = setOf("gitee.com", "foruda.gitee.com")
private const val GITEE_RAW_CDN = "raw.giteeusercontent.com"
private val giteeRawManifestPath = Regex("""/[^/]+/[^/]+/raw/[^/]+/(?:[^/]+/)*version\.json""")

internal data class ManifestSource(val url: HttpUrl, val publicRelease: Boolean)

internal fun configuredUpdateSources(publicUrls: String, legacyBase: String): List<ManifestSource> {
    if (publicUrls.isBlank()) return metadataUrl(legacyBase)?.let { listOf(ManifestSource(it, false)) }.orEmpty()
    val parts = publicUrls.split(',')
    if (parts.size > MAX_RELEASE_SOURCES) throw UpdateFailure("更新来源数量过多。")
    val sources = parts.map { ManifestSource(publicReleaseUrl(it.trim()), true) }
    if (sources.distinct().size != sources.size) throw UpdateFailure("更新来源重复。")
    return sources
}

internal fun publicReleaseUrl(value: String): HttpUrl {
    val uri = runCatching { URI(value) }.getOrNull()
    val url = value.toHttpUrlOrNull()
    if (value.length > 2048 || uri == null || url == null || uri.scheme != "https" ||
        uri.rawUserInfo != null || uri.host?.lowercase() !in releaseOrigins || url.host !in releaseOrigins ||
        url.port != 443 || url.query != null || url.fragment != null || url.encodedPath == "/")
        throw UpdateFailure("公开发行地址必须为不含凭据和参数的 GitHub 或 Gitee HTTPS 文件地址。")
    return url
}

/** Do not consult arbitrary mirror hosts, even when presented by a trusted release page. */
internal fun releaseRedirectTarget(origin: HttpUrl, current: HttpUrl, location: String?): HttpUrl {
    fun reject(): Nothing = throw UpdateFailure("公开发行来源返回了不受信任的跳转。")
    if (location.isNullOrBlank() || location.length > 8192 || location.any { it.isWhitespace() || it.isISOControl() })
        reject()
    val uri = runCatching { URI(location) }.getOrNull() ?: reject()
    if (uri.rawUserInfo != null || uri.rawFragment != null ||
        (uri.isAbsolute && (uri.scheme != "https" || uri.host == null))) reject()
    val next = current.resolve(location) ?: reject()
    val trustedTargets = when (origin.host) {
        "github.com" -> githubTargets
        "raw.githubusercontent.com" -> setOf(origin.host)
        // Raw repository JSON and release APK assets are served by separate CDNs.
        "gitee.com" -> if (giteeRawManifestPath.matches(origin.encodedPath)) giteeTargets + GITEE_RAW_CDN else giteeTargets
        else -> reject()
    }
    if (!next.isHttps || next.port != 443 || next.username.isNotEmpty() || next.password.isNotEmpty() ||
        next.fragment != null || next.host !in trustedTargets) reject()
    return next
}

/**
 * Application interceptor on the release-only client. All hops share the original call timeout
 * and cancellation; SDK redirects remain disabled. GET only, and no auth, cookies or referer.
 * A provider may add an expiring query at redirect time; never log or persist that destination.
 */
internal object ReleaseRedirects : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val origin = publicReleaseUrl(original.url.toString())
        fun anonymousGet(url: HttpUrl) = Request.Builder().url(url).get().apply {
            original.header("Accept")?.let { header("Accept", it) }
            original.header("Accept-Encoding")?.let { header("Accept-Encoding", it) }
        }.build()
        var request = anonymousGet(origin)
        val visited = mutableSetOf(origin)
        while (true) {
            val response = chain.proceed(request)
            if (response.code !in setOf(301, 302, 303, 307, 308)) return response
            val target = response.use { releaseRedirectTarget(origin, request.url, it.header("Location")) }
            if (visited.size > MAX_RELEASE_REDIRECTS || !visited.add(target))
                throw UpdateFailure("公开发行来源的跳转次数过多或存在循环。")
            request = anonymousGet(target)
        }
    }
}

/** Try each configured source at most once. Never reinterpret cancellation as a failed mirror. */
internal suspend fun <S, T> tryUpdateSources(sources: List<S>, read: suspend (S) -> T): T {
    var lastFailure: UpdateFailure? = null
    for (source in sources) {
        currentCoroutineContext().ensureActive()
        try {
            return read(source)
        } catch (e: UpdateFailure) {
            lastFailure = e
        }
    }
    throw lastFailure ?: UpdateFailure("未配置更新来源。")
}
