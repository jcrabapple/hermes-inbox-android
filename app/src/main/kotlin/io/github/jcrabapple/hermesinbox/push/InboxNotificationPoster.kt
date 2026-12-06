package io.github.jcrabapple.hermesinbox.push

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.jcrabapple.hermesinbox.MainActivity
import io.github.jcrabapple.hermesinbox.R
import io.github.jcrabapple.hermesinbox.network.model.PushPayloadDto

/**
 * Posts single-alert deduplicated notifications (`tag = "evt-<id>"`, `setOnlyAlertOnce(true)`)
 * with `VISIBILITY_PRIVATE` lockscreen redaction, distinct `hermesinbox://` PendingIntent URIs,
 * and 3-button offline-first inline shade actions.
 */
object InboxNotificationPoster {
    const val EXTRA_ACTION = "action"
    const val EXTRA_SERVER_ID = "server_id"
    const val EXTRA_ITEM_ID = "item_id"
    const val EXTRA_PROFILE = "profile"
    const val EXTRA_JOB_ID = "job_id"
    const val EXTRA_EVENT_ID = "event_id"
    const val EXTRA_MEMBER_ITEM_IDS = "member_item_ids"
    const val EXTRA_NOTIF_TAG = "notif_tag"
    const val EXTRA_NOTIF_ID = "notif_id"

    const val ACTION_READ = "read"
    const val ACTION_ARCHIVE = "archive"
    const val ACTION_SNOOZE_1H = "snooze1h"
    const val ACTION_MUTE_4H = "mute4h"
    const val ACTION_MARK_ALL_READ = "mark_all_read"
    const val ACTION_ARCHIVE_ALL = "archive_all"

    fun tagForEvent(eventId: Long): String = "evt-$eventId"

    fun notificationIdForEvent(eventId: Long): Int = (eventId and 0x7FFFFFFFL).toInt().coerceAtLeast(1)

    fun buildDeepLinkUri(payload: PushPayloadDto): Uri {
        val job = payload.job
        return when {
            payload.batch != null -> Uri.parse("hermesinbox://digest/${payload.batch}")
            payload.item != null -> Uri.parse("hermesinbox://item/${payload.item}")
            job != null -> Uri.parse("hermesinbox://job/${Uri.encode(job.p)}/${Uri.encode(job.id)}")
            else -> Uri.parse("hermesinbox://inbox")
        }
    }

    fun postPayload(context: Context, serverId: String, payload: PushPayloadDto) {
        val channelId = NotificationChannels.normalizeChannelId(payload.ch)
        val notifTag = tagForEvent(payload.id)
        val notifId = notificationIdForEvent(payload.id)
        val deepLink = buildDeepLinkUri(payload)

        val contentIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = deepLink
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notifId,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val publicText = when (channelId) {
            NotificationChannels.ALERTS_FAILURES -> "Hermes Inbox: 1 alert"
            NotificationChannels.DIGESTS -> "Hermes Inbox: Scheduled digest"
            else -> "Hermes Inbox: 1 new update"
        }
        val publicVersion = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_hermes_inbox)
            .setContentTitle("Hermes Inbox")
            .setContentText(publicText)
            .build()

        val groupKey = "hermes_inbox:$serverId:$channelId"
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_hermes_inbox)
            .setContentTitle(payload.title.take(140))
            .setContentText(payload.text.take(240))
            .setSubText(payload.job?.let { "${it.n} · ${it.p}" })
            .setContentIntent(contentPending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setGroup(groupKey)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setCategory(
                when (channelId) {
                    NotificationChannels.ALERTS_FAILURES -> NotificationCompat.CATEGORY_ERROR
                    NotificationChannels.DIGESTS -> NotificationCompat.CATEGORY_STATUS
                    else -> NotificationCompat.CATEGORY_MESSAGE
                }
            )

        if (channelId == NotificationChannels.DIGESTS || payload.batch != null) {
            val style = NotificationCompat.InboxStyle().setBigContentTitle(payload.title.take(140))
            payload.text.split(";").map { it.trim() }.filter { it.isNotEmpty() }.take(5).forEach {
                style.addLine(it)
            }
            builder.setStyle(style)
        } else if (payload.text.isNotBlank()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(payload.text.take(300)))
        }

        // Attach up to 3 allowlisted inline shade actions.
        val allowedActions = when (channelId) {
            NotificationChannels.DIGESTS -> listOf(ACTION_MARK_ALL_READ, ACTION_ARCHIVE_ALL, "open_digest")
            NotificationChannels.ALERTS_FAILURES -> listOf(ACTION_READ, ACTION_SNOOZE_1H, ACTION_MUTE_4H)
            else -> listOf(ACTION_READ, ACTION_ARCHIVE, ACTION_MUTE_4H)
        }
        val effectiveActions = (payload.actions.ifEmpty { allowedActions }).filter { it in allowedActions }.take(3)
        for ((idx, verb) in effectiveActions.withIndex()) {
            if (verb == "open_digest") {
                builder.addAction(0, "Open Digest", contentPending)
                continue
            }
            if ((verb == ACTION_READ || verb == ACTION_ARCHIVE || verb == ACTION_SNOOZE_1H) && payload.item == null) continue
            if (verb == ACTION_MUTE_4H && payload.job == null) continue
            if ((verb == ACTION_MARK_ALL_READ || verb == ACTION_ARCHIVE_ALL) && payload.memberItemIds.isEmpty()) continue

            val label = when (verb) {
                ACTION_READ -> "Mark Read"
                ACTION_ARCHIVE -> "Archive"
                ACTION_SNOOZE_1H -> "Snooze 1h"
                ACTION_MUTE_4H -> "Mute 4h"
                ACTION_MARK_ALL_READ -> "Mark All Read"
                ACTION_ARCHIVE_ALL -> "Archive All"
                else -> continue
            }
            val actionUri = Uri.parse(
                "hermesinbox://action/$verb/${Uri.encode(serverId)}/${payload.item ?: payload.id}"
            )
            val intent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = "io.github.jcrabapple.hermesinbox.SHADE_ACTION"
                data = actionUri
                putExtra(EXTRA_ACTION, verb)
                putExtra(EXTRA_SERVER_ID, serverId)
                payload.item?.let { putExtra(EXTRA_ITEM_ID, it) }
                payload.job?.let {
                    putExtra(EXTRA_PROFILE, it.p)
                    putExtra(EXTRA_JOB_ID, it.id)
                }
                putExtra(EXTRA_EVENT_ID, payload.id)
                putExtra(EXTRA_MEMBER_ITEM_IDS, payload.memberItemIds.toLongArray())
                putExtra(EXTRA_NOTIF_TAG, notifTag)
                putExtra(EXTRA_NOTIF_ID, notifId)
            }
            val pi = PendingIntent.getBroadcast(
                context,
                (notifId * 7) + idx,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, label, pi)
        }

        // Inline API 33+ POST_NOTIFICATIONS check at call site + catch SecurityException on mid-flight revoke.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                NotificationManagerCompat.from(context).notify(notifTag, notifId, builder.build())
            } catch (_: SecurityException) {
                // Permission revoked mid-flight; degrade safely without crash.
            }
        }
    }
}
