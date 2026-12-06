package io.github.jcrabapple.hermesinbox.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

/**
 * 5 canonical D11 Android Notification Channels shared between server `ch` and Android OS.
 */
object NotificationChannels {
    const val ALERTS_FAILURES = "alerts_failures"
    const val CRON_RESULTS = "cron_results"
    const val DIGESTS = "digests"
    const val ARTIFACTS_FILES = "artifacts_files"
    const val SYNC_HEALTH = "sync_health"

    data class Spec(
        val id: String,
        val name: String,
        val description: String,
        val importance: Int,
    )

    val ALL: List<Spec> = listOf(
        Spec(
            id = ALERTS_FAILURES,
            name = "Alerts & Failures",
            description = "Failed cron runs, overdue jobs, delivery errors, lost delegations, and urgent notes",
            importance = NotificationManager.IMPORTANCE_HIGH,
        ),
        Spec(
            id = CRON_RESULTS,
            name = "Cron Results",
            description = "Explicit scheduled job results, snooze returns, and kanban updates",
            importance = NotificationManager.IMPORTANCE_DEFAULT,
        ),
        Spec(
            id = DIGESTS,
            name = "Scheduled Digests",
            description = "Scheduled digest bundles and Quiet Hours wake-up summaries",
            importance = NotificationManager.IMPORTANCE_DEFAULT,
        ),
        Spec(
            id = ARTIFACTS_FILES,
            name = "Files & Artifacts",
            description = "Shared chat MEDIA files and kanban deliverables",
            importance = NotificationManager.IMPORTANCE_LOW,
        ),
        Spec(
            id = SYNC_HEALTH,
            name = "Source & Sync Health",
            description = "Unreadable Hermes stores and background sync health warnings",
            importance = NotificationManager.IMPORTANCE_MIN,
        ),
    )

    fun registerAll(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        for (spec in ALL) {
            val ch = NotificationChannel(spec.id, spec.name, spec.importance).apply {
                description = spec.description
            }
            nm.createNotificationChannel(ch)
        }
    }

    fun normalizeChannelId(raw: String?): String =
        ALL.firstOrNull { it.id == raw }?.id ?: CRON_RESULTS

    /**
     * Inspect OS notification settings on ON_RESUME to detect user-muted channels.
     */
    fun detectBlockedChannels(context: Context): List<Spec> {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return emptyList()
        if (!nm.areNotificationsEnabled()) return ALL
        return ALL.filter { spec ->
            val ch = nm.getNotificationChannel(spec.id)
            ch != null && ch.importance == NotificationManager.IMPORTANCE_NONE
        }
    }

    fun channelSettingsIntent(context: Context, channelId: String): Intent =
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        }

    fun appNotificationSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
}
