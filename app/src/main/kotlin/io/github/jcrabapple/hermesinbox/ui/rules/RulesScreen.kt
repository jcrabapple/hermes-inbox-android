package io.github.jcrabapple.hermesinbox.ui.rules

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jcrabapple.hermesinbox.database.entity.NotificationEventEntity
import io.github.jcrabapple.hermesinbox.database.entity.ScheduleEntity
import io.github.jcrabapple.hermesinbox.network.model.RulesResponse
import io.github.jcrabapple.hermesinbox.push.NotificationChannels
import io.github.jcrabapple.hermesinbox.sync.SyncHealthState
import io.github.jcrabapple.hermesinbox.ui.theme.LocalHermesColors
import io.github.jcrabapple.hermesinbox.ui.theme.TabularMonoStyle
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private fun formatMinutes(m: Int): String {
    val hour24 = (m / 60) % 24
    val min = m % 60
    val amPm = if (hour24 < 12) "AM" else "PM"
    val hour12 = when (val h = hour24 % 12) {
        0 -> 12
        else -> h
    }
    return String.format(Locale.US, "%d:%02d %s", hour12, min, amPm)
}

private fun formatEventTime(epochSec: Double): String {
    if (epochSec <= 0.0) return ""
    val date = Date((epochSec * 1000.0).toLong())
    val itemCal = Calendar.getInstance().apply { time = date }
    val nowCal = Calendar.getInstance()
    val sameDay = itemCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
        itemCal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "h:mm a" else "MMM d, h:mm a"
    return SimpleDateFormat(pattern, Locale.US).format(date)
}

@Composable
fun RulesScreen(
    rules: RulesResponse?,
    schedules: List<ScheduleEntity>,
    deliveryLog: List<NotificationEventEntity>,
    syncHealth: SyncHealthState,
    blockedChannels: List<NotificationChannels.Spec>,
    distributors: List<String>,
    pushRegistered: Boolean,
    needsNotificationPermission: Boolean,
    onMuteAll: (Double?) -> Unit,
    onSetBreakthrough: (String) -> Unit,
    onToggleHardDnd: (Boolean) -> Unit,
    onDeliverDigestNow: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRegisterDistributor: (String) -> Unit,
    onOpenChannelSettings: (String) -> Unit,
    onDisablePush: () -> Unit,
    onUnpair: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val hPad = if (screenWidth < 360) 12.dp else 16.dp
    val ext = LocalHermesColors.current
    val nowSec = System.currentTimeMillis() / 1000.0
    val muteAllUntil = rules?.muteAllUntil
    val isMutedAll = muteAllUntil != null && muteAllUntil > nowSec
    val quietTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val quietSpanColor = MaterialTheme.colorScheme.primary
    val digestMarkerColor = ext.warn

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = hPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // OS Channel override warning banner (AND-03)
        if (blockedChannels.isNotEmpty()) {
            item(key = "channel-warning") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ext.warnContainer,
                    border = BorderStroke(1.dp, ext.warn),
                    modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Notification channel overridden in Android Settings",
                            style = MaterialTheme.typography.titleSmall,
                            color = ext.warn,
                        )
                        Text(
                            text = "Muted by OS: ${blockedChannels.joinToString(", ") { it.name }}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedButton(
                            onClick = { onOpenChannelSettings(blockedChannels.first().id) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Open OS Channel Settings")
                        }
                    }
                }
            }
        }

        // Global Pause All Push quick bar
        item(key = "quick-mute") {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Pause All Push", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(onClick = { onMuteAll(3600.0) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("1h")
                        }
                        OutlinedButton(onClick = { onMuteAll(14400.0) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("4h")
                        }
                        OutlinedButton(onClick = { onMuteAll(28800.0) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("8h")
                        }
                        if (isMutedAll) {
                            Button(onClick = { onMuteAll(null) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Unmute")
                            }
                        }
                    }
                }
            }
        }

        // Quiet Hours 24h bar & Critical Breakthrough
        item(key = "quiet-hours") {
            val quietList = schedules.filter { it.type == "quiet" && it.enabled }
            val digestList = schedules.filter { it.type == "digest" && it.enabled }
            val breakthrough = rules?.global?.quietBreakthrough ?: "critical"
            val hardDnd = rules?.dnd?.hard == true && (rules.dnd.until ?: 0.0) > nowSec

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Quiet Hours & 24h Schedule", style = MaterialTheme.typography.titleSmall)
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .semantics { contentDescription = "24-hour quiet hours and digest timeline" }
                    ) {
                        drawRect(color = quietTrackColor, topLeft = Offset.Zero, size = size)
                        for (q in quietList) {
                            val end = q.endMin ?: continue
                            val sx = (q.startMin / 1440f) * size.width
                            val ex = (end / 1440f) * size.width
                            if (q.startMin < end) {
                                drawRect(quietSpanColor, Offset(sx, 0f), Size(ex - sx, size.height))
                            } else {
                                drawRect(quietSpanColor, Offset(sx, 0f), Size(size.width - sx, size.height))
                                drawRect(quietSpanColor, Offset(0f, 0f), Size(ex, size.height))
                            }
                        }
                        for (d in digestList) {
                            val x = (d.startMin / 1440f) * size.width
                            drawRect(digestMarkerColor, Offset(x - 3f, 0f), Size(6f, size.height))
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("12 AM", style = TabularMonoStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("12 PM", style = TabularMonoStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("12 AM", style = TabularMonoStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    quietList.forEach { q ->
                        Text(
                            text = "${q.name}: ${formatMinutes(q.startMin)}–${formatMinutes(q.endMin ?: 0)} (${q.tz})",
                            style = TabularMonoStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    Text("Quiet Breakthrough Policy", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("critical" to "Critical", "failure" to "Any Failure", "none" to "None").forEach { (k, label) ->
                            FilterChip(
                                selected = breakthrough == k,
                                onClick = { onSetBreakthrough(k) },
                                label = { Text(label) },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Hard DND (4h, blocks even critical)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(checked = hardDnd, onCheckedChange = onToggleHardDnd)
                    }
                }
            }
        }

        // Digest Windows + Live Queue Preview + Deliver Now
        item(key = "digest-card") {
            val preview = rules?.digestPreview
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Digest Delivery", style = MaterialTheme.typography.titleSmall)
                    val digestSlots = schedules.filter { it.type == "digest" }
                    if (digestSlots.isEmpty()) {
                        Text("No digest slots configured yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text(
                            text = digestSlots.joinToString(" · ") { "${it.name} ${formatMinutes(it.startMin)}" },
                            style = TabularMonoStyle,
                        )
                    }
                    val count = preview?.count ?: 0
                    Text(
                        text = if (count > 0) "$count queued items ready for next digest" else "0 items currently held for digest",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onDeliverDigestNow,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Deliver Now")
                    }
                }
            }
        }

        // Push Health, Permission Opt-in & Revoke Paths (AND-01 / AND-04)
        item(key = "push-health") {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Push & Sync Health", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "SSE: ${if (syncHealth.sseConnected) "Connected" else "Standby"} · UnifiedPush: ${if (pushRegistered) "Registered" else "Not registered"}",
                        style = TabularMonoStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (needsNotificationPermission) {
                        Button(
                            onClick = onRequestNotificationPermission,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text("Enable Android Notifications")
                        }
                    }
                    if (distributors.isEmpty()) {
                        Text(
                            text = "No UnifiedPush distributor found. Install ntfy for Doze-safe push (WorkManager 15m sync stays active).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            distributors.forEach { pkg ->
                                OutlinedButton(
                                    onClick = { onRegisterDistributor(pkg) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Use $pkg", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onDisablePush, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Disable Push")
                        }
                        TextButton(onClick = onUnpair, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Unpair Device", color = ext.error)
                        }
                    }
                }
            }
        }

        // Delivery Audit Log ("Why did this fire / get held?")
        item(key = "audit-header") {
            Text("Delivery Log (Recent Decisions)", style = MaterialTheme.typography.titleMedium)
        }
        if (deliveryLog.isEmpty()) {
            item(key = "audit-empty") {
                Text(
                    text = "No notification decisions recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(deliveryLog.take(40), key = { it.id }) { ev ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = ev.title,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${ev.decision} · ${ev.reason} · ${ev.channel} · ${formatEventTime(ev.createdAt)}",
                            style = TabularMonoStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
