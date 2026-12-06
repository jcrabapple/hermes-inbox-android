package io.github.jcrabapple.hermesinbox.ui.feed

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jcrabapple.hermesinbox.database.entity.ItemEntity
import io.github.jcrabapple.hermesinbox.database.entity.JobEntity
import io.github.jcrabapple.hermesinbox.network.model.UsageResponse
import io.github.jcrabapple.hermesinbox.ui.theme.LocalHermesColors
import io.github.jcrabapple.hermesinbox.ui.theme.TabularMonoStyle
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class InboxFilter(val label: String) {
    ALL("All"),
    ATTENTION("Attention"),
    KANBAN("Kanban"),
    FILES("Files"),
    STARRED("Starred"),
    SNOOZED("Snoozed"),
    ARCHIVE("Archive"),
}

enum class DigestsFilter(val label: String) {
    ALL("All"),
    DIGEST("Digests"),
    REPORT("Reports"),
    BRIEFING("Briefings"),
    STARRED("Starred"),
    ARCHIVE("Archive"),
}

private fun formatShortTime(epochSec: Double): String {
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
fun InboxScreen(
    items: List<ItemEntity>,
    activeFilter: InboxFilter,
    onSelectFilter: (InboxFilter) -> Unit,
    attentionCount: Int,
    kanbanUnreadCount: Int = 0,
    matrixImmediateJobs: List<JobEntity>,
    needsReviewJobs: List<JobEntity>,
    onSwitchMatrixToFailures: () -> Unit,
    onOpenJobsReview: () -> Unit,
    onDismissMatrixPrompt: () -> Unit,
    onOpenItem: (Long) -> Unit,
    onToggleRead: (ItemEntity) -> Unit,
    onArchiveItem: (ItemEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val hPad = if (screenWidth < 360) 12.dp else 16.dp

    Column(modifier = modifier.fillMaxSize()) {
        // Filter chip rail (48dp minimum interactive height per UI-02)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = hPad, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            InboxFilter.entries.forEach { filter ->
                val label = when {
                    filter == InboxFilter.ATTENTION && attentionCount > 0 -> "${filter.label} $attentionCount"
                    filter == InboxFilter.KANBAN && kanbanUnreadCount > 0 -> "${filter.label} $kanbanUnreadCount"
                    else -> filter.label
                }
                FilterChip(
                    selected = activeFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    label = { Text(label, maxLines = 1, softWrap = false) },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Confirmed Default #2: 1-tap "Switch Matrix jobs to Failures Only" onboarding card
            if (matrixImmediateJobs.isNotEmpty() && activeFilter == InboxFilter.ALL) {
                item(key = "onboarding-matrix") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "${matrixImmediateJobs.size} jobs already notify Matrix/Slack",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Android defaults to Immediate so nothing is missed. Switch those jobs to Failures Only here to avoid double-pings.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = onSwitchMatrixToFailures,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Switch Matrix jobs to Failures Only", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton(
                                    onClick = onDismissMatrixPrompt,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("Keep")
                                }
                            }
                        }
                    }
                }
            }

            // Onboarding Review Classification card for medium/low confidence jobs
            if (needsReviewJobs.isNotEmpty() && activeFilter == InboxFilter.ALL) {
                item(key = "onboarding-review") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Review ${needsReviewJobs.size} auto-classified jobs",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Ops-pack demoted, email side-channel, or script jobs.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(
                                onClick = onOpenJobsReview,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Review")
                            }
                        }
                    }
                }
            }

            if (items.isEmpty()) {
                item(key = "empty-inbox") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "All clear in ${activeFilter.label}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(items, key = { it.id }) { item ->
                    FeedItemRow(
                        item = item,
                        onClick = { onOpenItem(item.id) },
                        onToggleRead = { onToggleRead(item) },
                        onArchive = { onArchiveItem(item) },
                    )
                }
            }
        }
    }
}

@Composable
fun DigestsScreen(
    items: List<ItemEntity>,
    activeFilter: DigestsFilter,
    onSelectFilter: (DigestsFilter) -> Unit,
    onOpenItem: (Long) -> Unit,
    onToggleRead: (ItemEntity) -> Unit,
    onArchiveItem: (ItemEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val hPad = if (screenWidth < 360) 12.dp else 16.dp

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = hPad, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DigestsFilter.entries.forEach { filter ->
                FilterChip(
                    selected = activeFilter == filter,
                    onClick = { onSelectFilter(filter) },
                    label = { Text(filter.label, maxLines = 1, softWrap = false) },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (items.isEmpty()) {
                item(key = "empty-digests") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "No delivered reports in ${activeFilter.label}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Delivered digests and HTML/Markdown reports land here — separate from cron delivery confirmations in Inbox.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Deliver from Hermes Agent with --deliver hermes_inbox:digest, the hermes_inbox_deliver tool, or hermes-inbox deliver.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(items, key = { it.id }) { item ->
                    DigestItemCard(
                        item = item,
                        onClick = { onOpenItem(item.id) },
                        onToggleRead = { onToggleRead(item) },
                        onArchive = { onArchiveItem(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DigestItemCard(
    item: ItemEntity,
    onClick: () -> Unit,
    onToggleRead: () -> Unit,
    onArchive: () -> Unit,
) {
    val ext = LocalHermesColors.current
    val isHtml = remember(item.extraJson) {
        item.extraJson.contains("text/html", ignoreCase = true) ||
            item.extraJson.contains("image/svg+xml", ignoreCase = true)
    }
    val categoryLabel = remember(item.status) {
        when (item.status.lowercase()) {
            "digest" -> "Digest"
            "briefing" -> "Briefing"
            "alert" -> "Alert"
            "report" -> "Report"
            else -> "Delivered"
        }
    }
    val timeLabel = remember(item.ts) { formatShortTime(item.ts) }
    val borderColor = if (item.attention) ext.error else MaterialTheme.colorScheme.outlineVariant

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (item.read) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!item.read) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (item.attention) ext.error.copy(alpha = 0.16f) else MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = categoryLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.attention) ext.error else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (isHtml) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = "HTML",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = item.groupLabel.ifBlank { categoryLabel },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = timeLabel,
                    style = TabularMonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            Text(
                text = item.title.ifBlank { item.groupLabel },
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = if (item.read) FontWeight.Medium else FontWeight.SemiBold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (item.summary.isNotBlank() && item.summary != item.title) {
                Text(
                    text = item.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onToggleRead,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(if (item.read) "Mark Unread" else "Mark Read")
                }
                if (!item.archived) {
                    TextButton(
                        onClick = onArchive,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Archive")
                    }
                }
            }
        }
    }
}

@Composable
fun ActivityScreen(
    items: List<ItemEntity>,
    onOpenItem: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val hPad = if (screenWidth < 360) 12.dp else 16.dp
    var latestPerJob by remember { mutableStateOf(false) }

    val displayed = remember(items, latestPerJob) {
        if (!latestPerJob) items
        else items.distinctBy { "${it.profile}:${it.source}:${it.groupKey}" }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = hPad, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = !latestPerJob,
                onClick = { latestPerJob = false },
                label = { Text("Timeline") },
                modifier = Modifier.minimumInteractiveComponentSize(),
            )
            FilterChip(
                selected = latestPerJob,
                onClick = { latestPerJob = true },
                label = { Text("Latest per Job") },
                modifier = Modifier.minimumInteractiveComponentSize(),
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = hPad, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (displayed.isEmpty()) {
                item {
                    Text(
                        text = "No silent background activity recorded yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 32.dp),
                    )
                }
            } else {
                items(displayed, key = { it.id }) { item ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable { onOpenItem(item.id) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = item.groupLabel.ifBlank { item.source },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = formatShortTime(item.ts),
                                    style = TabularMonoStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = item.status,
                                    style = TabularMonoStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedItemRow(
    item: ItemEntity,
    onClick: () -> Unit,
    onToggleRead: () -> Unit,
    onArchive: () -> Unit,
) {
    val ext = LocalHermesColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (item.read) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (item.attention) ext.warn else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!item.read) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (item.attention) ext.error else MaterialTheme.colorScheme.primary)
                                .semantics { contentDescription = if (item.attention) "Unread alert" else "Unread item" }
                        )
                    }
                    Text(
                        text = item.groupLabel.ifBlank { item.source },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = formatShortTime(item.ts),
                    style = TabularMonoStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (item.read) FontWeight.Normal else FontWeight.SemiBold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (item.summary.isNotBlank()) {
                Text(
                    text = item.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (item.attention) {
                        Text(
                            text = item.status.uppercase(),
                            style = TabularMonoStyle,
                            color = ext.warn,
                        )
                    }
                    item.costUsd?.let { cost ->
                        Text(
                            text = String.format(Locale.US, "$%.4f", cost),
                            style = TabularMonoStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onToggleRead, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (item.read) "Unread" else "Read")
                    }
                    TextButton(onClick = onArchive, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Archive")
                    }
                }
            }
        }
    }
}

@Composable
fun SearchOverlay(
    query: String,
    results: List<ItemEntity>,
    onQueryChange: (String) -> Unit,
    onSelectItem: (Long) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                    placeholder = { Text("Search Inbox, Activity, Archive...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Default.Close, contentDescription = "Close search")
                }
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(results, key = { it.id }) { item ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onSelectItem(item.id) },
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${item.groupLabel} · ${item.lane} · ${formatShortTime(item.ts)}",
                                style = TabularMonoStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun UsageOverlay(
    usage: UsageResponse?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val barColor = MaterialTheme.colorScheme.primary
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Usage & Spend (30d)", style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onClose, modifier = Modifier.minimumInteractiveComponentSize()) {
                    Icon(Icons.Default.Close, contentDescription = "Close usage")
                }
            }

            if (usage == null) {
                Text("Loading usage statistics...", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column {
                        Text("Total Cost", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(String.format(Locale.US, "$%.4f", usage.costUsd), style = TabularMonoStyle.copy(fontSize = 18.sp))
                    }
                    Column {
                        Text("Priced Runs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${usage.pricedRuns}/${usage.runs}", style = TabularMonoStyle.copy(fontSize = 18.sp))
                    }
                }

                // Native Compose Canvas bar chart (zero third-party chart deps)
                val days = usage.byDay.takeLast(14)
                val maxCost = (days.maxOfOrNull { it.cost } ?: 0.0).coerceAtLeast(0.0001)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .semantics { contentDescription = "Daily cost chart across ${days.size} days" }
                ) {
                    if (days.isNotEmpty()) {
                        val slot = size.width / days.size
                        val barW = (slot * 0.65f).coerceAtLeast(4f)
                        days.forEachIndexed { idx, d ->
                            val frac = (d.cost / maxCost).toFloat().coerceIn(0.04f, 1f)
                            val h = size.height * frac
                            drawRect(
                                color = barColor,
                                topLeft = Offset(idx * slot + (slot - barW) / 2f, size.height - h),
                                size = Size(barW, h),
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(usage.byJob, key = { "${it.profile}:${it.groupKey}" }) { job ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                job.label.ifBlank { job.groupKey },
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                String.format(Locale.US, "%d runs · $%.4f", job.runs, job.cost),
                                style = TabularMonoStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
