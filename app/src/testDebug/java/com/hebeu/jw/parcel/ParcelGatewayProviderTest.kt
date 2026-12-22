package com.hebeu.jw.parcel

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class ParcelGatewayProviderTest {
    private val credential = ParcelCredential("local", "test-access", 20_000, "test-refresh")

    private fun provider(server: MockWebServer) = ParcelGatewayProvider(
        context = null,
        config = ParcelGatewayConfig("pdd", "测试来源", "https://example.invalid", "client"),
        origin = server.url("/"),
        clock = { 1000 },
    )

    @Test fun readsScopedPagesAndKeepsCodesAsStrings() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"source":"pdd","complete":true,"next_cursor":"next","parcels":[{"id":"one","carrier":"中通","status":"PENDING","pickup_code":{"kind":"single","state":"AVAILABLE","value":"03-001"}}]}"""))
            val page = provider(server).listParcels(credential, "cursor 1")
            val request = server.takeRequest()
            assertEquals("/v1/parcels", request.requestUrl!!.encodedPath)
            assertEquals("pdd", request.requestUrl!!.queryParameter("source"))
            assertEquals("cursor 1", request.requestUrl!!.queryParameter("cursor"))
            assertEquals("Bearer test-access", request.getHeader("Authorization"))
            assertEquals("next", page.nextCursor)
            assertEquals("03-001", page.parcels.single().code?.value)
        }
    }

    @Test fun rejectsWrongSourceAndPreservesRateLimit() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val provider = provider(server)
            server.enqueue(MockResponse().setBody("""{"source":"other","complete":true,"parcels":[]}"""))
            try {
                provider.listParcels(credential, null)
                fail("Expected source mismatch")
            } catch (_: ParcelException.Service) { }
            server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "12"))
            try {
                provider.listParcels(credential, null)
                fail("Expected rate limit")
            } catch (e: ParcelException.RateLimited) {
                assertEquals(12_000L, e.retryAfterMs)
            }
        }
    }

    @Test fun refreshAndRevokeUseOAuthForms() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val provider = provider(server)
            server.enqueue(MockResponse().setBody("""{"access_token":"new","token_type":"Bearer","expires_in":60}"""))
            val renewed = provider.renew(credential) as ParcelRenewResult.Renewed
            assertEquals("new", renewed.credential.token)
            assertEquals("test-refresh", renewed.credential.refreshToken)
            assertEquals(61_000L, renewed.credential.expiresAt)
            assertTrue(server.takeRequest().body.readUtf8().contains("grant_type=refresh_token"))
            server.enqueue(MockResponse().setResponseCode(200))
            server.enqueue(MockResponse().setResponseCode(200))
            assertEquals(ParcelDisconnectResult.Revoked, provider.disconnect(renewed.credential))
            assertEquals("/oauth/revoke", server.takeRequest().path)
            assertEquals("/oauth/revoke", server.takeRequest().path)
        }
    }
}
