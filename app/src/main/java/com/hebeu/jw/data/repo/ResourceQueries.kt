package com.hebeu.jw.data.repo

import com.hebeu.jw.data.local.CacheStore
import com.hebeu.jw.data.model.LoadResult
import com.hebeu.jw.data.remote.HttpFailure
import com.hebeu.jw.data.remote.ResponseFormatException
import com.hebeu.jw.data.remote.JwClient
import com.hebeu.jw.data.remote.SessionExpiredException
import com.hebeu.jw.data.remote.describeThrowable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal class ResourceQueries(private val cache: CacheStore, private val auth: AuthManager) {
    data class Response(val raw: String, val source: String)
    private data class Request(val account: Long, val generation: Long, val key: String)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(3)
    private data class Failure(val attempts: Int, val retryAt: Long, val result: LoadResult.Err)

    private val failures = LinkedHashMap<Request, Failure>()
    private var rateLimitedUntil = 0L
    private val verifiedInProcess = LinkedHashSet<Request>()
    private val running = mutableMapOf<Request, Deferred<LoadResult<CacheStore.Entry>>>()

    // A provisional read must never mark a resource verified or start a network request.
    suspend fun <T : Any> preview(resource: String, parse: (String) -> T): LoadResult.Ok<T>? = withContext(Dispatchers.IO) {
        val lease = auth.lease() ?: return@withContext null
        val generation = cache.generation()
        val key = "${lease.username.length}:${lease.username}:$resource"
        val entry = cache.read(key,generation) ?: return@withContext null
        val parsed = try { parse(entry.raw) } catch (e: CancellationException) { throw e }
            catch (_: Exception) { return@withContext null }
        if (!auth.isCurrent(lease) || generation != cache.generation()) return@withContext null
        LoadResult.Ok(parsed,fromCache = true,updatedAt = entry.ts,warning = "本机副本 · 正在联网核对",source = entry.source)
    }

    suspend fun <T : Any> query(
        resource: String,
        force: Boolean,
        freshMs: Long,
        parse: (String) -> T,
        fetch: suspend (JwClient) -> Response,
    ): LoadResult<T> = withContext(Dispatchers.IO) {
        val lease = auth.lease() ?: return@withContext LoadResult.Err("请先确认登录状态")
        val key = lease.username.length.toString() + ":" + lease.username + ":" + resource
        val generation = cache.generation()
        val request = Request(lease.epoch, generation, key)
        // 强制刷新成功时无需预读旧文件。只有复用和失败回退才解析旧数据。
        val cached by lazy(LazyThreadSafetyMode.NONE) {
            cache.read(key, generation)?.let { entry ->
                try {
                    LoadResult.Ok(parse(entry.raw), fromCache = true, updatedAt = entry.ts, source = entry.source)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }
        val fresh = if (!force && synchronized(running) { request in verifiedInProcess }) cached else null
        val task = synchronized(running) {
            val existing = running[request]
            val failure = failures[request]
            val now = System.currentTimeMillis()
            when {
                existing != null -> existing
                failure == null && fresh != null && now - fresh.updatedAt in 0 until freshMs -> null
                now < rateLimitedUntil -> CompletableDeferred(LoadResult.Err("教务平台请求频繁，请稍后再试"))
                !force && failure != null && now < failure.retryAt -> CompletableDeferred(failure.result)
                else -> scope.async(lease.lifetime, start = CoroutineStart.LAZY) {
                    load(lease, request, force, fetch, parse)
                }.also { started ->
                    running[request] = started
                    started.invokeOnCompletion {
                        synchronized(running) { if (running[request] === started) running.remove(request) }
                    }
                    started.start()
                }
            }
        }
        val result = when (val response = task?.await()) {
            null -> checkNotNull(fresh)
            is LoadResult.Ok -> LoadResult.Ok(
                parse(response.data.raw), response.fromCache, response.updatedAt, response.warning,
                response.data.source, response.attemptedAt,
            )
            is LoadResult.Err -> cached?.copy(
                warning = "刷新失败，显示上次核对的数据。" + response.message,
                attemptedAt = response.attemptedAt,
            ) ?: response
        }
        currentCoroutineContext().ensureActive()
        if (!auth.isCurrent(lease) || generation != cache.generation()) throw CancellationException("查询范围已失效")
        result
    }

    private suspend fun load(
        lease: AuthManager.Lease,
        request: Request,
        force: Boolean,
        fetch: suspend (JwClient) -> Response,
        parse: (String) -> Any?,
    ): LoadResult<CacheStore.Entry> = try {
        suspend fun fetchCurrent() = gate.withPermit {
            val active = auth.lease()?.takeIf { it.epoch == lease.epoch }
                ?: throw CancellationException("账号已变更")
            active to fetch(active.client)
        }
        val (usedLease, response) = try {
            fetchCurrent()
        } catch (e: SessionExpiredException) {
            if (!auth.reauthenticate(lease, confirmExisting = force)) throw SessionExpiredException("暂时无法续期，请稍后重试或重新登录")
            fetchCurrent()
        }
        parse(response.raw)
        currentCoroutineContext().ensureActive()
        val (entry, stored) = auth.ifCurrent(lease) {
            auth.rememberRotatedCookies(usedLease)
            cache.write(request.key, response.raw, response.source, request.generation)
        } ?: throw CancellationException("快照已失效")
        synchronized(running) {
            failures.remove(request)
            verifiedInProcess.add(request)
            if (verifiedInProcess.size > 192) verifiedInProcess.remove(verifiedInProcess.first())
        }
        LoadResult.Ok(entry, updatedAt = entry.ts, warning = if (stored) null else "数据已核对，本机缓存写入失败",
            attemptedAt = entry.ts)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val now = System.currentTimeMillis()
        val error = LoadResult.Err(describeThrowable(e),
            sourceUnsupported = e is ResponseFormatException || e is HttpFailure && e.status in listOf(404, 405, 410),
            attemptedAt = now)
        synchronized(running) {
            val attempts = ((failures[request]?.attempts ?: 0) + 1).coerceAtMost(3)
            val backoff = listOf(15_000L, 60_000L, 300_000L)[attempts - 1]
            failures[request] = Failure(attempts, now + backoff, error)
            if (failures.size > 192) failures.remove(failures.keys.first())
            if (e is HttpFailure && e.status == 429) {
                rateLimitedUntil = maxOf(rateLimitedUntil, retryDeadline(e.retryAfter, now))
            }
        }
        error
    }

    private fun retryDeadline(value: String?, now: Long): Long {
        val seconds = value?.toLongOrNull()
        if (seconds != null && seconds >= 0) return now + seconds.coerceAtMost(86_400) * 1_000
        return runCatching {
            ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }.getOrDefault(now + 60_000).coerceIn(now, now + 86_400_000)
    }
}
