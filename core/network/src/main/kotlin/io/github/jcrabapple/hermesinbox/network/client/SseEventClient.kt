package io.github.jcrabapple.hermesinbox.network.client

import io.github.jcrabapple.hermesinbox.network.security.TailscaleLanSecurityPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class SseFrame(
    val event: String,
    val id: String? = null,
    val data: String,
)

/**
 * Lightweight (~60-line) OkHttp SSE reader for `GET /api/events`.
 * Ignores `: ping` keepalive comments and respects coroutine cancellation cleanly.
 */
class SseEventClient(
    private val httpClient: OkHttpClient,
    private val config: ServerConfig,
) {
    fun stream(lastEventId: Long? = null): Flow<SseFrame> = flow {
        val url = config.baseUrl.trimEnd('/') + "/api/events"
        TailscaleLanSecurityPolicy.validateUrl(
            rawUrl = url,
            allowInsecureTailscaleLan = config.allowInsecureTailscaleLan,
            allowLoopbackCleartext = config.allowLoopbackCleartext,
        )
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-store")
        config.bearerToken?.takeIf { it.isNotBlank() }?.let {
            reqBuilder.header("Authorization", "Bearer $it")
        }
        if (url.startsWith("https://", ignoreCase = true)) {
            config.cfAccessClientId?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("CF-Access-Client-Id", it) }
            config.cfAccessClientSecret?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("CF-Access-Client-Secret", it) }
        }
        if (lastEventId != null && lastEventId > 0) {
            reqBuilder.header("Last-Event-ID", lastEventId.toString())
        }

        val streamClient = httpClient.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()

        streamClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw InboxHttpException(resp.code, resp.message)
            }
            val source = resp.body?.source() ?: return@use
            var eventType = "message"
            var eventId: String? = null
            val dataBuf = StringBuilder()

            while (currentCoroutineContext().isActive && !source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                when {
                    line.isEmpty() -> {
                        if (dataBuf.isNotEmpty()) {
                            emit(SseFrame(event = eventType, id = eventId, data = dataBuf.toString()))
                            dataBuf.setLength(0)
                        }
                        eventType = "message"
                        eventId = null
                    }
                    line.startsWith(":") -> Unit // keepalive `: ping`
                    line.startsWith("event:") -> eventType = line.removePrefix("event:").trim()
                    line.startsWith("id:") -> eventId = line.removePrefix("id:").trim()
                    line.startsWith("data:") -> {
                        if (dataBuf.isNotEmpty()) dataBuf.append('\n')
                        dataBuf.append(line.removePrefix("data:").trimStart())
                    }
                }
            }
        }
    }.flowOn(Dispatchers.IO)
}
