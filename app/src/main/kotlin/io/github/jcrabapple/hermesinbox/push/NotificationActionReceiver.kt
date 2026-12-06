package io.github.jcrabapple.hermesinbox.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import io.github.jcrabapple.hermesinbox.InboxApplication
import io.github.jcrabapple.hermesinbox.database.entity.PendingMutationEntity
import io.github.jcrabapple.hermesinbox.sync.InboxWorkers
import java.util.UUID
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/**
 * Offline-first BroadcastReceiver (`android:exported="false"`) for inline notification shade actions:
 * - Mark Read, Archive, Snooze 1h, Mute Job 4h
 * - Digest bulk Mark All Read / Archive All (using bounded `member_item_ids`)
 *
 * Updates Room optimistically, enqueues an idempotent `PendingMutationEntity`, cancels the OS
 * notification immediately, and schedules `OutboundMutationFlushWorker`.
 */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? InboxApplication ?: return
        val action = intent.getStringExtra(InboxNotificationPoster.EXTRA_ACTION) ?: return
        val serverId = intent.getStringExtra(InboxNotificationPoster.EXTRA_SERVER_ID) ?: return
        val itemId = intent.getLongExtra(InboxNotificationPoster.EXTRA_ITEM_ID, -1L)
        val profile = intent.getStringExtra(InboxNotificationPoster.EXTRA_PROFILE)
        val jobId = intent.getStringExtra(InboxNotificationPoster.EXTRA_JOB_ID)
        val memberIds = intent.getLongArrayExtra(InboxNotificationPoster.EXTRA_MEMBER_ITEM_IDS)?.toList().orEmpty()
        val notifTag = intent.getStringExtra(InboxNotificationPoster.EXTRA_NOTIF_TAG)
        val notifId = intent.getIntExtra(InboxNotificationPoster.EXTRA_NOTIF_ID, -1)

        val pending = goAsync()
        app.appScope.launch {
            try {
                withTimeout(8_000L) {
                    val db = app.container.database
                    val nowMs = System.currentTimeMillis()
                    val nowEpoch = nowMs / 1000.0

                    when (action) {
                        InboxNotificationPoster.ACTION_READ -> if (itemId > 0) {
                            db.itemsDao().setRead(itemId, true)
                            db.outboxDao().enqueue(
                                PendingMutationEntity(
                                    idempotencyKey = "read-$itemId-$nowMs-${UUID.randomUUID()}",
                                    serverId = serverId,
                                    endpoint = "/api/items/$itemId",
                                    bodyJson = """{"read":true}""",
                                    createdAtMs = nowMs,
                                )
                            )
                        }
                        InboxNotificationPoster.ACTION_ARCHIVE -> if (itemId > 0) {
                            db.itemsDao().setArchived(itemId, true)
                            db.outboxDao().enqueue(
                                PendingMutationEntity(
                                    idempotencyKey = "archive-$itemId-$nowMs-${UUID.randomUUID()}",
                                    serverId = serverId,
                                    endpoint = "/api/items/$itemId",
                                    bodyJson = """{"archived":true}""",
                                    createdAtMs = nowMs,
                                )
                            )
                        }
                        InboxNotificationPoster.ACTION_SNOOZE_1H -> if (itemId > 0) {
                            val until = nowEpoch + 3600.0
                            db.itemsDao().setSnoozedUntil(itemId, until)
                            db.outboxDao().enqueue(
                                PendingMutationEntity(
                                    idempotencyKey = "snooze-$itemId-$nowMs-${UUID.randomUUID()}",
                                    serverId = serverId,
                                    endpoint = "/api/items/$itemId",
                                    bodyJson = """{"snoozed_until":$until}""",
                                    createdAtMs = nowMs,
                                )
                            )
                        }
                        InboxNotificationPoster.ACTION_MUTE_4H -> if (!profile.isNullOrBlank() && !jobId.isNullOrBlank()) {
                            val until = nowEpoch + 14400.0
                            db.jobsDao().setMuteUntil(profile, jobId, until)
                            db.outboxDao().enqueue(
                                PendingMutationEntity(
                                    idempotencyKey = "mute-$profile-$jobId-$nowMs-${UUID.randomUUID()}",
                                    serverId = serverId,
                                    endpoint = "/api/rules/jobs/$profile/$jobId",
                                    bodyJson = """{"mute_for":14400}""",
                                    createdAtMs = nowMs,
                                )
                            )
                        }
                        InboxNotificationPoster.ACTION_MARK_ALL_READ -> if (memberIds.isNotEmpty()) {
                            db.itemsDao().markAllRead(memberIds)
                            val body = buildJsonObject {
                                put("action", JsonPrimitive("read"))
                                put("ids", buildJsonArray { memberIds.forEach { add(JsonPrimitive(it)) } })
                            }.toString()
                            db.outboxDao().enqueue(
                                PendingMutationEntity(
                                    idempotencyKey = "bulk-read-$nowMs-${UUID.randomUUID()}",
                                    serverId = serverId,
                                    endpoint = "/api/bulk",
                                    bodyJson = body,
                                    createdAtMs = nowMs,
                                )
                            )
                        }
                        InboxNotificationPoster.ACTION_ARCHIVE_ALL -> if (memberIds.isNotEmpty()) {
                            db.itemsDao().archiveAll(memberIds)
                            val body = buildJsonObject {
                                put("action", JsonPrimitive("archive"))
                                put("ids", buildJsonArray { memberIds.forEach { add(JsonPrimitive(it)) } })
                            }.toString()
                            db.outboxDao().enqueue(
                                PendingMutationEntity(
                                    idempotencyKey = "bulk-archive-$nowMs-${UUID.randomUUID()}",
                                    serverId = serverId,
                                    endpoint = "/api/bulk",
                                    bodyJson = body,
                                    createdAtMs = nowMs,
                                )
                            )
                        }
                    }

                    if (notifId > 0) {
                        runCatching {
                            if (notifTag != null) {
                                NotificationManagerCompat.from(context).cancel(notifTag, notifId)
                            } else {
                                NotificationManagerCompat.from(context).cancel(notifId)
                            }
                        }
                    }
                    InboxWorkers.enqueueMutationFlush(context)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
