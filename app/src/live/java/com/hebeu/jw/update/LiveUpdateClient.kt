package com.hebeu.jw.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.*

/** Only the live builds register this restricted update-file provider. */
class UpdateFileProvider : FileProvider()

internal class LiveUpdateClient(private val context: Context) {
    private val packageManager = context.packageManager
    private val directory get() = File(context.cacheDir, "app-updates")

    // No school session, cookies or authentication. Only public release clients permit checked redirects.
    private val http = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS).build()
    private val downloads = http.newBuilder().callTimeout(5, TimeUnit.MINUTES).build()
    private val releaseHttp = http.newBuilder().addInterceptor(ReleaseRedirects).build()
    private val releaseDownloads = downloads.newBuilder().addInterceptor(ReleaseRedirects).build()

    private fun installedIdentity(): UpdateApkIdentity {
        val info = packageManager.getPackageInfo(context.packageName, signingFlags())
        return identityOf(info)
    }

    fun installedVersion(): Long = installedIdentity().versionCode

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun identityOf(info: PackageInfo): UpdateApkIdentity {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        val signers = signatures.orEmpty().map {
            sha256Hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray()))
        }.toSet()
        val version = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        return UpdateApkIdentity(info.packageName.orEmpty(), version, info.versionName, signers,
            info.applicationInfo?.minSdkVersion)
    }

    private fun verifyIdentity(file: File, metadata: UpdateMetadata) {
        val info = packageManager.getPackageArchiveInfo(file.absolutePath, signingFlags())
            ?: throw UpdateFailure("安装包无法读取或签名无效。")
        validateArchive(metadata, installedIdentity(), identityOf(info), Build.VERSION.SDK_INT)
    }

    private suspend fun <T> request(
        call: Call,
        reader: (Response, () -> Boolean) -> T,
        abandoned: (T) -> Unit = {},
        allowRelease404: Boolean = false,
    ): T = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(
                    if (e is UpdateFailure) e else UpdateFailure("更新服务暂不可用，请稍后重试。")
                )
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val answer = response.use {
                        if (it.code != 200 && !(allowRelease404 && it.code == 404)) throw UpdateFailure(
                            if (it.code in 300..399) "更新服务返回了不允许的跳转。" else "更新服务返回错误（${it.code}）。"
                        )
                        reader(it) { continuation.isActive }
                    }
                    if (continuation.isActive) continuation.resume(answer) { _, value, _ -> abandoned(value) }
                    else abandoned(answer)
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(
                        if (e is UpdateFailure || e is CancellationException) e else UpdateFailure("更新数据读取失败，请重试。")
                    )
                }
            }
        })
    }

    suspend fun metadata(sources: List<ManifestSource>): UpdateMetadata? = tryUpdateSources(sources) { source ->
        val client = if (source.publicRelease) releaseHttp else http
        val call = client.newCall(Request.Builder().url(source.url).get().header("Accept", "application/json").build())
        request(call, allowRelease404 = !source.publicRelease, reader = { response, _ ->
            val body = response.body ?: throw UpdateFailure("更新服务未返回版本信息。")
            if (body.contentLength() > MAX_METADATA_BYTES) throw UpdateFailure("版本信息大小超出限制。")
            val bytes = body.source()
            if (bytes.request(MAX_METADATA_BYTES + 1)) throw UpdateFailure("版本信息大小超出限制。")
            val raw = bytes.readUtf8()
            if (response.code == 404) {
                if (noPublishedRelease(raw, response.code)) null
                else throw UpdateFailure("更新服务返回错误（404）。")
            } else parseUpdateMetadata(raw, source.publicRelease)
        })
    }

    suspend fun download(metadata: UpdateMetadata, progress: (Long) -> Unit): File =
        tryUpdateSources(listOf(metadata.apkUrl) + metadata.apkMirrors) { url ->
            progress(0)
            downloadFrom(url, metadata, progress)
        }

    private suspend fun downloadFrom(url: HttpUrl, metadata: UpdateMetadata, progress: (Long) -> Unit): File {
        val client = if (metadata.publicRelease) releaseDownloads else downloads
        val call = client.newCall(Request.Builder()
            .url(url).get()
            .header("Accept", "application/vnd.android.package-archive, application/octet-stream")
            .header("Accept-Encoding", "identity").build())
        return request(call, abandoned = { file -> file.delete() }, reader = { response, active ->
            val body = response.body ?: throw UpdateFailure("更新服务未返回安装包。")
            val encoding = response.header("Content-Encoding")
            if (encoding != null && !encoding.equals("identity", ignoreCase = true))
                throw UpdateFailure("安装包编码不符合下载要求。")
            val length = body.contentLength()
            if (length >= 0 && length != metadata.sizeBytes) throw UpdateFailure("安装包下载长度与发布信息不符。")
            if (!directory.isDirectory && !directory.mkdirs()) throw UpdateFailure("无法建立私有下载目录。")
            // The temporary archive ends with .apk only so Android's archive parser accepts it.
            val partial = File.createTempFile("update-", ".part.apk", directory)
            var completed: File? = null
            try {
                FileOutputStream(partial).use { output ->
                    body.byteStream().use { input ->
                        copyVerifiedArchive(input, output, metadata, active, progress)
                    }
                    output.fd.sync()
                }
                if (!active()) throw CancellationException()
                verifyIdentity(partial, metadata)
                if (!active()) throw CancellationException()
                val ready = File(directory, "update-${metadata.versionCode}-${metadata.sha256.take(16)}.apk")
                // Publish only a complete and fully verified archive, in this app's private cache.
                if (ready.exists() && !ready.delete()) throw UpdateFailure("无法保存已验证的安装包。")
                if (!partial.renameTo(ready)) throw UpdateFailure("无法保存已验证的安装包。")
                completed = ready
                if (!active()) throw CancellationException()
                // Limit our own update cache; never delete user files or exports.
                directory.listFiles()?.filter { it.isFile && it != ready && it.name.startsWith("update-") &&
                    it.name.endsWith(".apk") }?.forEach { it.delete() }
                ready
            } catch (e: Exception) {
                completed?.delete()
                throw e
            } finally {
                partial.delete()
            }
        })
    }

    /** Before handing the private URI to Android, recheck from disk in case the cache changed. */
    suspend fun recheckForInstall(file: File, metadata: UpdateMetadata) = withContext(Dispatchers.IO) {
        val expected = File(directory, "update-${metadata.versionCode}-${metadata.sha256.take(16)}.apk")
        if (file.canonicalFile != expected.canonicalFile || !file.isFile || file.length() != metadata.sizeBytes)
            throw UpdateFailure("安装包已丢失或大小改变，请重新下载。")
        val coroutine = currentCoroutineContext()
        coroutine.ensureActive()
        file.inputStream().use { input -> copyVerifiedArchive(input, null, metadata, { coroutine.ensureActive(); true }) }
        coroutine.ensureActive()
        verifyIdentity(file, metadata)
    }

    fun contentUri(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
}
