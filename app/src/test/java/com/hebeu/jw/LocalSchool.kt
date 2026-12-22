package com.hebeu.jw

import com.hebeu.jw.data.remote.JwClient
import com.hebeu.jw.data.remote.PersistentCookieJar
import com.hebeu.jw.data.repo.AuthManager
import com.hebeu.jw.data.repo.SavedSession
import com.hebeu.jw.data.repo.SessionStorage
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger

internal class LocalExchange(val request: RecordedRequest) {
    val response = MockResponse()
    val path get() = request.requestUrl?.encodedPath.orEmpty()
}

internal class LocalSchool : AutoCloseable {
    private val server = MockWebServer()
    private val base: String
    val submissions = AtomicInteger()
    val profileReads = AtomicInteger()

    @Volatile var submit: (LocalExchange) -> Unit = { it.acceptLogin() }
    @Volatile var home: (LocalExchange) -> Unit = { it.reply(200, "<main>合成教务首页</main>") }
    @Volatile var profile: (LocalExchange) -> Unit = { exchange ->
        if (exchange.request.getHeader("Cookie").orEmpty().contains("JSESSIONID=verified")) {
            exchange.profile("20260001")
        } else exchange.reply(200, LOGIN_FORM)
    }
    @Volatile var query: (LocalExchange) -> Unit = { it.reply(404, "missing") }
    @Volatile var loginForm = LOGIN_FORM

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val exchange = LocalExchange(request)
                with(exchange) {
                    when (path) {
                        "/xtgl/login_slogin.html" -> if (request.method == "POST") {
                            submissions.incrementAndGet()
                            submit(this)
                        } else reply(200, loginForm)
                        "/xtgl/index_initMenu.html" -> home(this)
                        "/xsxxxggl/xsgrxxwh_cxXsgrxx.html" -> {
                            profileReads.incrementAndGet()
                            profile(this)
                        }
                        "/kaptcha" -> reply(200, "fake-image", "image/jpeg")
                        else -> query(this)
                    }
                }
                return exchange.response
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        base = "http://127.0.0.1:" + server.port
    }

    fun auth(storage: MemorySession = MemorySession(), cleanup: suspend () -> Unit = {}) =
        AuthManager(storage, { JwClient(PersistentCookieJar(it), base) }, clearAccountData = cleanup)

    override fun close() = server.shutdown()

    companion object {
        const val LOGIN_FORM = """<form><input type="hidden" name="csrftoken" value="csrf"><input type="hidden" name="mmsfjm" value="0"><input name="yhm"><input name="mm"></form>"""
        const val VERIFIED_COOKIE = "JSESSIONID\tverified\t253402300799999\t/\t127.0.0.1\tfalse\ttrue\ttrue\tfalse"
    }
}

internal fun LocalExchange.reply(code: Int, body: String, contentType: String = "text/html") {
    response.setResponseCode(code).setHeader("Content-Type", "$contentType; charset=UTF-8").setBody(body)
}

internal fun LocalExchange.acceptLogin() {
    response.addHeader("Set-Cookie", "JSESSIONID=verified; Path=/; HttpOnly")
    response.addHeader("Location", "/xtgl/index_initMenu.html")
    reply(302, "")
}

internal fun LocalExchange.dropBodyAfterAcceptingLogin() {
    response.addHeader("Set-Cookie", "JSESSIONID=verified; Path=/")
    response.setBody("a".repeat(1000)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
}

internal fun LocalExchange.profile(id: String) {
    reply(200, "<table><tr><th>学号</th><td>$id</td></tr><tr><th>姓名</th><td>合成同学</td></tr></table>")
}

internal class MemorySession(var session: SavedSession? = null) : SessionStorage {
    override val username get() = session?.username
    override var remember = true
    override var exited = false
    override var exitCleanupPending = false
    var saveFails = false

    override fun read() = if (exited) null else session

    override fun save(session: SavedSession, remember: Boolean): Boolean {
        exited = false
        this.remember = remember
        this.session = session.takeUnless { saveFails }
        return !saveFails
    }

    override fun invalidate(explicitExit: Boolean) {
        if (explicitExit) {
            exited = true
            exitCleanupPending = true
        }
        session = null
    }

    override fun finishExitCleanup() {
        exitCleanupPending = false
    }

    override fun forgetPassword() {
        remember = false
        session = session?.copy(password = null)
    }
}
