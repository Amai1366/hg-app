package com.hebeu.jw.parcel

import android.content.Context
import com.hebeu.jw.BuildConfig
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit

private val gatewayJson = Json { ignoreUnknownKeys = true }

/** 仅装配显式配置且使用 HTTPS 的已授权来源。配置为空时保留本机模式。 */
internal fun gatewayParcelProviders(context: Context): List<ParcelProvider> {
    val configs = runCatching {
        gatewayJson.decodeFromString<List<ParcelGatewayConfig>>(BuildConfig.PARCEL_GATEWAYS)
    }.getOrDefault(emptyList())
    if (configs.map { it.id }.distinct().size != configs.size) return emptyList()
    val validated = configs.mapNotNull { config ->
        val url = config.origin.toHttpUrlOrNull() ?: return emptyList()
        if (isPlaceholderParcelHost(url.host)) return@mapNotNull null
        if (!config.id.matches(Regex("[a-z0-9_-]{1,48}")) || config.id == "legacy" ||
            config.name.isBlank() || config.clientId.isBlank() || !url.isHttps ||
            url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.encodedPath != "/" || url.query != null || url.fragment != null) return emptyList()
        config to url
    }
    return validated.map { (config, url) -> ParcelGatewayProvider(context.applicationContext, config, url) }
}

@Serializable
private data class GatewayToken(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String,
    @SerialName("expires_in") val expiresIn: Long,
    @SerialName("refresh_token") val refreshToken: String? = null,
)

@Serializable
private data class GatewayOAuthError(val error: String)

private data class GatewayResponse(val status: Int, val retryAfter: String?, val body: String)

/** 对接项目获授权网关。上游平台凭据及签名密钥只由网关管理。 */
internal class ParcelGatewayProvider(
    private val context: Context?,
    private val config: ParcelGatewayConfig,
    private val origin: HttpUrl,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build(),
    private val clock: () -> Long = System::currentTimeMillis,
) : ParcelProvider {
    override val sourceId = config.id
    override val sessionNamespace = "g_" + java.security.MessageDigest.getInstance("SHA-256")
        .digest(("${config.id}|$origin|${config.clientId}").toByteArray())
        .take(16).joinToString("") { "%02x".format(it) }
    override val displayName = config.name
    override val capabilities = ParcelCapabilities(canRenew = true)

    private fun endpoint(path: String): HttpUrl = origin.newBuilder().addPathSegments(path).build()

    override suspend fun connect(): ParcelConnectResult {
        val appContext = context ?: return ParcelConnectResult.Failed("无法打开授权页面")
        val grant = ParcelOAuth.authorize(appContext, origin, config.clientId, sourceId)
            ?: return ParcelConnectResult.Cancelled
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("client_id", config.clientId)
            .add("redirect_uri", PARCEL_REDIRECT)
            .add("code", grant.code)
            .add("code_verifier", grant.verifier)
            .build()
        val response = execute(Request.Builder().url(endpoint("oauth/token")).post(form).build())
        if (response.status != 200) return ParcelConnectResult.Failed("平台授权未完成，请重新连接")
        val credential = token(response, UUID.randomUUID().toString(), null)
            ?: return ParcelConnectResult.Failed("平台授权响应无效，请稍后重试")
        return ParcelConnectResult.Connected(credential)
    }

    override suspend fun restore(credential: ParcelCredential): ParcelRestoreResult {
        if (clock() < credential.expiresAt) return ParcelRestoreResult.Active(credential)
        return when (val result = renew(credential)) {
            is ParcelRenewResult.Renewed -> ParcelRestoreResult.Active(result.credential)
            ParcelRenewResult.Revoked -> ParcelRestoreResult.Revoked
            ParcelRenewResult.Expired, ParcelRenewResult.Unsupported -> ParcelRestoreResult.Expired
        }
    }

    override suspend fun listParcels(credential: ParcelCredential, cursor: String?): ParcelPage {
        val url = endpoint("v1/parcels").newBuilder()
            .addQueryParameter("source", sourceId)
            .apply { if (cursor != null) addQueryParameter("cursor", cursor) }.build()
        val response = execute(Request.Builder().url(url)
            .header("Authorization", "Bearer ${credential.token}").get().build())
        when (response.status) {
            401 -> throw ParcelException.Auth()
            403 -> throw ParcelException.Service("此来源未获列表访问权限，请检查授权")
            429 -> {
                val seconds = response.retryAfter?.toLongOrNull()?.coerceAtLeast(1) ?: 30
                if (seconds > 86_400) throw ParcelException.Service("来源暂时限制访问，请稍后重试")
                throw ParcelException.RateLimited(seconds * 1000)
            }
            200 -> Unit
            else -> throw ParcelException.Service()
        }
        val page = try {
            gatewayJson.decodeFromString<GatewayPage>(response.body)
        } catch (_: Exception) {
            throw ParcelException.Service("来源返回的数据格式无效")
        }
        if (page.source != sourceId || page.nextCursor?.isBlank() == true) {
            throw ParcelException.Service("来源返回的数据范围无效")
        }
        return ParcelPage(
            parcels = page.parcels.map { it.toParcel(sourceId) },
            nextCursor = page.nextCursor,
            complete = page.complete,
        )
    }

    override suspend fun getPickup(credential: ParcelCredential, parcelId: String) =
        PickupCode(PickupCodeState.OFFICIAL_ONLY)

    override suspend fun renew(credential: ParcelCredential): ParcelRenewResult {
        val refresh = credential.refreshToken?.takeIf { it.isNotBlank() } ?: return ParcelRenewResult.Unsupported
        val form = FormBody.Builder().add("grant_type", "refresh_token")
            .add("client_id", config.clientId).add("refresh_token", refresh).build()
        val response = execute(Request.Builder().url(endpoint("oauth/token")).post(form).build())
        if (response.status == 400 || response.status == 401) {
            val error = runCatching {
                gatewayJson.decodeFromString<GatewayOAuthError>(response.body).error
            }.getOrNull()
            if (error == "invalid_grant" || error == "invalid_token") return ParcelRenewResult.Expired
            throw ParcelException.Service("续期暂时失败，请稍后重试")
        }
        if (response.status != 200) throw ParcelException.Service()
        return token(response, credential.authId, refresh)?.let { ParcelRenewResult.Renewed(it) }
            ?: throw ParcelException.Service("续期响应无效")
    }

    override suspend fun disconnect(credential: ParcelCredential): ParcelDisconnectResult {
        val tokens = listOfNotNull(credential.refreshToken, credential.token).distinct()
        val confirmed = tokens.map { token ->
            val form = FormBody.Builder().add("client_id", config.clientId).add("token", token).build()
            try {
                execute(Request.Builder().url(endpoint("oauth/revoke")).post(form).build()).status == 200
            } catch (e: CancellationException) {
                throw e
            } catch (_: ParcelException) {
                false
            }
        }.all { it }
        return if (confirmed) ParcelDisconnectResult.Revoked else
            ParcelDisconnectResult.NotConfirmed("本机已解除连接，服务商撤销尚未确认。请在服务商官方渠道检查授权。")
    }

    private fun token(response: GatewayResponse, authId: String, oldRefresh: String?): ParcelCredential? {
        val token = runCatching { gatewayJson.decodeFromString<GatewayToken>(response.body) }.getOrNull() ?: return null
        if (!token.tokenType.equals("Bearer", ignoreCase = true) || token.accessToken.isBlank() ||
            token.expiresIn !in 1..31_536_000) return null
        return ParcelCredential(authId, token.accessToken, clock() + token.expiresIn * 1000,
            token.refreshToken?.takeIf { it.isNotBlank() } ?: oldRefresh)
    }

    private suspend fun execute(request: Request): GatewayResponse = suspendCancellableCoroutine { continuation ->
        val call = http.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(ParcelException.Network())
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        val source = it.body?.source()
                        if (source != null && source.request(1_048_577L)) {
                            throw ParcelException.Service("来源响应过大")
                        }
                        GatewayResponse(it.code, it.header("Retry-After"), source?.readUtf8().orEmpty())
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (e: Exception) {
                    val safe = if (e is ParcelException) e else ParcelException.Network()
                    if (continuation.isActive) continuation.resumeWithException(safe)
                }
            }
        })
    }
}
