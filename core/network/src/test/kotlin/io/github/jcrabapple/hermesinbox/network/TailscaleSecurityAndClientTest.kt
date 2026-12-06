package io.github.jcrabapple.hermesinbox.network

import io.github.jcrabapple.hermesinbox.network.client.InboxApiClient
import io.github.jcrabapple.hermesinbox.network.client.ServerConfig
import io.github.jcrabapple.hermesinbox.network.client.SseEventClient
import io.github.jcrabapple.hermesinbox.network.security.CloudflareAccessRequiredException
import io.github.jcrabapple.hermesinbox.network.security.SecurityPolicyException
import io.github.jcrabapple.hermesinbox.network.security.TailscaleLanSecurityPolicy
import io.github.jcrabapple.hermesinbox.network.security.buildHardenedOkHttpClient
import java.net.InetAddress
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TailscaleSecurityAndClientTest {

    @Test
    fun cleartextPolicyBlocksPublicIpsAndAllowsTailscaleOptIn() {
        // Default: cleartext blocked even on Tailscale CGNAT
        var blocked = false
        try {
            TailscaleLanSecurityPolicy.validateUrl("http://100.100.10.1:8941", allowInsecureTailscaleLan = false)
        } catch (_: SecurityPolicyException) {
            blocked = true
        }
        assertTrue(blocked)

        // Opt-in: allows 100.64.0.0/10 and RFC1918
        TailscaleLanSecurityPolicy.validateUrl("http://100.100.10.1:8941", allowInsecureTailscaleLan = true)
        TailscaleLanSecurityPolicy.validateUrl("http://192.168.1.20:8941", allowInsecureTailscaleLan = true)

        // REDCHECK: blocks public IPv4 even with opt-in (100.63.255.254 is outside 100.64/10!)
        for (bad in listOf("http://100.63.255.254:8941", "http://8.8.8.8:8941", "http://example.com:8941")) {
            var threw = false
            try {
                TailscaleLanSecurityPolicy.validateUrl(bad, allowInsecureTailscaleLan = true)
            } catch (_: SecurityPolicyException) {
                threw = true
            }
            assertTrue("Expected SecurityPolicyException for $bad", threw)
        }

        // Post-DNS public IP check
        var postDnsBlocked = false
        try {
            TailscaleLanSecurityPolicy.validateResolvedAddress(
                InetAddress.getByName("1.2.3.4"),
                allowInsecureTailscaleLan = true,
            )
        } catch (_: SecurityPolicyException) {
            postDnsBlocked = true
        }
        assertTrue(postDnsBlocked)
    }

    @Test
    fun blocksCloudflareAccessRedirectWithoutForwardingTokenAndStripsCfHeadersOnHttp() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", "https://team.cloudflareaccess.com/cdn-cgi/access/login")
            )
            val client = buildHardenedOkHttpClient(allowLoopbackCleartext = true)
            val api = InboxApiClient(
                httpClient = client,
                config = ServerConfig(
                    baseUrl = server.url("/").toString(),
                    bearerToken = "hi_dev1_secret",
                    cfAccessClientId = "cf-id",
                    cfAccessClientSecret = "cf-secret",
                    allowLoopbackCleartext = true,
                ),
            )
            var cfRedirect = false
            try {
                api.getSummary()
            } catch (_: CloudflareAccessRequiredException) {
                cfRedirect = true
            }
            assertTrue("Expected CloudflareAccessRequiredException on 302", cfRedirect)
            val recorded = server.takeRequest()
            assertEquals("Bearer hi_dev1_secret", recorded.getHeader("Authorization"))
            // CF-Access headers MUST NOT be sent on cleartext HTTP
            assertNull(recorded.getHeader("CF-Access-Client-Id"))
            assertNull(recorded.getHeader("CF-Access-Client-Secret"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun sseReaderParsesHelloNotificationAndIgnoresPing() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody(
                        ": ping\n\n" +
                            "event: hello\n" +
                            "data: {\"rules_version\":4,\"cursor\":10}\n\n" +
                            "event: notification\n" +
                            "id: 11\n" +
                            "data: {\"id\":11,\"title\":\"Alert\"}\n\n"
                    )
            )
            val client = buildHardenedOkHttpClient(allowLoopbackCleartext = true)
            val sse = SseEventClient(
                httpClient = client,
                config = ServerConfig(
                    baseUrl = server.url("/").toString(),
                    bearerToken = "hi_dev1_secret",
                    allowLoopbackCleartext = true,
                ),
            )
            val frames = sse.stream(lastEventId = 10L).toList()
            assertEquals(2, frames.size)
            assertEquals("hello", frames[0].event)
            assertEquals("notification", frames[1].event)
            assertEquals("11", frames[1].id)
            val req = server.takeRequest()
            assertEquals("10", req.getHeader("Last-Event-ID"))
        } finally {
            server.shutdown()
        }
    }
}
