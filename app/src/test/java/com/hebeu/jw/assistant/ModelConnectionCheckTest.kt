package com.hebeu.jw.assistant

import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class ModelConnectionCheckTest {
    private val config = ModelConfig("https://fixture.invalid/v1/chat/completions", "fixture-model", "fake-test-key")

    /** Goes through request construction and real response decoding; the final transport is local-only. */
    private fun fixture(code: Int, body: String, inspect: (Request) -> Unit = {}): Completion =
        AssistantGateway(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            inspect(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("Fixture")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        })

    @Test fun chatRoundTripCarriesOnlySyntheticProbeAndUsesActualSelectedModel() = runBlocking {
        var called = 0
        val gateway = fixture(200, """{"choices":[{"message":{"role":"assistant","content":"OK."},"finish_reason":"stop"}]}""") { req ->
            called++
            assertEquals("POST", req.method)
            assertEquals(config.endpoint, req.url.toString())
            assertNull(req.header("Cookie"))
            assertEquals("Bearer fake-test-key", req.header("Authorization"))
            val body = Json.parseToJsonElement(Buffer().also { requireNotNull(req.body).writeTo(it) }.readUtf8()).jsonObject
            assertEquals(setOf("model", "messages", "max_tokens"), body.keys)
            assertEquals("fixture-model", body.getValue("model").jsonPrimitive.content)
            val only = body.getValue("messages").jsonArray.single().jsonObject
            assertEquals("user", only.getValue("role").jsonPrimitive.content)
            assertEquals("Reply with only OK.", only.getValue("content").jsonPrimitive.content)
        }
        assertEquals(ModelCheckResult.READY, gateway.checkModel(config))
        assertEquals(1, called)
    }

    @Test fun httpErrorsAreActionableAndNeverEchoProviderMessageOrKey() = runBlocking {
        val cases = mapOf(401 to ModelCheckResult.AUTH, 403 to ModelCheckResult.AUTH,
            404 to ModelCheckResult.NOT_FOUND, 400 to ModelCheckResult.REJECTED, 422 to ModelCheckResult.REJECTED,
            402 to ModelCheckResult.QUOTA, 429 to ModelCheckResult.QUOTA, 504 to ModelCheckResult.TIMEOUT,
            503 to ModelCheckResult.SERVICE)
        for ((code, expected) in cases) {
            val actual = fixture(code, "SENSITIVE fake-test-key content").checkModel(config)
            assertEquals("http=$code", expected, actual)
            assertFalse((actual.label + actual.advice).contains("fake-test-key"))
        }
    }

    @Test fun successfulHttpWithoutChatReceiptIsNotVerified() = runBlocking {
        val badBodies = listOf("<html>Login required</html>", """{"data":[{"id":"fixture-model"}]}""",
            """{"choices":[{"message":{"role":"assistant","content":"maintenance"}}]}""",
            """{"choices":[{"message":{"role":"assistant","content":""}}]}""", "x".repeat(132000))
        for (body in badBodies) assertEquals(ModelCheckResult.INVALID_REPLY, fixture(200, body).checkModel(config))
    }

    @Test fun transientNetworkTimeoutTlsAndCancellationAreDistinct() = runBlocking {
        for ((exception, expected) in listOf(SocketTimeoutException() to ModelCheckResult.TIMEOUT,
            UnknownHostException() to ModelCheckResult.NETWORK, SSLHandshakeException("") to ModelCheckResult.TLS)) {
            assertEquals(expected, Completion { _, _ -> throw exception }.checkModel(config))
        }
        try {
            Completion { _, _ -> throw CancellationException() }.checkModel(config)
            fail("cancelled probes must not be saved as failed")
        } catch (_: CancellationException) {}
    }

    @Test fun verificationSurvivesRestartButNotChangesAccountSwitchDeleteOrStaleCompletion() {
        val payloads = mutableMapOf<String, String>()
        fun newStore() = ModelStore(payloads::get, { s, v -> payloads[s] = v; true }, { payloads.remove(it) })
        val store = newStore()
        val ready = ModelCheck(ModelCheckResult.READY, 1720000000000L)
        assertTrue(store.save("A", config))
        assertNull(store.load("A")?.check)
        assertTrue(store.recordCheck("A", config, ready))
        assertEquals(ready, newStore().load("A")?.check)
        assertNull(store.load("B"))
        val changes = listOf(ModelConfig(config.endpoint, config.model, "another-fake-key"),
            ModelConfig(config.endpoint, "new-model", config.key),
            ModelConfig("https://different.invalid/chat/completions", config.model, config.key))
        for (different in changes) {
            assertTrue(store.save("A", different))
            assertNull(newStore().load("A")?.check)
            assertFalse(store.recordCheck("A", config, ready))
        }
        assertTrue(store.save("A", null))
        assertNull(newStore().load("A"))
        assertFalse(store.recordCheck("A", changes.last(), ready))
    }

    @Test fun legacyCredentialsLoadAsUntestedWithoutConfusingAnExplicitNewModelId() {
        val old = """{"endpoint":"https://api.deepseek.com/chat/completions","model":"deepseek-chat","key":"fake-key"}"""
        val loaded = requireNotNull(StoredModel.decode(old))
        assertEquals("deepseek-flash", loaded.config.model)
        assertNull(loaded.check)
        val modern = requireNotNull(StoredModel.decode("""{"config":$old}"""))
        assertEquals("deepseek-chat", modern.config.model)
        assertNull(modern.check)
    }
}
