package io.github.jcrabapple.hermesinbox.network.client

import io.github.jcrabapple.hermesinbox.network.model.InboxJson
import io.github.jcrabapple.hermesinbox.network.model.ItemDetailDto
import io.github.jcrabapple.hermesinbox.network.model.ItemsListResponse
import io.github.jcrabapple.hermesinbox.network.model.JobDto
import io.github.jcrabapple.hermesinbox.network.model.JobsResponse
import io.github.jcrabapple.hermesinbox.network.model.NotificationEventDto
import io.github.jcrabapple.hermesinbox.network.model.NotificationsResponse
import io.github.jcrabapple.hermesinbox.network.model.OkResponse
import io.github.jcrabapple.hermesinbox.network.model.PairRequest
import io.github.jcrabapple.hermesinbox.network.model.PairResponse
import io.github.jcrabapple.hermesinbox.network.model.PushRegistrationDto
import io.github.jcrabapple.hermesinbox.network.model.RulesResponse
import io.github.jcrabapple.hermesinbox.network.model.SimulateResponse
import io.github.jcrabapple.hermesinbox.network.model.SummaryResponse
import io.github.jcrabapple.hermesinbox.network.model.SyncResponse
import io.github.jcrabapple.hermesinbox.network.model.UsageResponse
import io.github.jcrabapple.hermesinbox.network.security.SecretRedactor
import io.github.jcrabapple.hermesinbox.network.security.TailscaleLanSecurityPolicy
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class ServerConfig(
    val baseUrl: String,
    val bearerToken: String? = null,
    val cfAccessClientId: String? = null,
    val cfAccessClientSecret: String? = null,
    val allowInsecureTailscaleLan: Boolean = false,
    val allowLoopbackCleartext: Boolean = false,
)

class InboxHttpException(val statusCode: Int, message: String) :
    IOException("HTTP $statusCode: ${SecretRedactor.redact(message)}")

/**
 * Pure OkHttp 4.12 + kotlinx.serialization REST client for Hermes Inbox v2.7.0 (GET/POST only).
 */
class InboxApiClient(
    private val httpClient: OkHttpClient,
    private val config: ServerConfig,
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val base = config.baseUrl.trimEnd('/')

    private fun newRequest(path: String, query: Map<String, String?> = emptyMap()): Request.Builder {
        TailscaleLanSecurityPolicy.validateUrl(
            rawUrl = base + path,
            allowInsecureTailscaleLan = config.allowInsecureTailscaleLan,
            allowLoopbackCleartext = config.allowLoopbackCleartext,
        )
        val urlBuilder = (base + path).toHttpUrl().newBuilder()
        for ((k, v) in query) {
            if (v != null) urlBuilder.addQueryParameter(k, v)
        }
        val url = urlBuilder.build()
        val b = Request.Builder().url(url)
        config.bearerToken?.takeIf { it.isNotBlank() }?.let {
            b.header("Authorization", "Bearer $it")
        }
        if (url.isHttps) {
            config.cfAccessClientId?.takeIf { it.isNotBlank() }?.let { b.header("CF-Access-Client-Id", it) }
            config.cfAccessClientSecret?.takeIf { it.isNotBlank() }?.let { b.header("CF-Access-Client-Secret", it) }
        }
        return b
    }

    private suspend fun <T> execute(request: Request, serializer: KSerializer<T>): T =
        withContext(Dispatchers.IO) {
            httpClient.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw InboxHttpException(resp.code, raw.ifBlank { resp.message })
                }
                InboxJson.decodeFromString(serializer, raw)
            }
        }

    private suspend fun <T> get(
        path: String,
        serializer: KSerializer<T>,
        query: Map<String, String?> = emptyMap(),
    ): T = execute(newRequest(path, query).get().build(), serializer)

    private suspend fun <T> postJson(
        path: String,
        bodyJson: String,
        serializer: KSerializer<T>,
    ): T {
        val req = newRequest(path)
            .post(bodyJson.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .build()
        return execute(req, serializer)
    }

    suspend fun pairWithCode(request: PairRequest): PairResponse {
        val body = InboxJson.encodeToString(PairRequest.serializer(), request)
        return postJson("/api/devices/pair", body, PairResponse.serializer())
    }

    suspend fun getSummary(): SummaryResponse = get("/api/summary", SummaryResponse.serializer())

    suspend fun getItems(
        view: String = "results",
        source: String? = null,
        group: String? = null,
        profile: String? = null,
        queryText: String? = null,
        archived: String? = null,
        snoozed: String? = null,
        batch: Long? = null,
        before: String? = null,
        limit: Int = 60,
    ): ItemsListResponse = get(
        "/api/items",
        ItemsListResponse.serializer(),
        mapOf(
            "view" to view,
            "source" to source,
            "group" to group,
            "profile" to profile,
            "q" to queryText,
            "archived" to archived,
            "snoozed" to snoozed,
            "batch" to batch?.toString(),
            "before" to before,
            "limit" to limit.toString(),
        ),
    )

    suspend fun getItem(id: Long): ItemDetailDto = get("/api/items/$id", ItemDetailDto.serializer())

    suspend fun getItemFileText(id: Long, maxBytes: Int = 2_000_000): String =
        withContext(Dispatchers.IO) {
            val req = newRequest("/api/items/$id/file").get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw InboxHttpException(resp.code, resp.message)
                }
                val bytes = resp.body?.source()?.let { src ->
                    src.request(maxBytes.toLong())
                    val buf = src.buffer.clone()
                    val count = minOf(buf.size, maxBytes.toLong())
                    buf.readByteArray(count)
                } ?: ByteArray(0)
                String(bytes, Charsets.UTF_8)
            }
        }

    suspend fun updateItem(
        id: Long,
        read: Boolean? = null,
        starred: Boolean? = null,
        archived: Boolean? = null,
        snoozedUntil: Double? = null,
        clearSnooze: Boolean = false,
    ): OkResponse {
        val obj = buildJsonObject {
            if (read != null) put("read", JsonPrimitive(read))
            if (starred != null) put("starred", JsonPrimitive(starred))
            if (archived != null) put("archived", JsonPrimitive(archived))
            if (clearSnooze) put("snoozed_until", JsonPrimitive(0))
            else if (snoozedUntil != null) put("snoozed_until", JsonPrimitive(snoozedUntil))
        }
        return postJson("/api/items/$id", obj.toString(), OkResponse.serializer())
    }

    suspend fun bulkAction(action: String, ids: List<Long>): OkResponse {
        val obj = buildJsonObject {
            put("action", JsonPrimitive(action))
            put("ids", buildJsonArray { ids.forEach { add(JsonPrimitive(it)) } })
        }
        return postJson("/api/bulk", obj.toString(), OkResponse.serializer())
    }

    suspend fun getJobs(
        jobClass: String? = null,
        profile: String? = null,
        mode: String? = null,
        q: String? = null,
    ): JobsResponse = get(
        "/api/jobs",
        JobsResponse.serializer(),
        mapOf("class" to jobClass, "profile" to profile, "mode" to mode, "q" to q),
    )

    suspend fun getJobDetail(profile: String, jobId: String): JobDto =
        get("/api/jobs/$profile/$jobId", JobDto.serializer())

    suspend fun getRules(): RulesResponse = get("/api/rules", RulesResponse.serializer())

    suspend fun updateJobRule(profile: String, jobId: String, fields: JsonObject): OkResponse =
        postJson("/api/rules/jobs/$profile/$jobId", fields.toString(), OkResponse.serializer())

    suspend fun updateSourceRule(source: String, kind: String, mode: String): OkResponse {
        val obj = buildJsonObject {
            put("kind", JsonPrimitive(kind))
            put("mode", JsonPrimitive(mode))
        }
        return postJson("/api/rules/sources/$source", obj.toString(), OkResponse.serializer())
    }

    suspend fun updateGlobalRules(fields: JsonObject): OkResponse =
        postJson("/api/rules/global", fields.toString(), OkResponse.serializer())

    suspend fun createSchedule(fields: JsonObject): OkResponse =
        postJson("/api/rules/schedules", fields.toString(), OkResponse.serializer())

    suspend fun updateSchedule(id: Int, fields: JsonObject): OkResponse =
        postJson("/api/rules/schedules/$id", fields.toString(), OkResponse.serializer())

    suspend fun setDnd(until: Double?, hard: Boolean = false): OkResponse {
        val obj = buildJsonObject {
            put("until", until?.let { JsonPrimitive(it) } ?: JsonPrimitive(null as String?))
            put("hard", JsonPrimitive(hard))
        }
        return postJson("/api/rules/dnd", obj.toString(), OkResponse.serializer())
    }

    suspend fun muteAll(forSeconds: Double? = null, clear: Boolean = false): OkResponse {
        val obj = if (clear || forSeconds == null) {
            buildJsonObject { put("until", JsonPrimitive(null as String?)) }
        } else {
            buildJsonObject { put("for", JsonPrimitive(forSeconds)) }
        }
        return postJson("/api/rules/mute-all", obj.toString(), OkResponse.serializer())
    }

    suspend fun flushDigestNow(): OkResponse = postJson("/api/rules/digest/flush", "{}", OkResponse.serializer())

    suspend fun simulateRule(profile: String, jobId: String, outcome: String, at: Double? = null): SimulateResponse {
        val obj = buildJsonObject {
            put("profile", JsonPrimitive(profile))
            put("job_id", JsonPrimitive(jobId))
            put("outcome", JsonPrimitive(outcome))
            if (at != null) put("at", JsonPrimitive(at))
        }
        return postJson("/api/rules/simulate", obj.toString(), SimulateResponse.serializer())
    }

    suspend fun getNotifications(
        since: Long = 0,
        limit: Int = 100,
        decision: String? = null,
    ): NotificationsResponse = get(
        "/api/notifications",
        NotificationsResponse.serializer(),
        mapOf("since" to since.toString(), "limit" to limit.toString(), "decision" to decision),
    )

    suspend fun getNotification(id: Long): NotificationEventDto =
        get("/api/notifications/$id", NotificationEventDto.serializer())

    suspend fun ackNotifications(deviceId: String, upto: Long): OkResponse {
        val obj = buildJsonObject {
            put("device_id", JsonPrimitive(deviceId))
            put("upto", JsonPrimitive(upto))
        }
        return postJson("/api/notifications/ack", obj.toString(), OkResponse.serializer())
    }

    suspend fun syncDelta(sinceRev: Long, limit: Int = 200): SyncResponse = get(
        "/api/sync",
        SyncResponse.serializer(),
        mapOf("since_rev" to sinceRev.toString(), "limit" to limit.toString()),
    )

    suspend fun updateDevicePush(
        deviceId: String,
        push: PushRegistrationDto?,
        settings: Map<String, JsonElement>? = null,
    ): OkResponse {
        val obj = buildJsonObject {
            if (push == null) {
                put("push", JsonPrimitive(null as String?))
            } else {
                put("push", InboxJson.encodeToJsonElement(PushRegistrationDto.serializer(), push))
            }
            if (settings != null) {
                put("settings", JsonObject(settings))
            }
        }
        return postJson("/api/devices/$deviceId", obj.toString(), OkResponse.serializer())
    }

    suspend fun revokeDevice(deviceId: String): OkResponse =
        postJson("/api/devices/$deviceId/revoke", "{}", OkResponse.serializer())

    suspend fun getUsage(days: Int = 30): UsageResponse =
        get("/api/usage", UsageResponse.serializer(), mapOf("days" to days.toString()))

    suspend fun postRawJson(endpoint: String, bodyJson: String): OkResponse =
        postJson(endpoint, bodyJson, OkResponse.serializer())
}
