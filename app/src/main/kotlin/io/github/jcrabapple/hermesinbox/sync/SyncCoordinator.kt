package io.github.jcrabapple.hermesinbox.sync

import android.content.Context
import io.github.jcrabapple.hermesinbox.BuildConfig
import io.github.jcrabapple.hermesinbox.database.InboxDatabase
import io.github.jcrabapple.hermesinbox.database.entity.ItemEntity
import io.github.jcrabapple.hermesinbox.database.entity.JobEntity
import io.github.jcrabapple.hermesinbox.database.entity.NotificationEventEntity
import io.github.jcrabapple.hermesinbox.database.entity.PendingMutationEntity
import io.github.jcrabapple.hermesinbox.database.entity.ScheduleEntity
import io.github.jcrabapple.hermesinbox.database.entity.SeenDeliveryEntity
import io.github.jcrabapple.hermesinbox.database.entity.ServerEntity
import io.github.jcrabapple.hermesinbox.network.client.InboxApiClient
import io.github.jcrabapple.hermesinbox.network.client.ServerConfig
import io.github.jcrabapple.hermesinbox.network.client.SseEventClient
import io.github.jcrabapple.hermesinbox.network.model.InboxJson
import io.github.jcrabapple.hermesinbox.network.model.ItemDetailDto
import io.github.jcrabapple.hermesinbox.network.model.PairRequest
import io.github.jcrabapple.hermesinbox.network.model.PushPayloadDto
import io.github.jcrabapple.hermesinbox.network.model.PushPayloadJobDto
import io.github.jcrabapple.hermesinbox.network.model.PushRegistrationDto
import io.github.jcrabapple.hermesinbox.network.model.RulesResponse
import io.github.jcrabapple.hermesinbox.network.model.UsageResponse
import io.github.jcrabapple.hermesinbox.network.security.buildHardenedOkHttpClient
import io.github.jcrabapple.hermesinbox.push.InboxNotificationPoster
import io.github.jcrabapple.hermesinbox.push.UnifiedPushTransport
import io.github.jcrabapple.hermesinbox.security.AndroidKeystoreCredentialStore
import io.github.jcrabapple.hermesinbox.security.DeviceCredential
import io.github.jcrabapple.hermesinbox.security.PushKeyManager
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import okhttp3.OkHttpClient

data class SyncHealthState(
    val syncing: Boolean = false,
    val sseConnected: Boolean = false,
    val lastSyncMs: Long = 0L,
    val lastError: String? = null,
    val rulesSnapshot: RulesResponse? = null,
)

class SyncCoordinator(
    private val context: Context,
    private val database: InboxDatabase,
    private val credentialStore: AndroidKeystoreCredentialStore,
    private val pushKeyManager: PushKeyManager,
    private val scope: CoroutineScope,
    private val allowLoopbackCleartext: Boolean = BuildConfig.DEBUG,
) {
    private val _health = MutableStateFlow(SyncHealthState())
    val health: StateFlow<SyncHealthState> = _health.asStateFlow()

    private var sseJob: Job? = null

    private fun httpClientFor(allowInsecureLan: Boolean): OkHttpClient =
        buildHardenedOkHttpClient(
            allowInsecureTailscaleLan = allowInsecureLan,
            allowLoopbackCleartext = allowLoopbackCleartext,
        )

    suspend fun activeApiClient(): Pair<ServerEntity, InboxApiClient>? {
        val srv = database.serverDao().getActive() ?: return null
        val cred = credentialStore.getCredential(srv.serverId) ?: return null
        val client = InboxApiClient(
            httpClient = httpClientFor(srv.allowInsecureTailscaleLan),
            config = ServerConfig(
                baseUrl = srv.baseUrl,
                bearerToken = cred.bearerToken,
                cfAccessClientId = cred.cfAccessClientId,
                cfAccessClientSecret = cred.cfAccessClientSecret,
                allowInsecureTailscaleLan = srv.allowInsecureTailscaleLan,
                allowLoopbackCleartext = allowLoopbackCleartext,
            ),
        )
        return srv to client
    }

    suspend fun pairServer(
        baseUrl: String,
        pairCode: String,
        deviceName: String,
        allowInsecureTailscaleLan: Boolean = false,
        cfAccessClientId: String? = null,
        cfAccessClientSecret: String? = null,
    ): Result<ServerEntity> = runCatching {
        val cleanUrl = baseUrl.trim().trimEnd('/')
        val api = InboxApiClient(
            httpClient = httpClientFor(allowInsecureTailscaleLan),
            config = ServerConfig(
                baseUrl = cleanUrl,
                cfAccessClientId = cfAccessClientId?.takeIf { it.isNotBlank() },
                cfAccessClientSecret = cfAccessClientSecret?.takeIf { it.isNotBlank() },
                allowInsecureTailscaleLan = allowInsecureTailscaleLan,
                allowLoopbackCleartext = allowLoopbackCleartext,
            ),
        )
        val deviceId = "android-" + UUID.randomUUID().toString().take(12)
        val resp = api.pairWithCode(
            PairRequest(
                id = deviceId,
                name = deviceName.ifBlank { "Android Phone" },
                platform = "android",
                appVersion = BuildConfig.VERSION_NAME,
                tz = TimeZone.getDefault().id,
                pairCode = pairCode.trim(),
            )
        )
        credentialStore.saveCredential(
            DeviceCredential(
                serverId = resp.serverId,
                deviceId = resp.id,
                bearerToken = resp.deviceToken,
                cfAccessClientId = cfAccessClientId?.takeIf { it.isNotBlank() },
                cfAccessClientSecret = cfAccessClientSecret?.takeIf { it.isNotBlank() },
            )
        )
        val entity = ServerEntity(
            serverId = resp.serverId,
            displayName = cleanUrl.removePrefix("https://").removePrefix("http://"),
            baseUrl = cleanUrl,
            deviceId = resp.id,
            allowInsecureTailscaleLan = allowInsecureTailscaleLan,
            lastSyncRev = 0L,
            lastNotificationCursor = 0L,
            rulesVersion = 1,
            pushCryptoMode = resp.pushCrypto,
            active = true,
            updatedAtMs = System.currentTimeMillis(),
        )
        database.serverDao().upsert(entity)
        syncAll()
        entity
    }

    suspend fun syncAll(postMissedNotifications: Boolean = false): Boolean {
        val pair = activeApiClient() ?: return false
        val (srv, api) = pair
        _health.value = _health.value.copy(syncing = true, lastError = null)
        return try {
            // 1. Flush any queued offline mutations first
            flushOutbox()

            // 2. Delta item sync
            var cursorRev = srv.lastSyncRev
            var rulesVersion = srv.rulesVersion
            var pages = 0
            while (pages < 40) {
                val delta = api.syncDelta(sinceRev = cursorRev, limit = 500)
                if (delta.items.isNotEmpty()) {
                    database.itemsDao().upsertAll(
                        delta.items.map { dto ->
                            val existing = database.itemsDao().getById(dto.id)
                            ItemEntity(
                                id = dto.id,
                                serverId = srv.serverId,
                                source = dto.source,
                                title = dto.title,
                                summary = dto.summary,
                                body = existing?.body,
                                diffJson = existing?.diffJson,
                                extraJson = dto.extra.toString(),
                                status = dto.status,
                                attention = dto.attention != 0,
                                noise = dto.noise != 0,
                                groupKey = dto.groupKey,
                                groupLabel = dto.groupLabel,
                                profile = dto.profile,
                                ts = dto.ts,
                                touchAt = dto.touchAt ?: dto.ts,
                                rev = dto.rev ?: cursorRev,
                                lane = dto.lane ?: "results",
                                read = dto.read != 0,
                                starred = dto.starred != 0,
                                archived = dto.archived != 0,
                                model = dto.model,
                                costUsd = dto.costUsd,
                                tokensIn = existing?.tokensIn,
                                tokensOut = existing?.tokensOut,
                                snoozedUntil = dto.snoozedUntil,
                            )
                        }
                    )
                }
                if (delta.gone.isNotEmpty()) {
                    database.itemsDao().deleteByIds(delta.gone)
                }
                cursorRev = maxOf(cursorRev, delta.nextRev)
                rulesVersion = delta.rulesVersion
                pages++
                if (!delta.more) break
            }
            database.serverDao().updateSyncCursor(srv.serverId, cursorRev, rulesVersion, System.currentTimeMillis())

            // 3. Jobs & Rules
            val jobsResp = api.getJobs()
            database.jobsDao().upsertAll(
                jobsResp.jobs.map { j ->
                    JobEntity(
                        profile = j.profile,
                        id = j.id,
                        name = j.name,
                        inJobsJson = j.inJobsJson,
                        enabled = j.enabled,
                        state = j.state,
                        pausedReason = j.pausedReason,
                        schedule = j.schedule,
                        nextRunAt = j.nextRunAt,
                        lastRunAt = j.lastRunAt,
                        lastStatus = j.lastStatus,
                        lastError = j.lastError,
                        lastDeliveryError = j.lastDeliveryError,
                        deliver = j.deliver,
                        failureLane = j.failureLane,
                        failureStreak = j.failureStreak,
                        runs = j.runs,
                        unread = j.unread,
                        failed7d = j.stats.failed7d,
                        cost30dUsd = j.stats.cost30dUsd,
                        jobClass = j.jobClass,
                        inferredClass = j.inferredClass,
                        classSource = j.classSource,
                        classReason = j.classReason,
                        classConfidence = j.classConfidence,
                        mode = j.mode,
                        modeSource = j.modeSource,
                        suggestedMode = j.suggestedMode,
                        priority = j.priority,
                        muteUntil = j.muteUntil,
                        alwaysPushFailures = j.alwaysPushFailures,
                        collapseRepeatAlerts = j.collapseRepeatAlerts,
                        excludeNoise = j.excludeNoise,
                        alsoDeliversToJson = InboxJson.encodeToString(
                            ListSerializer(String.serializer()),
                            j.alsoDeliversTo,
                        ),
                        deliversToInbox = j.deliversToInbox,
                        alsoPushedByHerald = j.alsoPushedByHerald,
                        coverageGap = j.coverageGap,
                    )
                }
            )

            val rulesResp = api.getRules()
            database.rulesDao().clearSchedules()
            database.rulesDao().upsertSchedules(
                rulesResp.schedules.map { s ->
                    ScheduleEntity(
                        id = s.id,
                        type = s.type,
                        name = s.name,
                        enabled = s.enabled,
                        tz = s.tz,
                        days = s.days,
                        startMin = s.startMin,
                        endMin = s.endMin,
                        optionsJson = s.options.toString(),
                    )
                }
            )

            // 4. Notification audit log + T2 reconciliation
            val notifs = api.getNotifications(since = srv.lastNotificationCursor, limit = 100)
            if (notifs.events.isNotEmpty()) {
                database.rulesDao().upsertEvents(
                    notifs.events.map { e ->
                        NotificationEventEntity(
                            id = e.id,
                            itemId = e.itemId,
                            profile = e.profile,
                            jobId = e.jobId,
                            source = e.source,
                            kind = e.kind,
                            severity = e.severity,
                            channel = e.channel,
                            title = e.title,
                            text = e.text,
                            decision = e.decision,
                            reason = e.reason,
                            releaseAt = e.releaseAt,
                            batchId = e.batchId,
                            createdAt = e.createdAt,
                        )
                    }
                )
                if (postMissedNotifications) {
                    val nowEpoch = System.currentTimeMillis() / 1000.0
                    for (e in notifs.events) {
                        if (e.decision != "push") continue
                        if (nowEpoch - e.createdAt > 43200.0) continue
                        val marked = database.seenDeliveryDao().markSeen(
                            SeenDeliveryEntity(srv.serverId, e.id, System.currentTimeMillis())
                        )
                        if (marked > 0) {
                            InboxNotificationPoster.postPayload(
                                context,
                                srv.serverId,
                                PushPayloadDto(
                                    id = e.id,
                                    ts = e.createdAt.toLong(),
                                    kind = e.kind,
                                    sev = e.severity,
                                    ch = e.channel,
                                    title = e.title,
                                    text = e.text,
                                    job = e.jobId?.let { PushPayloadJobDto(e.profile ?: "default", it, it) },
                                    item = e.itemId,
                                    batch = if (e.kind == "digest" || e.kind == "summary") e.id else null,
                                ),
                            )
                        }
                    }
                }
                database.serverDao().updateNotificationCursor(srv.serverId, notifs.nextCursor)
                runCatching { api.ackNotifications(srv.deviceId, notifs.nextCursor) }
            }

            _health.value = _health.value.copy(
                syncing = false,
                lastSyncMs = System.currentTimeMillis(),
                lastError = null,
                rulesSnapshot = rulesResp,
            )
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (exc: Exception) {
            _health.value = _health.value.copy(syncing = false, lastError = exc.message ?: "Sync failed")
            false
        }
    }

    suspend fun fetchItemDetail(itemId: Long): ItemDetailDto? {
        val (_, api) = activeApiClient() ?: return null
        return runCatching {
            val detail = api.getItem(itemId)
            val diffJson = detail.diff?.let {
                InboxJson.encodeToString(io.github.jcrabapple.hermesinbox.network.model.DiffDto.serializer(), it)
            }
            var body = detail.body
            // For HTML/SVG artifacts, also load the file content (up to 2MB) for inline sandboxed rendering.
            if (detail.source == "artifact") {
                val mime = detail.extra["mime"]?.toString()?.trim('"')?.lowercase().orEmpty()
                val exists = detail.extra["exists"]?.toString() != "false"
                if (exists && (mime == "text/html" || mime == "application/xhtml+xml" || mime == "image/svg+xml")) {
                    val htmlFile = runCatching { api.getItemFileText(itemId) }.getOrNull()
                    if (!htmlFile.isNullOrBlank()) {
                        body = htmlFile
                    }
                }
            }
            database.itemsDao().updateDetail(itemId, body, diffJson, detail.tokensIn, detail.tokensOut)
            detail
        }.getOrNull()
    }

    suspend fun fetchUsage(days: Int = 30): UsageResponse? {
        val (_, api) = activeApiClient() ?: return null
        return runCatching { api.getUsage(days) }.getOrNull()
    }

    suspend fun flushOutbox(): Boolean {
        val (srv, api) = activeApiClient() ?: return false
        val pending = database.outboxDao().listPending(50)
        var allOk = true
        for (mut in pending) {
            if (mut.serverId != srv.serverId) continue
            try {
                api.postRawJson(mut.endpoint, mut.bodyJson)
                database.outboxDao().delete(mut.idempotencyKey)
            } catch (exc: Exception) {
                database.outboxDao().recordFailure(mut.idempotencyKey, exc.message ?: "network error")
                allOk = false
            }
        }
        return allOk
    }

    suspend fun queueItemMutation(
        itemId: Long,
        read: Boolean? = null,
        starred: Boolean? = null,
        archived: Boolean? = null,
        snoozedUntil: Double? = null,
        clearSnooze: Boolean = false,
    ) {
        val srv = database.serverDao().getActive() ?: return
        if (read != null) database.itemsDao().setRead(itemId, read)
        if (starred != null) database.itemsDao().setStarred(itemId, starred)
        if (archived != null) database.itemsDao().setArchived(itemId, archived)
        if (clearSnooze) database.itemsDao().setSnoozedUntil(itemId, null)
        else if (snoozedUntil != null) database.itemsDao().setSnoozedUntil(itemId, snoozedUntil)

        val body = buildJsonObject {
            if (read != null) put("read", JsonPrimitive(read))
            if (starred != null) put("starred", JsonPrimitive(starred))
            if (archived != null) put("archived", JsonPrimitive(archived))
            if (clearSnooze) put("snoozed_until", JsonPrimitive(0))
            else if (snoozedUntil != null) put("snoozed_until", JsonPrimitive(snoozedUntil))
        }.toString()
        database.outboxDao().enqueue(
            PendingMutationEntity(
                idempotencyKey = "item-$itemId-${System.currentTimeMillis()}-${UUID.randomUUID()}",
                serverId = srv.serverId,
                endpoint = "/api/items/$itemId",
                bodyJson = body,
                createdAtMs = System.currentTimeMillis(),
            )
        )
        InboxWorkers.enqueueMutationFlush(context)
    }

    suspend fun queueBulkMarkRead(ids: List<Long>) {
        if (ids.isEmpty()) return
        val srv = database.serverDao().getActive() ?: return
        val nowMs = System.currentTimeMillis()
        ids.chunked(500).forEachIndexed { idx, chunk ->
            database.itemsDao().markAllRead(chunk)
            val body = buildJsonObject {
                put("action", JsonPrimitive("read"))
                put("ids", buildJsonArray { chunk.forEach { add(JsonPrimitive(it)) } })
            }.toString()
            database.outboxDao().enqueue(
                PendingMutationEntity(
                    idempotencyKey = "bulk-read-$nowMs-$idx-${UUID.randomUUID()}",
                    serverId = srv.serverId,
                    endpoint = "/api/bulk",
                    bodyJson = body,
                    createdAtMs = nowMs,
                )
            )
        }
        InboxWorkers.enqueueMutationFlush(context)
        runCatching { flushOutbox() }
    }

    suspend fun updateJobRule(profile: String, jobId: String, fields: JsonObject): Boolean {
        val (srv, api) = activeApiClient() ?: return false
        return try {
            api.updateJobRule(profile, jobId, fields)
            syncAll()
            true
        } catch (_: Exception) {
            database.outboxDao().enqueue(
                PendingMutationEntity(
                    idempotencyKey = "rule-$profile-$jobId-${System.currentTimeMillis()}",
                    serverId = srv.serverId,
                    endpoint = "/api/rules/jobs/$profile/$jobId",
                    bodyJson = fields.toString(),
                    createdAtMs = System.currentTimeMillis(),
                )
            )
            InboxWorkers.enqueueMutationFlush(context)
            false
        }
    }

    suspend fun muteAll(forSeconds: Double?): Boolean {
        val (_, api) = activeApiClient() ?: return false
        return runCatching {
            api.muteAll(forSeconds = forSeconds, clear = forSeconds == null)
            syncAll()
            true
        }.getOrDefault(false)
    }

    suspend fun flushDigestNow(): Int {
        val (_, api) = activeApiClient() ?: return 0
        return runCatching {
            val res = api.flushDigestNow()
            syncAll()
            res.flushed ?: 0
        }.getOrDefault(0)
    }

    suspend fun updateGlobalRules(fields: JsonObject): Boolean {
        val (_, api) = activeApiClient() ?: return false
        return runCatching {
            api.updateGlobalRules(fields)
            syncAll()
            true
        }.getOrDefault(false)
    }

    suspend fun setDnd(until: Double?, hard: Boolean): Boolean {
        val (_, api) = activeApiClient() ?: return false
        return runCatching {
            api.setDnd(until, hard)
            syncAll()
            true
        }.getOrDefault(false)
    }

    suspend fun syncPushEndpointToServer(endpoint: String?): Boolean {
        val (srv, api) = activeApiClient() ?: return false
        val keys = pushKeyManager.getOrCreateKeyMaterial()
        val reg = endpoint?.let {
            PushRegistrationDto(
                transport = "unifiedpush",
                endpoint = it,
                p256dh = keys.p256dhBase64Url,
                auth = keys.authBase64Url,
            )
        }
        return runCatching { api.updateDevicePush(srv.deviceId, reg); true }.getOrDefault(false)
    }

    suspend fun reportDeviceSettings(settings: Map<String, JsonElement>) {
        val (srv, api) = activeApiClient() ?: return
        val ep = pushKeyManager.getRegisteredEndpoint()
        val keys = pushKeyManager.getOrCreateKeyMaterial()
        val reg = ep?.let { PushRegistrationDto("unifiedpush", it, keys.p256dhBase64Url, keys.authBase64Url) }
        runCatching { api.updateDevicePush(srv.deviceId, reg, settings) }
    }

    /**
     * Device-first irreversible push disable: clears UnifiedPush + local endpoint immediately,
     * then notifies server best-effort without blocking on network reachability.
     */
    suspend fun disablePushOnThisDevice() {
        UnifiedPushTransport.unregisterDistributor(context)
        pushKeyManager.clearPushRegistration()
        syncPushEndpointToServer(null)
    }

    suspend fun unpairCurrentServer() {
        val pair = activeApiClient()
        UnifiedPushTransport.unregisterDistributor(context)
        pushKeyManager.clearPushRegistration()
        if (pair != null) {
            val (srv, api) = pair
            runCatching { api.revokeDevice(srv.deviceId) }
            credentialStore.deleteCredential(srv.serverId)
            database.serverDao().delete(srv.serverId)
        }
        stopForegroundSse()
    }

    fun startForegroundSse() {
        if (sseJob?.isActive == true) return
        sseJob = scope.launch {
            while (isActive) {
                val pair = activeApiClient()
                if (pair == null) {
                    delay(5_000)
                    continue
                }
                val (srv, _) = pair
                val cred = credentialStore.getCredential(srv.serverId) ?: break
                val sse = SseEventClient(
                    httpClient = httpClientFor(srv.allowInsecureTailscaleLan),
                    config = ServerConfig(
                        baseUrl = srv.baseUrl,
                        bearerToken = cred.bearerToken,
                        cfAccessClientId = cred.cfAccessClientId,
                        cfAccessClientSecret = cred.cfAccessClientSecret,
                        allowInsecureTailscaleLan = srv.allowInsecureTailscaleLan,
                        allowLoopbackCleartext = allowLoopbackCleartext,
                    ),
                )
                try {
                    _health.value = _health.value.copy(sseConnected = true)
                    sse.stream(lastEventId = srv.lastNotificationCursor).collect { frame ->
                        if (frame.event == "sync" || frame.event == "rules" || frame.event == "notification") {
                            syncAll(postMissedNotifications = false)
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    _health.value = _health.value.copy(sseConnected = false)
                    delay(5_000)
                }
            }
        }
    }

    fun stopForegroundSse() {
        sseJob?.cancel()
        sseJob = null
        _health.value = _health.value.copy(sseConnected = false)
    }
}
