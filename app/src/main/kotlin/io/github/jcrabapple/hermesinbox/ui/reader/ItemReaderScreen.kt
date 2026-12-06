package io.github.jcrabapple.hermesinbox.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jcrabapple.hermesinbox.database.entity.ItemEntity
import io.github.jcrabapple.hermesinbox.database.entity.NotificationEventEntity
import io.github.jcrabapple.hermesinbox.network.model.DiffDto
import io.github.jcrabapple.hermesinbox.network.model.InboxJson
import io.github.jcrabapple.hermesinbox.ui.theme.LocalHermesColors
import io.github.jcrabapple.hermesinbox.ui.theme.TabularMonoStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemReaderScreen(
    item: ItemEntity?,
    provenance: NotificationEventEntity?,
    jobModeLabel: String?,
    onBack: () -> Unit,
    onStar: () -> Unit,
    onSnooze1h: () -> Unit,
    onArchive: () -> Unit,
    onMarkUnread: () -> Unit,
    onMuteJob4h: () -> Unit,
    onOpenRuleSheet: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val hPad = if (screenWidth < 360) 12.dp else 16.dp
    val dualGutter = screenWidth >= 360
    val darkTheme = isSystemInDarkTheme()
    var softWrapDiff by remember { mutableStateOf(true) }
    var showTechnical by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showRawSource by remember { mutableStateOf(false) }
    var forceLightPaper by remember { mutableStateOf(false) }

    val rawBody = item?.body.orEmpty().ifBlank { item?.summary.orEmpty() }
    val isHtmlContent = remember(item?.source, item?.extraJson) {
        (item?.source == "artifact" || item?.source == "delivery") && (
            item.extraJson.contains("text/html", ignoreCase = true) ||
                item.extraJson.contains("image/svg+xml", ignoreCase = true)
            )
    }
    val looksHtml = remember(rawBody, isHtmlContent) {
        isHtmlContent || RichContentBuilder.looksLikeHtml(rawBody)
    }
    val htmlDocument = remember(rawBody, darkTheme, forceLightPaper, isHtmlContent) {
        if (rawBody.isBlank()) ""
        else RichContentBuilder.buildDocument(
            rawBody = rawBody,
            darkTheme = darkTheme,
            forceLightPaper = forceLightPaper,
            forceHtml = isHtmlContent,
        )
    }
    val webBgArgb = if (darkTheme && !forceLightPaper) {
        MaterialTheme.colorScheme.surface.toArgb()
    } else {
        Color.White.toArgb()
    }
    val diff = remember(item?.diffJson) {
        item?.diffJson?.let { runCatching { InboxJson.decodeFromString(DiffDto.serializer(), it) }.getOrNull() }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = item?.groupLabel?.ifBlank { item.source } ?: "Item",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (item?.source == "cron" && jobModeLabel != null) {
                        TextButton(
                            onClick = onOpenRuleSheet,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Rule: $jobModeLabel", maxLines = 1, softWrap = false)
                        }
                    }
                    Box {
                        IconButton(onClick = { showMoreMenu = true }, modifier = Modifier.minimumInteractiveComponentSize()) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More actions")
                        }
                        DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                            if (darkTheme && looksHtml) {
                                DropdownMenuItem(
                                    text = { Text(if (forceLightPaper) "Use Dark Theme Canvas" else "View on Light Paper") },
                                    onClick = { showMoreMenu = false; forceLightPaper = !forceLightPaper },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(if (showRawSource) "Rendered View" else "View Raw Source") },
                                onClick = { showMoreMenu = false; showRawSource = !showRawSource },
                            )
                            DropdownMenuItem(
                                text = { Text("Mark Unread") },
                                onClick = { showMoreMenu = false; onMarkUnread() },
                            )
                            if (item?.source == "cron") {
                                DropdownMenuItem(
                                    text = { Text("Mute Job 4h") },
                                    onClick = { showMoreMenu = false; onMuteJob4h() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Tune Job Rule") },
                                    onClick = { showMoreMenu = false; onOpenRuleSheet() },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onStar, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (item?.starred == true) "Unstar" else "Star")
                    }
                    TextButton(onClick = onSnooze1h, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Snooze 1h")
                    }
                    TextButton(onClick = onArchive, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (item?.archived == true) "Unarchive" else "Archive")
                    }
                    if (item?.source == "cron") {
                        TextButton(onClick = onMuteJob4h, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Mute 4h")
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        if (item == null) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                Text("Loading item...", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = hPad, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 2-line untruncated Title
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    // 1-line Provenance strip ("Why did this fire / get held?")
                    if (provenance != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "${provenance.decision.replace('_', ' ')} · ${provenance.reason} · ${provenance.channel}",
                                style = TabularMonoStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }

                    // Diff card ABOVE body (single-gutter <360dp, dual-gutter >=360dp)
                    if (diff != null && (diff.addedN > 0 || diff.removedN > 0)) {
                        DiffSectionCard(
                            diff = diff,
                            dualGutter = dualGutter,
                            softWrap = softWrapDiff,
                            onToggleSoftWrap = { softWrapDiff = !softWrapDiff },
                        )
                    }

                    // Rich HTML / CSS / GFM Markdown renderer (zero-JS, network-blocked sandbox)
                    if (rawBody.isBlank()) {
                        Text(
                            text = "(No body content)",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (showRawSource) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            Text(
                                text = rawBody,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (darkTheme && !forceLightPaper) MaterialTheme.colorScheme.surface else Color.White,
                            border = if (forceLightPaper) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            RichHtmlWebView(
                                htmlDocument = htmlDocument,
                                backgroundColorArgb = webBgArgb,
                                onOpenUrl = onOpenUrl,
                                modifier = Modifier.fillMaxWidth().padding(if (forceLightPaper) 8.dp else 0.dp),
                            )
                        }
                    }

                    // Model & Cost summary + Collapsed Technical Details disclosure
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (item.model != null || item.costUsd != null) {
                            Text(
                                text = buildString {
                                    if (item.model != null) append("Model: ${item.model}")
                                    if (item.costUsd != null) {
                                        if (isNotEmpty()) append(" · ")
                                        append(String.format(Locale.US, "$%.4f", item.costUsd))
                                    }
                                    if (item.tokensIn != null || item.tokensOut != null) {
                                        append(" · ${item.tokensIn ?: 0} in / ${item.tokensOut ?: 0} out")
                                    }
                                },
                                style = TabularMonoStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = { showTechnical = !showTechnical },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(if (showTechnical) "Hide technical details" else "Technical details")
                        }
                        if (showTechnical) {
                            Text(
                                text = "ID: ${item.id} · Profile: ${item.profile} · Group: ${item.groupKey} · Lane: ${item.lane}",
                                style = TabularMonoStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiffSectionCard(
    diff: DiffDto,
    dualGutter: Boolean,
    softWrap: Boolean,
    onToggleSoftWrap: () -> Unit,
) {
    val ext = LocalHermesColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Changes (+${diff.addedN} / -${diff.removedN})",
                    style = TabularMonoStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TextButton(onClick = onToggleSoftWrap, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (softWrap) "No Wrap" else "Soft Wrap")
                }
            }
            val codeModifier = if (softWrap) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            Column(modifier = codeModifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                var oldLine = 1
                var newLine = 1
                for (hunk in diff.hunks) {
                    for (line in hunk.removed) {
                        val gutter = if (dualGutter) String.format(Locale.US, "%3d    ", oldLine++) else String.format(Locale.US, "%3d ", oldLine++)
                        Text(
                            text = "$gutter- $line",
                            style = TabularMonoStyle,
                            color = ext.diffRemovedText,
                            modifier = Modifier.fillMaxWidth().background(ext.diffRemovedBg).padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                    for (line in hunk.added) {
                        val gutter = if (dualGutter) String.format(Locale.US, "    %3d", newLine++) else String.format(Locale.US, "%3d ", newLine++)
                        Text(
                            text = "$gutter+ $line",
                            style = TabularMonoStyle,
                            color = ext.diffAddedText,
                            modifier = Modifier.fillMaxWidth().background(ext.diffAddedBg).padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }
}
