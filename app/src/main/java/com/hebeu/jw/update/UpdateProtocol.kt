package com.hebeu.jw.update

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Update metadata is public; credentials and account data are never sent to this service. */
internal const val MAX_UPDATE_BYTES = 256L * 1024 * 1024
internal const val MAX_METADATA_BYTES = 64L * 1024
internal const val AUTO_CHECK_INTERVAL_MS = 30L * 60 * 1000
internal const val REMIND_LATER_INTERVAL_MS = 24L * 60 * 60 * 1000

internal class UpdateFailure(message: String) : IOException(message)

internal data class UpdateMetadata(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: HttpUrl,
    val sha256: String,
    val sizeBytes: Long,
    val notes: String,
    val minSdk: Int? = null,
    val apkMirrors: List<HttpUrl> = emptyList(),
    val publicRelease: Boolean = false,
)

internal fun metadataUrl(base: String): HttpUrl? {
    if (base.isBlank()) return null
    val url = secureUrl(base.trim(), allowQuery = false)
    return url.newBuilder().apply {
        // Do not create an extra slash for either a root URL or a trailing-slash deployment path.
        if (url.pathSegments.lastOrNull().isNullOrEmpty()) removePathSegment(url.pathSegments.lastIndex)
        addPathSegments("api/v1/update.json")
    }.build()
}

private fun secureUrl(value: String, allowQuery: Boolean): HttpUrl {
    if (value.length > 2048 || value.any { it.isISOControl() || it.isWhitespace() || it == '\\' })
        throw UpdateFailure("更新服务地址无效。")
    val url = value.toHttpUrlOrNull() ?: throw UpdateFailure("更新服务地址无效。")
    if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() ||
        url.fragment != null || (!allowQuery && url.query != null)) {
        throw UpdateFailure("更新服务必须使用不含账号凭据的 HTTPS 地址。")
    }
    return url
}

internal fun parseUpdateMetadata(raw: String, publicRelease: Boolean = false): UpdateMetadata {
    val json = try { Json.parseToJsonElement(raw).jsonObject } catch (_: Exception) {
        throw UpdateFailure("更新服务返回了无法识别的版本信息。")
    }
    fun primitive(name: String): JsonPrimitive =
        (json[name] as? JsonPrimitive)?.takeUnless { it == JsonNull }
            ?: throw UpdateFailure("版本信息缺少或含有无效的 $name。")
    fun number(name: String): Long = primitive(name).let {
        if (it.isString) throw UpdateFailure("版本信息的 $name 类型错误。")
        it.longOrNull ?: throw UpdateFailure("版本信息的 $name 类型错误。")
    }
    fun str(name: String): String = primitive(name).let {
        if (!it.isString) throw UpdateFailure("版本信息的 $name 类型错误。")
        it.content
    }
    val required = setOf("versionCode", "versionName", "apkUrl", "sha256", "sizeBytes", "notes")
    if (!json.keys.containsAll(required) || json.keys.any { it !in required && it != "minSdk" && it != "apkMirrors" })
        throw UpdateFailure("版本信息字段无效。")
    val code = number("versionCode")
    val version = str("versionName").trim()
    val sha = str("sha256").lowercase()
    val size = number("sizeBytes")
    val notes = str("notes")
    val minimum = if (json["minSdk"] == null) null else number("minSdk")
    if (code !in 1L..2_100_000_000L || version.isBlank() || version.length > 64 ||
        version.any(Char::isISOControl) || !Regex("[0-9a-f]{64}").matches(sha) ||
        size !in 1L..MAX_UPDATE_BYTES || notes.length > 4000 ||
        notes.any { it.isISOControl() && it !in "\n\r\t" } ||
        minimum != null && minimum !in 1L..1000L) {
        throw UpdateFailure("更新版本、摘要、安装包大小或系统要求无效。")
    }
    fun assetUrl(value: String) = if (publicRelease) publicReleaseUrl(value) else secureUrl(value, allowQuery = false)
    val primary = assetUrl(str("apkUrl"))
    val mirrors = json["apkMirrors"]?.let { value ->
        val array = value as? JsonArray ?: throw UpdateFailure("apkMirrors 必须是地址列表。")
        if (array.size >= MAX_RELEASE_SOURCES) throw UpdateFailure("安装包镜像数量过多。")
        array.map {
            val text = (it as? JsonPrimitive)?.takeIf { item -> item.isString }?.content
                ?: throw UpdateFailure("安装包镜像地址无效。")
            assetUrl(text)
        }
    }.orEmpty()
    if (primary in mirrors || mirrors.distinct().size != mirrors.size) throw UpdateFailure("安装包镜像重复。")
    return UpdateMetadata(code.toInt(), version, primary, sha, size, notes, minimum?.toInt(), mirrors, publicRelease)
}

/** Only the release endpoint's documented 404 is a normal empty release state. */
internal fun noPublishedRelease(raw: String, status: Int): Boolean = status == 404 && runCatching {
    val obj = Json.parseToJsonElement(raw).jsonObject
    obj.keys == setOf("error") && (obj["error"] as? JsonPrimitive)?.let { it.isString && it.content == "no_release" } == true
}.getOrDefault(false)

internal enum class UpdateDecision { AVAILABLE, CURRENT, OLDER, INCOMPATIBLE }

internal fun decideUpdate(metadata: UpdateMetadata, installedVersion: Long, deviceSdk: Int): UpdateDecision = when {
    metadata.versionCode.toLong() < installedVersion -> UpdateDecision.OLDER
    metadata.versionCode.toLong() == installedVersion -> UpdateDecision.CURRENT
    metadata.minSdk != null && metadata.minSdk > deviceSdk -> UpdateDecision.INCOMPATIBLE
    else -> UpdateDecision.AVAILABLE
}

internal fun automaticCheckDue(now: Long, lastAttempt: Long): Boolean =
    lastAttempt <= 0 || now < lastAttempt || now - lastAttempt >= AUTO_CHECK_INTERVAL_MS

internal fun canAutoPrompt(version: Int, skipped: Int, delayedVersion: Int, delayedAt: Long, now: Long): Boolean =
    version != skipped && !(version == delayedVersion && delayedAt > 0 && now >= delayedAt &&
        now - delayedAt < REMIND_LATER_INTERVAL_MS)

/** Complete downloaded archive identity: compare the current APK signer set, not unrelated past signers. */
internal data class UpdateApkIdentity(
    val packageName: String,
    val versionCode: Long,
    val versionName: String?,
    val signerDigests: Set<String>,
    val minSdk: Int? = null,
)

internal fun validateArchive(
    metadata: UpdateMetadata,
    installed: UpdateApkIdentity,
    candidate: UpdateApkIdentity,
    deviceSdk: Int,
) {
    if (candidate.packageName != installed.packageName) throw UpdateFailure("安装包不是HUE助手应用。")
    if (candidate.versionCode <= installed.versionCode || candidate.versionCode != metadata.versionCode.toLong() ||
        candidate.versionName != metadata.versionName) throw UpdateFailure("安装包版本与发布信息不符，或不是较新版本。")
    if (candidate.signerDigests.isEmpty() || installed.signerDigests.isEmpty() ||
        candidate.signerDigests != installed.signerDigests) throw UpdateFailure("安装包签名与当前应用不一致。")
    if (candidate.minSdk != null && candidate.minSdk > deviceSdk) throw UpdateFailure("安装包要求更高的 Android 版本。")
    if (metadata.minSdk != null && candidate.minSdk != null && metadata.minSdk != candidate.minSdk)
        throw UpdateFailure("安装包系统要求与发布信息不符。")
}

internal fun sha256Hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

/** Bound writes by the declared length, verify exact length + cryptographic digest. */
internal fun copyVerifiedArchive(
    input: InputStream,
    output: OutputStream?,
    metadata: UpdateMetadata,
    active: () -> Boolean = { true },
    progress: (Long) -> Unit = {},
) {
    if (metadata.sizeBytes !in 1L..MAX_UPDATE_BYTES) throw UpdateFailure("安装包大小超出限制。")
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var received = 0L
    var reported = 0L
    while (true) {
        if (!active()) throw CancellationException("update download cancelled")
        val count = input.read(buffer)
        if (count < 0) break
        if (count == 0) continue
        if (count.toLong() > metadata.sizeBytes - received) throw UpdateFailure("安装包超过声明大小。")
        digest.update(buffer, 0, count)
        output?.write(buffer, 0, count)
        received += count
        if (received - reported >= 512 * 1024 || received == metadata.sizeBytes) {
            reported = received
            progress(received)
        }
    }
    if (!active()) throw CancellationException("update download cancelled")
    if (received != metadata.sizeBytes) throw UpdateFailure("安装包下载不完整。")
    if (sha256Hex(digest.digest()) != metadata.sha256) throw UpdateFailure("安装包 SHA-256 校验失败。")
}
