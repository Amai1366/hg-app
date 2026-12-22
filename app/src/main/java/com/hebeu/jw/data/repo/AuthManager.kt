package com.hebeu.jw.data.repo

import com.hebeu.jw.data.remote.JwClient
import com.hebeu.jw.data.remote.LoginSubmission
import com.hebeu.jw.data.remote.PersistentCookieJar
import com.hebeu.jw.data.remote.SessionDecision
import com.hebeu.jw.data.remote.describeThrowable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

sealed interface AuthState {
    data object Loading : AuthState
    data object Exiting : AuthState
    data class LoggedOut(
        val message: String? = null,
        val canConfirm: Boolean = false,
        val captchaRequired: Boolean = false,
        val captchaImage: ByteArray? = null,
        val offlineOwner: String? = null,
    ) : AuthState

    data class LoggedIn(
        val username: String,
        val demo: Boolean = false,
        val displayName: String? = null,
        val studentId: String? = null,
        val warning: String? = null,
    ) : AuthState
}

internal data class SavedSession(val username: String, val cookies: String, val password: String?, val verifiedLocally: Boolean = false)

internal interface SessionStorage {
    val username: String?
    val remember: Boolean
    val exited: Boolean
    val exitCleanupPending: Boolean
    fun read(): SavedSession?
    fun save(session: SavedSession, remember: Boolean): Boolean
    fun invalidate(explicitExit: Boolean)
    fun finishExitCleanup()
    fun forgetPassword()
}

class AuthManager internal constructor(
    private val storage: SessionStorage,
    private val clientFactory: (String?) -> JwClient = { JwClient(PersistentCookieJar(initial = it)) },
    private val clearAccountData: suspend () -> Unit = {},
    private val clearWebData: suspend () -> Unit = {},
) {
    class Lease internal constructor(
        val epoch: Long, val version: Long, val username: String, val client: JwClient,
        internal val lifetime: CompletableJob = SupervisorJob(),
    )

    private data class Attempt(
        val id: String = UUID.randomUUID().toString().take(8),
        val source: String,
        val username: String,
        val client: JwClient,
        val remember: Boolean,
        val password: String?,
        var sent: Boolean = false,
        val offlineEligible: Boolean = false,
        val changingOwner: Boolean = false,
    )

    private val lock = Any()
    private val input = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    val state: StateFlow<AuthState> = _state
    private val _phase = MutableStateFlow<String?>(null)
    val phase: StateFlow<String?> = _phase
    private var started = false
    private var exiting = false
    private var epoch = 0L
    private var active: Lease? = null
    private var saved: SavedSession? = null
    private var attempt: Attempt? = null
    private var renewal: Deferred<Boolean>? = null
    private var renewalCandidate: Attempt? = null
    private var lastRenewalCheck = 0L
    private val events = ArrayDeque<DiagItem>()

    val savedUsername: String? get() = storage.username
    val rememberDefault: Boolean get() = storage.remember
    val hasSavedPassword: Boolean get() = synchronized(lock) { saved?.password != null }

    fun diagnostics(): List<DiagItem> = synchronized(lock) { events.toList() }

    suspend fun probeConnection(): List<DiagItem> = withContext(Dispatchers.IO) {
        val results = mutableListOf<DiagItem>()
        val start = System.nanoTime()
        val public = clientFactory(null)
        try {
            val ok = withTimeoutOrNull(8_000) { public.probeLoginPage(); true } == true
            results += DiagItem("登录接口连通性", ok, if (ok) "已识别登录表单" else "登录页核对超时",
                (System.nanoTime() - start) / 1_000_000)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            results += DiagItem("登录接口连通性", false, describeThrowable(e), (System.nanoTime() - start) / 1_000_000)
        } finally {
            public.close()
        }
        val lease = lease() ?: return@withContext results
        val candidate = ifCurrent(lease) {
            Attempt(source = "只读诊断", username = lease.username, client = clientFactory(lease.client.cookieJar.snapshot()),
                remember = false, password = null)
        } ?: return@withContext results
        val queryStart = System.nanoTime()
        try {
            val decision = withTimeoutOrNull(8_000) { verify(candidate) } ?: SessionDecision.Unrecognized
            if (isCurrent(lease)) results += DiagItem("当前会话核对", decision is SessionDecision.Verified,
                decision.description(), (System.nanoTime() - queryStart) / 1_000_000)
        } finally {
            candidate.client.close()
        }
        results
    }

    private fun record(attempt: Attempt, result: String, startedAt: Long) = synchronized(lock) {
        if (events.size >= 16) events.removeFirst()
        events.addLast(DiagItem(attempt.source + " · " + attempt.id, null, result, (System.nanoTime() - startedAt) / 1_000_000))
    }

    fun lease(): Lease? = synchronized(lock) { active }

    fun isCurrent(lease: Lease): Boolean = synchronized(lock) { active?.epoch == lease.epoch }

    fun <T> ifCurrent(lease: Lease, block: () -> T): T? = synchronized(lock) {
        if (active?.epoch == lease.epoch) block() else null
    }

    suspend fun restore() = withContext(Dispatchers.IO) {
        input.withLock {
            synchronized(lock) {
                if (started) return@withContext
                started = true
            }
            if (storage.exited) {
                val cleaned = !storage.exitCleanupPending || completeExitCleanup()
                synchronized(lock) {
                    if (!exiting) _state.value = AuthState.LoggedOut(
                        message = if (cleaned) null else "本机网页会话清理未完成，请重试登录",
                    )
                }
                return@withContext
            }
            val previous = storage.read()
            if (previous == null) {
                synchronized(lock) { if (!exiting) _state.value = AuthState.LoggedOut() }
                return@withContext
            }
            val candidate = synchronized(lock) {
                if (exiting) return@withContext
                Attempt(source = "冷启动恢复", username = previous.username, client = clientFactory(previous.cookies),
                    remember = storage.remember, password = previous.password, offlineEligible = previous.verifiedLocally).also { attempt = it }
            }
            val startedAt = System.nanoTime()
            val check = if (candidate.client.cookieJar.hasSessionCookie()) {
                withTimeoutOrNull(5_000) { verify(candidate) } ?: SessionDecision.Unrecognized
            } else SessionDecision.Expired
            record(candidate, check.description(), startedAt)
            if (check == SessionDecision.Expired && previous.password != null) {
                val auto = synchronized(lock) {
                    if (attempt !== candidate) return@withContext
                    candidate.client.close()
                    storage.invalidate(explicitExit = false)
                    candidate.copy(id = UUID.randomUUID().toString().take(8), source = "自动登录", client = clientFactory(null), offlineEligible = false)
                        .also { attempt = it }
                }
                process(auto, previous.password, null)
            } else {
                complete(candidate, check)
            }
        }
    }

    suspend fun login(username: String, password: String, captcha: String?, remember: Boolean) = withContext(Dispatchers.IO) {
        if (!input.tryLock()) return@withContext
        try {
            val previousUser = storage.username
            val candidate = synchronized(lock) {
                val state = _state.value as? AuthState.LoggedOut ?: return@withContext
                if (exiting || state.canConfirm) return@withContext
                val form = attempt?.takeIf { state.captchaRequired && it.username == username }
                if (form == null) {
                    attempt?.client?.close()
                    storage.invalidate(explicitExit = false)
                    saved = null
                }
                Attempt(source = "手动登录", username = username, client = form?.client ?: clientFactory(null),
                    remember = remember, password = password.takeIf { remember }, changingOwner = form?.changingOwner == true ||
                        previousUser != null && previousUser != username).also { attempt = it }
            }
            // 账号更换时清理上个账号的网页状态。首次登录和同账号验证码重试无需初始化 WebView。
            val cleaned = when {
                storage.exitCleanupPending -> completeExitCleanup()
                else -> true
            }
            if (cleaned) process(candidate, password, captcha)
            else finishInput(candidate, AuthState.LoggedOut("本机网页会话清理未完成，请重试登录"), discard = true)
        } finally {
            input.unlock()
        }
    }

    fun cancelRestore() = synchronized(lock) {
        if (_state.value == AuthState.Loading && !exiting) {
            val candidate = attempt
            _state.value = AuthState.LoggedOut(
                if (candidate != null) "会话核对已暂停，可重新确认" else null,
                canConfirm = candidate != null,
            )
        }
    }

    private suspend fun process(candidate: Attempt, password: String, captcha: String?) {
        val start = System.nanoTime()
        try {
            val outcome = withTimeoutOrNull(30_000) {
                _phase.value = "正在连接教务平台…"
                when (val submit = candidate.client.submitLogin(candidate.username, password, captcha) { markSubmitted(candidate) }) {
                    is LoginSubmission.Rejected -> finishInput(candidate, AuthState.LoggedOut(submit.message), discard = true)
                    is LoginSubmission.NeedsInput -> {
                        val image = withTimeoutOrNull(5_000) { captcha(candidate) }
                        finishInput(candidate, AuthState.LoggedOut(submit.message, captchaRequired = true, captchaImage = image))
                    }
                    LoginSubmission.Pending -> complete(candidate, verify(candidate))
                }
                true
            }
            if (outcome == null) {
                if (candidate.sent) complete(candidate, SessionDecision.Unrecognized)
                else finishInput(candidate, AuthState.LoggedOut("连接超时，请检查网络后重试"), discard = true)
            }
        } catch (e: CancellationException) {
            if (candidate.sent) complete(candidate, SessionDecision.Unrecognized)
            else finishInput(candidate, AuthState.LoggedOut("已取消登录"), discard = true)
            throw e
        } catch (e: Exception) {
            if (candidate.sent) complete(candidate, SessionDecision.Unrecognized)
            else finishInput(candidate, AuthState.LoggedOut(describeThrowable(e)), discard = true)
        } finally {
            _phase.value = null
            val conclusion = state.value
            record(candidate, when (conclusion) {
                is AuthState.LoggedIn -> "身份已匹配"
                is AuthState.LoggedOut -> when {
                    conclusion.canConfirm -> "待核对身份"
                    conclusion.captchaRequired -> "需要验证码"
                    else -> "未建立会话"
                }
                else -> "操作已结束"
            }, start)
        }
    }

    private fun markSubmitted(candidate: Attempt) = synchronized(lock) {
        candidate.sent = true
        if (attempt === candidate) _phase.value = "正在确认登录状态…"
    }

    suspend fun confirm() = withContext(Dispatchers.IO) {
        input.withLock {
            val candidate = synchronized(lock) {
                if ((_state.value as? AuthState.LoggedOut)?.canConfirm != true) return@withContext
                attempt ?: return@withContext
            }
            val start = System.nanoTime()
            _phase.value = "正在确认登录状态…"
            try {
                val decision = withTimeoutOrNull(12_000) { verify(candidate) } ?: SessionDecision.Unrecognized
                record(candidate, decision.description(), start)
                complete(candidate, decision)
            } finally {
                _phase.value = null
            }
        }
    }

    suspend fun switchAccount() = withContext(Dispatchers.IO) {
        input.withLock {
            synchronized(lock) {
                if (_state.value !is AuthState.LoggedOut) return@withLock
                attempt?.client?.close()
                attempt = null
                saved = null
                storage.invalidate(explicitExit = false)
                _state.value = AuthState.LoggedOut()
            }
        }
    }

    suspend fun refreshCaptcha() = withContext(Dispatchers.IO) {
        input.withLock {
            val candidate = synchronized(lock) {
                if ((_state.value as? AuthState.LoggedOut)?.captchaRequired != true) return@withContext
                attempt ?: return@withContext
            }
            finishInput(candidate, AuthState.LoggedOut("正在加载验证码…", captchaRequired = true))
            val image = withTimeoutOrNull(8_000) { captcha(candidate) }
            finishInput(candidate, AuthState.LoggedOut(
                if (image == null) "验证码图片加载失败，请点击图片重试" else "请输入最新验证码",
                captchaRequired = true, captchaImage = image,
            ))
        }
    }

    private suspend fun captcha(candidate: Attempt): ByteArray? = try {
        candidate.client.fetchCaptcha()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun verify(candidate: Attempt): SessionDecision = try {
        candidate.client.checkSession(candidate.username)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        SessionDecision.Unrecognized
    }

    private fun finishInput(candidate: Attempt, result: AuthState.LoggedOut, discard: Boolean = false) = synchronized(lock) {
        if (attempt !== candidate) return@synchronized
        if (discard) {
            attempt = null
            candidate.client.close()
            storage.invalidate(explicitExit = false)
        }
        _state.value = result
    }

    private suspend fun complete(candidate: Attempt, result: SessionDecision) {
        if (result is SessionDecision.Verified && candidate.changingOwner) {
            if (synchronized(lock) { attempt !== candidate || exiting }) return
            // HTTP identity verification uses an isolated client. Only a verified switch may retire local services.
            if (!clearSafely(clearWebData)) {
                finishInput(candidate, AuthState.LoggedOut("旧账号的本机服务未能安全关闭，请重试核对", canConfirm = true))
                return
            }
        }
        publishDecision(candidate, result)
    }

    private fun publishDecision(candidate: Attempt, result: SessionDecision) = synchronized(lock) {
        if (attempt !== candidate) return@synchronized
        when (result) {
            is SessionDecision.Verified -> {
                val warning = persist(candidate)
                lastRenewalCheck = 0L
                active = Lease(++epoch, 0L, candidate.username, candidate.client)
                attempt = null
                _state.value = AuthState.LoggedIn(candidate.username, displayName = result.name,
                    studentId = result.studentId, warning = warning)
            }
            SessionDecision.Unrecognized -> finishInput(candidate, AuthState.LoggedOut(
                "暂时无法确认是否登录成功，请重新确认或切换账号", canConfirm = true,
                offlineOwner = candidate.username.takeIf { candidate.offlineEligible && !storage.exited },
            ))
            SessionDecision.Mismatch -> finishInput(candidate, AuthState.LoggedOut(
                "学籍返回的学号与所选账号不一致，请使用学号重新登录",
            ), discard = true)
            SessionDecision.Expired -> finishInput(candidate, AuthState.LoggedOut(
                "未检测到有效会话，请重新登录",
            ), discard = true)
        }
    }

    private fun persist(candidate: Attempt): String? {
        val session = SavedSession(candidate.username, candidate.client.cookieJar.snapshot(), candidate.password, verifiedLocally = true)
        val stored = storage.save(session, candidate.remember)
        saved = session.takeIf { stored }
        return if (stored) null else "登录已确认，但本机保存失败，下次可能需要手动登录"
    }

    fun rememberRotatedCookies(lease: Lease) = synchronized(lock) {
        if (active !== lease) return@synchronized
        val previous = saved ?: return@synchronized
        val cookies = lease.client.cookieJar.snapshot()
        if (cookies.isBlank() || cookies == previous.cookies) return@synchronized
        val updated = previous.copy(cookies = cookies)
        if (storage.save(updated, storage.remember)) saved = updated
        else {
            saved = null
            val signedIn = _state.value as AuthState.LoggedIn
            _state.value = signedIn.copy(warning = "会话已核对，但本机保存失败，下次可能需要手动登录")
        }
    }

    suspend fun reauthenticate(lease: Lease, confirmExisting: Boolean = false): Boolean {
        val task = synchronized(lock) {
            val current = active ?: return false
            if (current.epoch != lease.epoch) return false
            if (current.version != lease.version) return true
            val previous = renewal
            val candidate = renewalCandidate
            val now = System.nanoTime()
            if (previous?.isCompleted == true && confirmExisting && candidate?.sent == true &&
                now - lastRenewalCheck >= 1_000_000_000L
            ) {
                lastRenewalCheck = now
                scope.async { confirmRenewal(current, candidate) }.also { renewal = it }
            } else if (previous == null || (previous.isCompleted && candidate == null && confirmExisting)) {
                // 获取登录表单等提交前步骤失败后允许手动重试。已提交的登录只能再次核对。
                scope.async { renew(current) }.also { renewal = it }
            } else previous
        }
        return task.await() && isCurrent(lease)
    }

    private suspend fun renew(lease: Lease): Boolean {
        val start = System.nanoTime()
        val candidate = synchronized(lock) {
            if (active !== lease) return false
            val password = saved?.password
            if (password == null) {
                requireInput(lease, null, AuthState.LoggedOut("登录已过期，请重新登录"))
                return false
            }
            Attempt(source = "会话续期", username = lease.username, client = clientFactory(null), remember = true,
                password = password).also { renewalCandidate = it }
        }
        try {
            val outcome = withTimeoutOrNull(30_000) {
                when (val submission = candidate.client.submitLogin(candidate.username, checkNotNull(candidate.password), null) { candidate.sent = true }) {
                    is LoginSubmission.Rejected -> requireInput(lease, null, AuthState.LoggedOut(submission.message))
                    is LoginSubmission.NeedsInput -> {
                        val image = withTimeoutOrNull(5_000) { captcha(candidate) }
                        requireInput(lease, candidate, AuthState.LoggedOut(submission.message, captchaRequired = true, captchaImage = image))
                    }
                    LoginSubmission.Pending -> return@withTimeoutOrNull confirmRenewal(lease, candidate)
                }
                false
            }
            if (outcome == true) {
                record(candidate, "身份已匹配", start)
                return true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 平台暂时不可达时保留当前账号和同范围快照。
        } finally {
            synchronized(lock) {
                if (renewalCandidate === candidate && !candidate.sent) renewalCandidate = null
                if (renewalCandidate !== candidate && attempt !== candidate && active?.client !== candidate.client) candidate.client.close()
            }
        }
        record(candidate, "续期未确认", start)
        return false
    }

    private suspend fun confirmRenewal(lease: Lease, candidate: Attempt): Boolean =
        when (val decision = withTimeoutOrNull(10_000) { verify(candidate) } ?: SessionDecision.Unrecognized) {
            is SessionDecision.Verified -> synchronized(lock) {
                if (active !== lease) return@synchronized false
                val warning = persist(candidate)
                active = Lease(lease.epoch, lease.version + 1, lease.username, candidate.client, lease.lifetime)
                renewal = null
                renewalCandidate = null
                lease.client.close()
                _state.value = (_state.value as AuthState.LoggedIn).copy(
                    displayName = decision.name, studentId = decision.studentId, warning = warning,
                )
                true
            }
            SessionDecision.Expired, SessionDecision.Mismatch -> {
                requireInput(lease, null, AuthState.LoggedOut("登录已过期，请重新登录"))
                false
            }
            SessionDecision.Unrecognized -> false
        }

    private fun requireInput(lease: Lease, candidate: Attempt?, result: AuthState.LoggedOut) = synchronized(lock) {
        if (active !== lease) return@synchronized
        active = null
        lease.lifetime.cancel()
        lease.client.close()
        renewalCandidate?.takeIf { it !== candidate }?.client?.close()
        renewalCandidate = null
        saved = null
        storage.invalidate(explicitExit = false)
        attempt = candidate
        _state.value = result
        renewal = null
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (exiting) return@withContext
            exiting = true
            _state.value = AuthState.Exiting
            storage.invalidate(explicitExit = true)
            active?.client?.close()
            active?.lifetime?.cancel()
            active = null
            attempt?.client?.close()
            attempt = null
            renewalCandidate?.client?.close()
            renewalCandidate = null
            renewal?.cancel()
            renewal = null
            saved = null
            events.clear()
        }
        var cleaned = false
        try {
            cleaned = withContext(NonCancellable) { completeExitCleanup() }
        } finally {
            synchronized(lock) {
                exiting = false
                _state.value = AuthState.LoggedOut(
                    message = if (cleaned) null else "已退出账号，本机网页会话将在下次启动时继续清理",
                )
            }
        }
    }

    private suspend fun completeExitCleanup(): Boolean {
        if (!clearSafely(clearAccountData)) return false
        storage.finishExitCleanup()
        return true
    }

    private suspend fun clearSafely(clean: suspend () -> Unit): Boolean = try {
        withTimeoutOrNull(8_000) { clean(); true } == true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    fun loginDemo() = synchronized(lock) {
        if (!exiting && _state.value is AuthState.LoggedOut) {
            attempt?.client?.close()
            attempt = null
            _state.value = AuthState.LoggedIn("demo", demo = true, displayName = "演示同学", studentId = com.hebeu.jw.data.demo.DemoData.STUDENT_ID)
        }
    }

    fun clearSavedPassword() = synchronized(lock) {
        storage.forgetPassword()
        saved = saved?.copy(password = null)
    }

    fun exitDemo() = synchronized(lock) {
        if ((_state.value as? AuthState.LoggedIn)?.demo == true) _state.value = AuthState.LoggedOut()
    }

    private fun SessionDecision.description() = when (this) {
        is SessionDecision.Verified -> "身份已匹配"
        SessionDecision.Expired -> "会话已失效"
        SessionDecision.Unrecognized -> "无法核对身份"
        SessionDecision.Mismatch -> "身份不匹配"
    }
}
