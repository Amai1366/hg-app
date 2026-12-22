package com.hebeu.jw.parcel

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.hebeu.jw.parcel.ui.ParcelActivity
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl

internal const val PARCEL_REDIRECT = "hebeu-parcel://oauth/callback"

/** PKCE 校验材料只存在于本次授权的内存中。进程重启后旧回跳会被丢弃。 */
internal object ParcelOAuth {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Uri>>()
    private val random = SecureRandom()
    private fun randomString(): String = ByteArray(32).also(random::nextBytes).let {
        Base64.getUrlEncoder().withoutPadding().encodeToString(it)
    }

    data class Grant(val code: String, val verifier: String)

    suspend fun authorize(context: Context, origin: HttpUrl, clientId: String, source: String): Grant? {
        val state = randomString()
        val verifier = randomString()
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        )
        val url = origin.newBuilder().addPathSegments("oauth/authorize")
            .addQueryParameter("response_type", "code")
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("redirect_uri", PARCEL_REDIRECT)
            .addQueryParameter("scope", "parcels.read offline_access")
            .addQueryParameter("source", source)
            .addQueryParameter("state", state)
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("code_challenge_method", "S256").build()
        val reply = CompletableDeferred<Uri>()
        pending[state] = reply
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.toString())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val callback = withTimeoutOrNull(180_000) { reply.await() } ?: return null
            if (callback.getQueryParameters("error").isNotEmpty()) return null
            val codes = callback.getQueryParameters("code")
            val code = codes.singleOrNull()?.takeIf { it.isNotBlank() } ?: return null
            Grant(code, verifier)
        } finally {
            pending.remove(state)
        }
    }

    fun complete(uri: Uri?): Boolean {
        if (uri == null || uri.scheme != "hebeu-parcel" || uri.host != "oauth" ||
            uri.path != "/callback" || uri.userInfo != null || uri.port != -1) return false
        val state = uri.getQueryParameters("state").singleOrNull() ?: return false
        return pending.remove(state)?.complete(uri) == true
    }
}

/** 仅接收与内存中待完成授权匹配的回跳。 */
class ParcelOAuthCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (ParcelOAuth.complete(intent?.data)) {
            startActivity(Intent(this, ParcelActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}
