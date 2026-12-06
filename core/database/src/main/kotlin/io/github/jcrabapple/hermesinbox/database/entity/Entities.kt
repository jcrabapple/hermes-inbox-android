package io.github.jcrabapple.hermesinbox.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "servers")
data class ServerEntity(
    @PrimaryKey val serverId: String,
    val displayName: String,
    val baseUrl: String,
    val deviceId: String,
    val allowInsecureTailscaleLan: Boolean = false,
    val lastSyncRev: Long = 0,
    val lastNotificationCursor: Long = 0,
    val rulesVersion: Int = 1,
    val pushCryptoMode: String = "aes128gcm",
    val active: Boolean = true,
    val updatedAtMs: Long = 0,
)

@Entity(
    tableName = "items",
    indices = [
        Index(value = ["lane", "archived", "ts"]),
        Index(value = ["source", "groupKey", "ts"]),
        Index(value = ["rev"]),
    ],
)
data class ItemEntity(
    @PrimaryKey val id: Long,
    val serverId: String,
    val source: String,
    val title: String,
    val summary: String,
    val body: String? = null,
    val diffJson: String? = null,
    val extraJson: String = "{}",
    val status: String,
    val attention: Boolean,
    val noise: Boolean,
    val groupKey: String,
    val groupLabel: String,
    val profile: String,
    val ts: Double,
    val touchAt: Double = 0.0,
    val rev: Long = 0,
    val lane: String = "results",
    val read: Boolean = false,
    val starred: Boolean = false,
    val archived: Boolean = false,
    val model: String? = null,
    val costUsd: Double? = null,
    val tokensIn: Long? = null,
    val tokensOut: Long? = null,
    val snoozedUntil: Double? = null,
)

@Fts4(contentEntity = ItemEntity::class)
@Entity(tableName = "items_fts")
data class ItemFtsEntity(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowId: Long,
    val title: String,
    val summary: String,
    val body: String?,
    val groupLabel: String,
)

@Entity(
    tableName = "jobs",
    primaryKeys = ["profile", "id"],
)
data class JobEntity(
    val profile: String,
    val id: String,
    val name: String,
    val inJobsJson: Boolean = true,
    val enabled: Boolean = true,
    val state: String? = null,
    val pausedReason: String? = null,
    val schedule: String? = null,
    val nextRunAt: String? = null,
    val lastRunAt: String? = null,
    val lastStatus: String? = null,
    val lastError: String? = null,
    val lastDeliveryError: String? = null,
    val deliver: String? = null,
    val failureLane: String = "none",
    val failureStreak: Int = 0,
    val runs: Int = 0,
    val unread: Int = 0,
    val failed7d: Int = 0,
    val cost30dUsd: Double = 0.0,
    val jobClass: String = "silent",
    val inferredClass: String = "silent",
    val classSource: String = "auto",
    val classReason: String = "deliver_local",
    val classConfidence: String = "high",
    val mode: String = "failures",
    val modeSource: String = "default",
    val suggestedMode: String? = null,
    val priority: String = "normal",
    val muteUntil: Double? = null,
    val alwaysPushFailures: Boolean? = null,
    val collapseRepeatAlerts: Boolean = true,
    val excludeNoise: Boolean = true,
    val alsoDeliversToJson: String = "[]",
    val deliversToInbox: Boolean = false,
    val alsoPushedByHerald: Boolean = false,
    val coverageGap: Boolean = false,
)

@Entity(tableName = "schedules")
data class ScheduleEntity(
    @PrimaryKey val id: Int,
    val type: String,
    val name: String,
    val enabled: Boolean,
    val tz: String,
    val days: Int,
    val startMin: Int,
    val endMin: Int?,
    val optionsJson: String = "{}",
)

@Entity(tableName = "notification_events")
data class NotificationEventEntity(
    @PrimaryKey val id: Long,
    val itemId: Long?,
    val profile: String?,
    val jobId: String?,
    val source: String,
    val kind: String,
    val severity: String,
    val channel: String,
    val title: String,
    val text: String,
    val decision: String,
    val reason: String,
    val releaseAt: Double?,
    val batchId: Long?,
    val createdAt: Double,
)

@Entity(
    tableName = "pending_mutations",
    indices = [Index(value = ["createdAtMs"])],
)
data class PendingMutationEntity(
    @PrimaryKey val idempotencyKey: String,
    val serverId: String,
    val endpoint: String,
    val bodyJson: String,
    val attempts: Int = 0,
    val lastError: String? = null,
    val createdAtMs: Long,
)

@Entity(
    tableName = "seen_deliveries",
    primaryKeys = ["serverId", "eventId"],
)
data class SeenDeliveryEntity(
    val serverId: String,
    val eventId: Long,
    val seenAtMs: Long,
)
