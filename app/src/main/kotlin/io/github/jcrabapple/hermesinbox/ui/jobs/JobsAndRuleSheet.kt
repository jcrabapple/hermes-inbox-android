package io.github.jcrabapple.hermesinbox.ui.jobs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jcrabapple.hermesinbox.database.entity.JobEntity
import io.github.jcrabapple.hermesinbox.network.model.InboxJson
import io.github.jcrabapple.hermesinbox.ui.theme.LocalHermesColors
import io.github.jcrabapple.hermesinbox.ui.theme.TabularMonoStyle
import java.util.Calendar
import java.util.Locale
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

enum class JobsFilter(val label: String) {
    ALL("All"),
    EXPLICIT("Explicit"),
    SILENT("Silent"),
    BROKEN("Broken/Paused"),
    REVIEW("Needs Review"),
}

@Composable
fun JobsHubScreen(
    jobs: List<JobEntity>,
    initialFilter: JobsFilter = JobsFilter.ALL,
    onEditJobRule: (JobEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val hPad = if (screenWidth < 360) 12.dp else 16.dp
    var filter by remember(initialFilter) { mutableStateOf(initialFilter) }
    val clipboard = LocalClipboardManager.current

    val filtered = remember(jobs, filter) {
        when (filter) {
            JobsFilter.ALL -> jobs
            JobsFilter.EXPLICIT -> jobs.filter { it.jobClass == "explicit" }
            JobsFilter.SILENT -> jobs.filter { it.jobClass == "silent" }
            JobsFilter.BROKEN -> jobs.filter { it.failureStreak >= 2 || it.state == "paused" || it.lastDeliveryError != null }
            JobsFilter.REVIEW -> jobs.filter { it.classConfidence != "high" && it.classSource == "auto" }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = hPad, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            JobsFilter.entries.forEach { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    label = { Text(f.label, maxLines = 1, softWrap = false) },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (filtered.isEmpty()) {
                item {
                    Text(
                        text = "No jobs match ${filter.label}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            } else {
                items(filtered, key = { "${it.profile}:${it.id}" }) { job ->
                    JobCard(
                        job = job,
                        onTuneRule = { onEditJobRule(job) },
                        onCopyCommand = {
                            val cmd = if (job.state == "paused") "hermes cron resume ${job.id}" else "hermes cron pause ${job.id}"
                            clipboard.setText(AnnotatedString(cmd))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun JobCard(
    job: JobEntity,
    onTuneRule: () -> Unit,
    onCopyCommand: () -> Unit,
) {
    val ext = LocalHermesColors.current
    val externalTargets = remember(job.alsoDeliversToJson) {
        runCatching { InboxJson.decodeFromString(ListSerializer(String.serializer()), job.alsoDeliversToJson) }
            .getOrDefault(emptyList())
    }
    val nowSec = System.currentTimeMillis() / 1000.0
    val isMuted = job.muteUntil != null && job.muteUntil!! > nowSec

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            1.dp,
            if (job.failureStreak >= 2 || job.lastDeliveryError != null) ext.error else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = job.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(job.schedule ?: "unscheduled")
                            if (job.profile != "default") append(" · ${job.profile}")
                            append(" · ${job.runs} runs")
                            if (job.cost30dUsd > 0.0) {
                                append(String.format(Locale.US, " · $%.3f/30d", job.cost30dUsd))
                            }
                        },
                        style = TabularMonoStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = onTuneRule,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        text = if (isMuted) "Muted" else job.mode.replace('_', ' '),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            // External routing, coverage gap, streak & herald hints
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Class: ${job.jobClass} (${job.classReason.replace('_', ' ')})" +
                        if (job.failureStreak >= 2) " · Streak ${job.failureStreak}" else "",
                    style = TabularMonoStyle,
                    color = if (job.failureStreak >= 2) ext.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (externalTargets.isNotEmpty()) {
                    val prettyTargets = externalTargets.map { if (it == "hermes_inbox") "Hermes Inbox" else it }
                    Text(
                        text = "Delivers to: ${prettyTargets.joinToString(", ")}" +
                            if (job.deliversToInbox) " + Hermes Core Inbox" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (job.alsoPushedByHerald) {
                    Text(
                        text = "Also pushed by Herald",
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.warn,
                    )
                }
                if (job.coverageGap) {
                    Text(
                        text = "Failures reach nobody externally — Android alerts cover failures",
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.warn,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onTuneRule, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Edit Rule")
                }
                TextButton(onClick = onCopyCommand, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Copy CLI cmd")
                }
            }
        }
    }
}

private fun secondsUntilNext0800(): Double {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 8)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (!after(now)) add(Calendar.DAY_OF_YEAR, 1)
    }
    return ((target.timeInMillis - now.timeInMillis) / 1000.0).coerceAtLeast(300.0)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobRuleBottomSheet(
    job: JobEntity,
    onDismiss: () -> Unit,
    onSave: (JsonObject) -> Unit,
) {
    var jobClass by remember(job.id) { mutableStateOf(job.jobClass) }
    var selectedMode by remember(job.id) { mutableStateOf(job.mode) }
    var alwaysPushFailures by remember(job.id) { mutableStateOf(job.alwaysPushFailures ?: true) }
    var collapseRepeats by remember(job.id) { mutableStateOf(job.collapseRepeatAlerts) }
    var excludeNoise by remember(job.id) { mutableStateOf(job.excludeNoise) }

    val modes: List<Triple<String, String, String>> = if (jobClass == "silent") {
        listOf(
            Triple("quiet", "Stay Quiet", "Log in Activity only. Suppresses all pushes including scheduler alerts."),
            Triple("failures", "Notify on Failure", "OK runs stay calm in Activity. Failures, overdue, and attention escalate to Inbox & push."),
            Triple("all", "All Activity", "Surface runs in Inbox and notify per schedule."),
        )
    } else {
        listOf(
            Triple("immediate", "Immediate", "Push and mark unread in Inbox as soon as the run finishes."),
            Triple("digest", "Digest", "Hold routine OK results for your next scheduled digest slot."),
            Triple("failures", "Failures Only", "Log OK runs in Activity; push only on failure or attention."),
            Triple("inbox_only", "Inbox Only", "Unread in Inbox with zero phone notifications."),
            Triple("quiet", "Mute", "Log to Activity with no badge and no push."),
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(job.name, style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Controls Hermes Inbox only — does not change Matrix/Slack delivery.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Full-width >=56dp selectable radio cards (UI-02)
            modes.forEach { (id, title, subtitle) ->
                val selected = selectedMode == id
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable { selectedMode = id },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = { selectedMode = id })
                        Column(modifier = Modifier.padding(start = 8.dp)) {
                            Text(title, style = MaterialTheme.typography.titleSmall)
                            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            if (jobClass == "silent" && selectedMode == "all") {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { excludeNoise = !excludeNoise },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = excludeNoise, onCheckedChange = { excludeNoise = it })
                    Text("Exclude skipped & unchanged runs", style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (jobClass == "explicit" && (selectedMode == "digest" || selectedMode == "inbox_only")) {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Always push immediately on failure", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = alwaysPushFailures, onCheckedChange = { alwaysPushFailures = it })
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Collapse repeat identical alerts", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = collapseRepeats, onCheckedChange = { collapseRepeats = it })
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Quick Temporary Job Mute (strictly separate from Item Snooze)
            Text("Temporary Job Mute", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onSave(buildJsonObject { put("mute_for", JsonPrimitive(14400)) }) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Mute 4h") }
                OutlinedButton(
                    onClick = { onSave(buildJsonObject { put("mute_for", JsonPrimitive(secondsUntilNext0800())) }) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Until 8:00 AM") }
                OutlinedButton(
                    onClick = { onSave(buildJsonObject { put("mute_for", JsonPrimitive(7 * 86400)) }) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Mute 7d") }
                if (job.muteUntil != null && job.muteUntil!! > System.currentTimeMillis() / 1000.0) {
                    TextButton(
                        onClick = { onSave(buildJsonObject { put("mute_for", JsonPrimitive(0)) }) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Unmute") }
                }
            }

            // Class Override switcher
            TextButton(
                onClick = {
                    val nextClass = if (jobClass == "silent") "explicit" else "silent"
                    jobClass = nextClass
                    selectedMode = if (nextClass == "silent") "failures" else "immediate"
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    if (jobClass == "silent") "Promote to Explicit Job" else "Demote to Silent Background"
                )
            }

            Button(
                onClick = {
                    onSave(
                        buildJsonObject {
                            put("class_override", JsonPrimitive(jobClass))
                            put("mode", JsonPrimitive(selectedMode))
                            put("collapse_repeat_alerts", JsonPrimitive(collapseRepeats))
                            put("exclude_noise", JsonPrimitive(excludeNoise))
                            if (selectedMode == "digest" || selectedMode == "inbox_only") {
                                put("always_push_failures", JsonPrimitive(alwaysPushFailures))
                            }
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Text("Save Rule")
            }
        }
    }
}
