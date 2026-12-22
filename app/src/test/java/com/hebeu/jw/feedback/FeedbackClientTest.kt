package com.hebeu.jw.feedback

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackClientTest {
    private val draft = FeedbackDraft(FeedbackCategory.BUG, " 课表显示不完整 ", null, "1.1.0", 35)

    @Test
    fun serializesOnlyExplicitlyDisclosedFieldsAndOmitsBlankContact() {
        val payload = Json.parseToJsonElement(draft.copy(contact = "   ").json()) as JsonObject
        assertEquals(setOf("category", "description", "appVersion", "androidApi"), payload.keys)
        assertEquals("bug", payload.getValue("category").jsonPrimitive.content)
        assertEquals("课表显示不完整", payload.getValue("description").jsonPrimitive.content)
        assertEquals("35", payload.getValue("androidApi").jsonPrimitive.content)
        val contacted = Json.parseToJsonElement(draft.copy(contact = "help@example.test").json()) as JsonObject
        assertEquals(payload.keys + "contact", contacted.keys)
        assertEquals("help@example.test", contacted.getValue("contact").jsonPrimitive.content)
    }

    @Test
    fun validatesBeforeSubmissionAndCopyDoesNotInventReceipt() {
        assertNotNull(draft.copy(description = "   ").error())
        assertNotNull(draft.copy(description = "x".repeat(FEEDBACK_DESCRIPTION_LIMIT + 1)).error())
        assertNotNull(draft.copy(contact = "x".repeat(FEEDBACK_CONTACT_LIMIT + 1)).error())
        assertNotNull(draft.copy(description = "学号：12345678").error())
        assertNotNull(draft.copy(description = "Cookie: session-key").error())
        assertNotNull(draft.copy(description = "密码: abc123").error())
        assertNull(draft.copy(description = "密码登录失败").error())
        val content = draft.copyText()
        assertTrue(content.contains("课表显示不完整"))
        assertTrue(content.contains("Android API：35"))
        assertFalse(content.contains("联系方式："))
        assertFalse(content.contains("编号"))
    }

    @Test
    fun rejectsUnconfiguredOrUnsafeBaseUrl() {
        listOf("", "http://example.test", "example.test", "https://name:secret@example.test",
            "https://example.test?token=123", "https://example.test#fragment").forEach {
            assertNull("must reject $it", feedbackEndpoint(it))
        }
        assertEquals("https://example.test/api/v1/feedback", feedbackEndpoint("https://example.test/")?.toString())
        assertEquals("https://example.test/service/api/v1/feedback", feedbackEndpoint("https://example.test/service/")?.toString())
    }

    @Test
    fun demoAndInvalidInputsNeverInvokeTransport() = runBlocking {
        val requests = AtomicInteger()
        val transport = fakeTransport(201, """{"id":"feedback-001"}""") { requests.incrementAndGet() }
        val demo = FeedbackClient("https://example.test", true, transport)
        val unconfigured = FeedbackClient("", false, transport)
        val live = FeedbackClient("https://example.test", false, transport)
        assertFalse(demo.canSubmit)
        assertFalse(unconfigured.canSubmit)
        assertTrue(live.canSubmit)
        assertTrue(demo.submit(draft) is FeedbackResult.Failed)
        assertTrue(unconfigured.submit(draft) is FeedbackResult.Failed)
        assertTrue(live.submit(draft.copy(description = " ")) is FeedbackResult.Failed)
        assertEquals(0, requests.get())
    }

    @Test
    fun actualSubmissionUsesJsonPostWithoutAccountOrCookieHeadersAndRequiresReceipt() = runBlocking {
        val requests = AtomicInteger()
        val captured = AtomicReference<Request>()
        val transport = fakeTransport(201, """{"id":"feedback-001"}""") { request ->
            requests.incrementAndGet()
            captured.set(request)
        }
        val result = FeedbackClient("https://example.test/", false, transport).submit(draft)
        assertEquals(FeedbackResult.Accepted("feedback-001"), result)
        val request = requireNotNull(captured.get())
        assertEquals("POST", request.method)
        assertEquals("https://example.test/api/v1/feedback", request.url.toString())
        assertNull(request.header("Authorization"))
        assertNull(request.header("Cookie"))
        val buffer = Buffer()
        val body = requireNotNull(request.body)
        assertTrue(body.isOneShot())
        body.writeTo(buffer)
        val payload = Json.parseToJsonElement(buffer.readUtf8()) as JsonObject
        assertEquals(setOf("category", "description", "appVersion", "androidApi"), payload.keys)
        assertEquals(1, requests.get())
    }

    @Test
    fun onlyHttp201WithStringReceiptCountsAsSuccess() = runBlocking {
        val failures = listOf(
            200 to """{"id":"feedback-001"}""",
            201 to """{}""",
            201 to """{"id":""}""",
            201 to """{"id":123}""",
            201 to "not json",
            201 to "x".repeat(8193),
            307 to """{"id":"feedback-001"}""",
            429 to """{"id":"feedback-001"}""",
            500 to """{"id":"feedback-001"}""",
        )
        failures.forEach { (code, body) ->
            val requests = AtomicInteger()
            val result = FeedbackClient("https://example.test", false, fakeTransport(code, body) { requests.incrementAndGet() })
                .submit(draft)
            assertTrue(result is FeedbackResult.Failed)
            assertEquals(1, requests.get())
        }
    }

    private fun fakeTransport(code: Int, body: String, observe: (Request) -> Unit = {}): OkHttpClient =
        OkHttpClient.Builder().addInterceptor { chain ->
            observe(chain.request())
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("test")
                .header("Location", "https://different.test/api/v1/feedback")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
}
