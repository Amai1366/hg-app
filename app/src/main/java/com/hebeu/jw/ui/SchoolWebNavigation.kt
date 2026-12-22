package com.hebeu.jw.ui

import com.hebeu.jw.data.remote.JwClient
import java.net.URI

/** Only this origin belongs in the WebView containing the school's session. */
internal sealed interface SchoolWebTarget {
    data class School(val url: String) : SchoolWebTarget
    data class External(val url: String, val authority: String) : SchoolWebTarget
    data object Blocked : SchoolWebTarget
}

internal fun schoolWebTarget(raw: String): SchoolWebTarget {
    if (raw.isBlank() || raw.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) {
        return SchoolWebTarget.Blocked
    }
    val base = URI(JwClient.BASE + "/")
    val uri = runCatching { base.resolve(URI(raw)) }.getOrNull() ?: return SchoolWebTarget.Blocked
    val host = uri.host ?: return SchoolWebTarget.Blocked
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null ||
        uri.port !in -1..65535 || uri.port == 0) return SchoolWebTarget.Blocked
    val url = uri.toASCIIString()
    return if (host.equals(base.host, ignoreCase = true) && (uri.port == -1 || uri.port == 443)) {
        SchoolWebTarget.School(url)
    } else {
        SchoolWebTarget.External(url, if (uri.port == -1 || uri.port == 443) host else "$host:${uri.port}")
    }
}
