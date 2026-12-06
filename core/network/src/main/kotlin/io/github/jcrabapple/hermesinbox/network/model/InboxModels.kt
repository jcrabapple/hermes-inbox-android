package io.github.jcrabapple.hermesinbox.network.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

val InboxJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    isLenient = true
}

@Serializable
data class SummaryResponse(
    val views: SummaryViews,
    val sources: Map<String, SourceCount> = emptyMap(),
    val groups: List<GroupSummary> = emptyList(),
    val notify: NotifySummary? = null,
    @SerialName("last_index") val lastIndex: LastIndexInfo? = null,
    val now: Double = 0.0,
    @SerialName("next_snooze") val nextSnooze: Double? = null,
)

@Serializable
data class SummaryViews(
    val inbox: Int = 0,
    val results: Int = 0,
    val activity: Int = 0,
    val attention: Int = 0,
    @SerialName("attention_total") val attentionTotal: Int = 0,
    val starred: Int = 0,
    val snoozed: Int = 0,
    val archive: Int = 0,
)

@Serializable
data class SourceCount(
    val total: Int = 0,
    val unread: Int = 0,
)

@Serializable
data class GroupSummary(
    val source: String,
    @SerialName("group_key") val groupKey: String,
    @SerialName("group_label") val groupLabel: String,
    val profile: String = "default",
    val total: Int = 0,
    val unread: Int = 0,
    val attention: Int = 0,
    @SerialName("last_status") val lastStatus: String? = null,
    @SerialName("last_ts") val lastTs: Double = 0.0,
)

@Serializable
data class LastIndexInfo(
    val at: Double = 0.0,
    val took: Double = 0.0,
    val priced: Int = 0,
    val sources: Map<String, Map<String, String>> = emptyMap(),
)

@Serializable
data class NotifySummary(
    val enabled: Boolean = true,
    @SerialName("dnd_active") val dndActive: Boolean = false,
    @SerialName("dnd_hard") val dndHard: Boolean = false,
    @SerialName("muted_all") val mutedAll: Boolean = false,
    @SerialName("mute_all_until") val muteAllUntil: Double? = null,
    @SerialName("quiet_active") val quietActive: Boolean = false,
    @SerialName("quiet_release_at") val quietReleaseAt: Double? = null,
    val held: Int = 0,
    @SerialName("held_quiet") val heldQuiet: Int = 0,
    @SerialName("held_digest") val heldDigest: Int = 0,
    @SerialName("digest_next_at") val digestNextAt: Double? = null,
    @SerialName("push_crypto") val pushCrypto: String = "aes128gcm",
)

@Serializable
data class ItemListDto(
    val id: Long,
    val source: String,
    val title: String,
    val summary: String = "",
    val status: String = "info",
    val attention: Int = 0,
    val noise: Int = 0,
    @SerialName("group_key") val groupKey: String = "",
    @SerialName("group_label") val groupLabel: String = "",
    val profile: String = "default",
    val ts: Double = 0.0,
    val read: Int = 0,
    val starred: Int = 0,
    val archived: Int = 0,
    val model: String? = null,
    @SerialName("cost_usd") val costUsd: Double? = null,
    @SerialName("snoozed_until") val snoozedUntil: Double? = null,
    val rev: Long? = null,
    val lane: String? = null,
    @SerialName("touch_at") val touchAt: Double? = null,
    val extra: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class ItemsListResponse(
    val items: List<ItemListDto> = emptyList(),
    val next: String? = null,
    val total: Int = 0,
    val unread: Int = 0,
)

@Serializable
data class ItemDetailDto(
    val id: Long,
    val source: String,
    @SerialName("source_ref") val sourceRef: String = "",
    val title: String,
    val summary: String = "",
    val body: String = "",
    val status: String = "info",
    val attention: Int = 0,
    val noise: Int = 0,
    @SerialName("group_key") val groupKey: String = "",
    @SerialName("group_label") val groupLabel: String = "",
    val profile: String = "default",
    val ts: Double = 0.0,
    val read: Int = 0,
    val starred: Int = 0,
    val archived: Int = 0,
    val model: String? = null,
    @SerialName("cost_usd") val costUsd: Double? = null,
    @SerialName("tokens_in") val tokensIn: Long? = null,
    @SerialName("tokens_out") val tokensOut: Long? = null,
    @SerialName("snoozed_until") val snoozedUntil: Double? = null,
    val extra: JsonObject = JsonObject(emptyMap()),
    val diff: DiffDto? = null,
)

@Serializable
data class DiffDto(
    @SerialName("added_n") val addedN: Int = 0,
    @SerialName("removed_n") val removedN: Int = 0,
    val hunks: List<DiffHunkDto> = emptyList(),
    @SerialName("more_hunks") val moreHunks: Int = 0,
)

@Serializable
data class DiffHunkDto(
    val before: List<String> = emptyList(),
    val removed: List<String> = emptyList(),
    val added: List<String> = emptyList(),
    val after: List<String> = emptyList(),
)

@Serializable
data class SyncResponse(
    val items: List<ItemListDto> = emptyList(),
    val gone: List<Long> = emptyList(),
    @SerialName("next_rev") val nextRev: Long = 0,
    val more: Boolean = false,
    @SerialName("rules_version") val rulesVersion: Int = 1,
    val now: Double = 0.0,
)

@Serializable
data class JobsResponse(
    val jobs: List<JobDto> = emptyList(),
)

@Serializable
data class JobStats24hDto(
    val runs: Int = 0,
    val failed: Int = 0,
    val pushed: Int = 0,
    val held: Int = 0,
)

@Serializable
data class JobStatsDto(
    val runs: Int = 0,
    val unread: Int = 0,
    @SerialName("failed_7d") val failed7d: Int = 0,
    @SerialName("cost_30d_usd") val cost30dUsd: Double = 0.0,
    @SerialName("last_item_id") val lastItemId: Long? = null,
)

@Serializable
data class JobDto(
    val id: String,
    val profile: String = "default",
    val name: String,
    @SerialName("in_jobs_json") val inJobsJson: Boolean = true,
    val enabled: Boolean = true,
    val state: String? = null,
    @SerialName("paused_at") val pausedAt: String? = null,
    @SerialName("paused_reason") val pausedReason: String? = null,
    val schedule: String? = null,
    @SerialName("schedule_kind") val scheduleKind: String? = null,
    @SerialName("interval_minutes") val intervalMinutes: Int? = null,
    val tz: String? = null,
    @SerialName("next_run_at") val nextRunAt: String? = null,
    @SerialName("last_run_at") val lastRunAt: String? = null,
    @SerialName("last_status") val lastStatus: String? = null,
    @SerialName("last_error") val lastError: String? = null,
    @SerialName("last_delivery_error") val lastDeliveryError: String? = null,
    val deliver: String? = null,
    @SerialName("failure_deliver") val failureDeliver: String? = null,
    @SerialName("failure_lane") val failureLane: String = "none",
    @SerialName("failure_streak") val failureStreak: Int = 0,
    val model: String? = null,
    val provider: String? = null,
    @SerialName("no_agent") val noAgent: Boolean = false,
    @SerialName("has_script") val hasScript: Boolean = false,
    @SerialName("script_name") val scriptName: String? = null,
    val runs: Int = 0,
    val unread: Int = 0,
    @SerialName("class") val jobClass: String = "silent",
    @SerialName("inferred_class") val inferredClass: String = "silent",
    @SerialName("class_source") val classSource: String = "auto",
    @SerialName("class_reason") val classReason: String = "deliver_local",
    @SerialName("class_confidence") val classConfidence: String = "high",
    val mode: String = "failures",
    @SerialName("mode_source") val modeSource: String = "default",
    @SerialName("suggested_mode") val suggestedMode: String? = null,
    val priority: String = "normal",
    @SerialName("mute_until") val muteUntil: Double? = null,
    @SerialName("push_content") val pushContent: String? = null,
    @SerialName("digest_slot_id") val digestSlotId: Int? = null,
    @SerialName("always_push_failures") val alwaysPushFailures: Boolean? = null,
    @SerialName("collapse_repeat_alerts") val collapseRepeatAlerts: Boolean = true,
    @SerialName("exclude_noise") val excludeNoise: Boolean = true,
    @SerialName("also_delivers_to") val alsoDeliversTo: List<String> = emptyList(),
    @SerialName("delivers_to_inbox") val deliversToInbox: Boolean = false,
    @SerialName("also_pushed_by_herald") val alsoPushedByHerald: Boolean = false,
    @SerialName("coverage_gap") val coverageGap: Boolean = false,
    @SerialName("stats_24h") val stats24h: JobStats24hDto = JobStats24hDto(),
    val stats: JobStatsDto = JobStatsDto(),
    @SerialName("recent_events") val recentEvents: List<NotificationEventDto> = emptyList(),
)

@Serializable
data class RulesResponse(
    val version: Int = 1,
    val global: GlobalRulesDto = GlobalRulesDto(),
    val schedules: List<ScheduleDto> = emptyList(),
    val sources: List<SourceRuleDto> = emptyList(),
    val jobs: List<JobRuleDto> = emptyList(),
    @SerialName("mute_all_until") val muteAllUntil: Double? = null,
    val dnd: DndStateDto = DndStateDto(),
    @SerialName("tz_degraded") val tzDegraded: Boolean = false,
    @SerialName("digest_preview") val digestPreview: DigestPreviewDto? = null,
)

@Serializable
data class GlobalRulesDto(
    val enabled: Boolean = true,
    @SerialName("quiet_breakthrough") val quietBreakthrough: String = "critical",
    @SerialName("digest_failures_immediate") val digestFailuresImmediate: Boolean = true,
    @SerialName("rate_limit_per_hour") val rateLimitPerHour: Int = 12,
    @SerialName("streak_steps") val streakSteps: List<Int> = listOf(1, 2, 5, 10, 25),
    @SerialName("streak_repeat_every") val streakRepeatEvery: Int = 50,
    @SerialName("renotify_after_hours") val renotifyAfterHours: Int = 24,
    @SerialName("catchup_coalesce_over") val catchupCoalesceOver: Int = 5,
    @SerialName("notify_recovery") val notifyRecovery: Boolean = true,
    @SerialName("snooze_return_push") val snoozeReturnPush: Boolean = true,
    @SerialName("push_content") val pushContent: String = "full",
    @SerialName("default_mode") val defaultMode: Map<String, String> = emptyMap(),
)

@Serializable
data class ScheduleDto(
    val id: Int,
    val type: String,
    val name: String,
    val enabled: Boolean = true,
    val tz: String,
    val days: Int = 127,
    @SerialName("start_min") val startMin: Int,
    @SerialName("end_min") val endMin: Int? = null,
    val options: JsonObject = JsonObject(emptyMap()),
    @SerialName("last_fired_slot") val lastFiredSlot: String? = null,
    @SerialName("updated_at") val updatedAt: Double = 0.0,
)

@Serializable
data class SourceRuleDto(
    val source: String,
    val kind: String,
    val mode: String,
    @SerialName("is_default") val isDefault: Boolean = true,
)

@Serializable
data class JobRuleDto(
    val profile: String,
    @SerialName("job_id") val jobId: String,
    @SerialName("class_override") val classOverride: String? = null,
    val mode: String? = null,
    val priority: String = "normal",
    @SerialName("mute_until") val muteUntil: Double? = null,
    @SerialName("push_content") val pushContent: String? = null,
    @SerialName("digest_slot_id") val digestSlotId: Int? = null,
    @SerialName("always_push_failures") val alwaysPushFailures: Boolean? = null,
    @SerialName("collapse_repeat_alerts") val collapseRepeatAlerts: Boolean = true,
    @SerialName("exclude_noise") val excludeNoise: Boolean = true,
    @SerialName("updated_at") val updatedAt: Double = 0.0,
)

@Serializable
data class DndStateDto(
    val until: Double? = null,
    val hard: Boolean = false,
)

@Serializable
data class DigestPreviewGroupDto(
    val key: String,
    val count: Int,
    val sample: String = "",
)

@Serializable
data class DigestPreviewDto(
    @SerialName("next_at") val nextAt: Double? = null,
    @SerialName("schedule_name") val scheduleName: String? = null,
    val count: Int = 0,
    val groups: List<DigestPreviewGroupDto> = emptyList(),
)

@Serializable
data class TraceStepDto(
    val gate: String,
    val result: String,
)

@Serializable
data class DeliveryStatusDto(
    val state: String,
    val transport: String,
    val attempts: Int = 0,
    @SerialName("sent_at") val sentAt: Double? = null,
    @SerialName("acked_at") val ackedAt: Double? = null,
)

@Serializable
data class NotificationEventDto(
    val id: Long,
    @SerialName("item_id") val itemId: Long? = null,
    val profile: String? = null,
    @SerialName("job_id") val jobId: String? = null,
    val source: String,
    val kind: String,
    val severity: String,
    @SerialName("class") val klass: String? = null,
    val mode: String? = null,
    val channel: String,
    val title: String,
    val text: String = "",
    val decision: String,
    val reason: String,
    val trace: List<TraceStepDto> = emptyList(),
    @SerialName("release_at") val releaseAt: Double? = null,
    @SerialName("batch_id") val batchId: Long? = null,
    @SerialName("created_at") val createdAt: Double = 0.0,
    val delivery: DeliveryStatusDto? = null,
    val members: List<Long> = emptyList(),
)

@Serializable
data class NotificationsResponse(
    val events: List<NotificationEventDto> = emptyList(),
    @SerialName("next_cursor") val nextCursor: Long = 0,
    val now: Double = 0.0,
)

@Serializable
data class SimulateResponse(
    val decision: String,
    val reason: String,
    @SerialName("release_at") val releaseAt: Double? = null,
    val channel: String,
    val kind: String,
    val severity: String,
    val klass: String? = null,
    val mode: String? = null,
    val title: String = "",
    val text: String = "",
    val trace: List<TraceStepDto> = emptyList(),
    @SerialName("event_id") val eventId: Long? = null,
)

@Serializable
data class PairRequest(
    val id: String? = null,
    val name: String,
    val platform: String = "android",
    @SerialName("app_version") val appVersion: String? = null,
    val tz: String? = null,
    @SerialName("pair_code") val pairCode: String? = null,
)

@Serializable
data class PairResponse(
    val id: String,
    @SerialName("device_token") val deviceToken: String,
    @SerialName("server_id") val serverId: String,
    @SerialName("baseline_item_id") val baselineItemId: Long = 0,
    @SerialName("push_crypto") val pushCrypto: String = "aes128gcm",
    @SerialName("latest_rev") val latestRev: Long = 0,
)

@Serializable
data class PushRegistrationDto(
    val transport: String = "unifiedpush",
    val endpoint: String,
    val p256dh: String,
    val auth: String,
)

@Serializable
data class PushPayloadJobDto(
    val p: String = "default",
    val id: String,
    val n: String = "",
)

@Serializable
data class PushPayloadDto(
    val v: Int = 1,
    val id: Long,
    val ts: Long = 0,
    val kind: String,
    val sev: String = "info",
    val ch: String = "cron_results",
    val title: String,
    val text: String = "",
    val job: PushPayloadJobDto? = null,
    val item: Long? = null,
    val grp: String = "",
    val batch: Long? = null,
    @SerialName("member_item_ids") val memberItemIds: List<Long> = emptyList(),
    val actions: List<String> = emptyList(),
)

@Serializable
data class UsageResponse(
    val days: Int = 30,
    val runs: Int = 0,
    @SerialName("priced_runs") val pricedRuns: Int = 0,
    @SerialName("cost_usd") val costUsd: Double = 0.0,
    @SerialName("tokens_in") val tokensIn: Long = 0,
    @SerialName("tokens_out") val tokensOut: Long = 0,
    @SerialName("by_job") val byJob: List<UsageJobDto> = emptyList(),
    @SerialName("by_model") val byModel: List<UsageModelDto> = emptyList(),
    @SerialName("by_day") val byDay: List<UsageDayDto> = emptyList(),
)

@Serializable
data class UsageJobDto(
    @SerialName("group_key") val groupKey: String,
    val profile: String = "default",
    val label: String = "",
    val runs: Int = 0,
    val priced: Int = 0,
    val cost: Double = 0.0,
    val tin: Long = 0,
    val tout: Long = 0,
    val avg: Double? = null,
    val models: List<String> = emptyList(),
)

@Serializable
data class UsageModelDto(
    val model: String,
    val runs: Int = 0,
    val cost: Double = 0.0,
    val tin: Long = 0,
    val tout: Long = 0,
)

@Serializable
data class UsageDayDto(
    val day: String,
    val cost: Double = 0.0,
    val runs: Int = 0,
)

@Serializable
data class OkResponse(
    val ok: Boolean = true,
    val version: Int? = null,
    val id: Long? = null,
    val flushed: Int? = null,
    val acked: Int? = null,
    val changed: Int? = null,
    val extra: JsonElement? = null,
)
