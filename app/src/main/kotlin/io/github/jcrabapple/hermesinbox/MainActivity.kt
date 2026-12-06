package io.github.jcrabapple.hermesinbox

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import io.github.jcrabapple.hermesinbox.database.entity.JobEntity
import io.github.jcrabapple.hermesinbox.network.model.UsageResponse
import io.github.jcrabapple.hermesinbox.push.NotificationChannels
import io.github.jcrabapple.hermesinbox.push.UnifiedPushTransport
import io.github.jcrabapple.hermesinbox.ui.feed.ActivityScreen
import io.github.jcrabapple.hermesinbox.ui.feed.DigestsFilter
import io.github.jcrabapple.hermesinbox.ui.feed.DigestsScreen
import io.github.jcrabapple.hermesinbox.ui.feed.InboxFilter
import io.github.jcrabapple.hermesinbox.ui.feed.InboxScreen
import io.github.jcrabapple.hermesinbox.ui.feed.SearchOverlay
import io.github.jcrabapple.hermesinbox.ui.feed.UsageOverlay
import io.github.jcrabapple.hermesinbox.ui.jobs.JobRuleBottomSheet
import io.github.jcrabapple.hermesinbox.ui.jobs.JobsFilter
import io.github.jcrabapple.hermesinbox.ui.jobs.JobsHubScreen
import io.github.jcrabapple.hermesinbox.ui.pairing.PairingScreen
import io.github.jcrabapple.hermesinbox.ui.pairing.parsePairingUri
import io.github.jcrabapple.hermesinbox.ui.reader.ItemReaderScreen
import io.github.jcrabapple.hermesinbox.ui.rules.RulesScreen
import io.github.jcrabapple.hermesinbox.ui.theme.HermesInboxTheme
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

enum class TopTab(val label: String) {
    INBOX("Inbox"),
    DIGESTS("Digests"),
    ACTIVITY("Activity"),
    JOBS("Jobs"),
    RULES("Rules"),
}

sealed class DeepLinkTarget {
    data class OpenItem(val itemId: Long) : DeepLinkTarget()
    data class OpenJob(val profile: String, val jobId: String) : DeepLinkTarget()
    data class OpenPair(val url: String, val code: String) : DeepLinkTarget()
    data object OpenInbox : DeepLinkTarget()
    data object OpenDigests : DeepLinkTarget()
}

fun parseDeepLink(uri: Uri?): DeepLinkTarget? {
    if (uri == null || !uri.scheme.equals("hermesinbox", ignoreCase = true)) return null
    val segs = uri.pathSegments.orEmpty()
    return when (uri.host?.lowercase()) {
        "item" -> segs.firstOrNull()?.toLongOrNull()?.let { DeepLinkTarget.OpenItem(it) }
        "job" -> if (segs.size >= 2) DeepLinkTarget.OpenJob(segs[0], segs[1]) else null
        "pair" -> {
            val (u, c) = parsePairingUri(uri.toString())
            DeepLinkTarget.OpenPair(u.orEmpty(), c.orEmpty())
        }
        "digest", "digests", "delivery", "deliveries" -> DeepLinkTarget.OpenDigests
        "inbox" -> DeepLinkTarget.OpenInbox
        else -> null
    }
}

class MainActivity : ComponentActivity() {
    private val pendingDeepLink = mutableStateOf<DeepLinkTarget?>(null)
    private val blockedChannels = mutableStateOf<List<NotificationChannels.Spec>>(emptyList())
    private val installedDistributors = mutableStateOf<List<String>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingDeepLink.value = parseDeepLink(intent?.data)

        setContent {
            HermesInboxTheme {
                HermesInboxApp(
                    app = application as InboxApplication,
                    deepLink = pendingDeepLink.value,
                    onConsumeDeepLink = { pendingDeepLink.value = null },
                    blockedChannels = blockedChannels.value,
                    installedDistributors = installedDistributors.value,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink.value = parseDeepLink(intent.data)
    }

    override fun onResume() {
        super.onResume()
        // Refresh OS channel override detection & UnifiedPush distributor list without app restart.
        blockedChannels.value = NotificationChannels.detectBlockedChannels(this)
        installedDistributors.value = UnifiedPushTransport.findInstalledDistributors(this)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HermesInboxApp(
    app: InboxApplication,
    deepLink: DeepLinkTarget?,
    onConsumeDeepLink: () -> Unit,
    blockedChannels: List<NotificationChannels.Spec>,
    installedDistributors: List<String>,
) {
    val container = app.container
    val db = container.database
    val sync = container.syncCoordinator
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val activeServer by db.serverDao().observeActive().collectAsState(initial = null)
    val syncHealth by sync.health.collectAsState()

    var pairLoading by remember { mutableStateOf(false) }
    var pairError by remember { mutableStateOf<String?>(null) }
    var pairInitUrl by remember { mutableStateOf("") }
    var pairInitCode by remember { mutableStateOf("") }

    var currentTab by remember { mutableStateOf(TopTab.INBOX) }
    var inboxFilter by remember { mutableStateOf(InboxFilter.ALL) }
    var digestsFilter by remember { mutableStateOf(DigestsFilter.ALL) }
    var jobsFilter by remember { mutableStateOf(JobsFilter.ALL) }
    var openItemId by remember { mutableStateOf<Long?>(null) }
    var editingRuleJob by remember { mutableStateOf<JobEntity?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf(emptyList<io.github.jcrabapple.hermesinbox.database.entity.ItemEntity>()) }
    var showUsage by remember { mutableStateOf(false) }
    var usageData by remember { mutableStateOf<UsageResponse?>(null) }
    var matrixPromptDismissed by remember { mutableStateOf(false) }
    var confirmMarkAllRead by remember { mutableStateOf(false) }

    var hasNotifPerm by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasNotifPerm = granted
        scope.launch {
            sync.reportDeviceSettings(mapOf("push_enabled" to JsonPrimitive(granted)))
        }
    }

    LaunchedEffect(deepLink) {
        when (deepLink) {
            is DeepLinkTarget.OpenItem -> {
                openItemId = deepLink.itemId
                onConsumeDeepLink()
            }
            is DeepLinkTarget.OpenJob -> {
                currentTab = TopTab.JOBS
                editingRuleJob = db.jobsDao().getById(deepLink.profile, deepLink.jobId)
                onConsumeDeepLink()
            }
            is DeepLinkTarget.OpenPair -> {
                pairInitUrl = deepLink.url
                pairInitCode = deepLink.code
                onConsumeDeepLink()
            }
            DeepLinkTarget.OpenInbox -> {
                currentTab = TopTab.INBOX
                openItemId = null
                onConsumeDeepLink()
            }
            DeepLinkTarget.OpenDigests -> {
                currentTab = TopTab.DIGESTS
                openItemId = null
                onConsumeDeepLink()
            }
            null -> Unit
        }
    }

    if (activeServer == null) {
        PairingScreen(
            initialUrl = pairInitUrl,
            initialCode = pairInitCode,
            isLoading = pairLoading,
            errorMessage = pairError,
            onPair = { url, code, name, allowLan, cfId, cfSecret ->
                scope.launch {
                    pairLoading = true
                    pairError = null
                    val res = sync.pairServer(url, code, name, allowLan, cfId, cfSecret)
                    pairLoading = false
                    res.onFailure { pairError = it.message ?: "Pairing failed" }
                }
            },
        )
        return
    }

    val nowEpoch = remember(syncHealth.lastSyncMs) { System.currentTimeMillis() / 1000.0 }
    val resultsItems by db.itemsDao().observeResults(nowEpoch).collectAsState(initial = emptyList())
    val allDeliveries by db.itemsDao().observeDeliveries(nowEpoch).collectAsState(initial = emptyList())
    val digestDeliveries by db.itemsDao().observeDeliveriesByCategory("digest", nowEpoch).collectAsState(initial = emptyList())
    val reportDeliveries by db.itemsDao().observeDeliveriesByCategory("report", nowEpoch).collectAsState(initial = emptyList())
    val briefingDeliveries by db.itemsDao().observeDeliveriesByCategory("briefing", nowEpoch).collectAsState(initial = emptyList())
    val starredDeliveries by db.itemsDao().observeStarredDeliveries(nowEpoch).collectAsState(initial = emptyList())
    val archivedDeliveries by db.itemsDao().observeArchivedDeliveries().collectAsState(initial = emptyList())
    val kanbanItems by db.itemsDao().observeKanban(nowEpoch).collectAsState(initial = emptyList())
    val attentionItems by db.itemsDao().observeAttention(nowEpoch).collectAsState(initial = emptyList())
    val fileItems by db.itemsDao().observeFiles(nowEpoch).collectAsState(initial = emptyList())
    val starredItems by db.itemsDao().observeStarred(nowEpoch).collectAsState(initial = emptyList())
    val snoozedItems by db.itemsDao().observeSnoozed(nowEpoch).collectAsState(initial = emptyList())
    val archivedItems by db.itemsDao().observeArchived().collectAsState(initial = emptyList())
    val activityItems by db.itemsDao().observeActivity(nowEpoch).collectAsState(initial = emptyList())
    val unreadResultsCount by db.itemsDao().observeResultsUnreadCount(nowEpoch).collectAsState(initial = 0)
    val unreadDeliveriesCount by db.itemsDao().observeDeliveriesUnreadCount(nowEpoch).collectAsState(initial = 0)
    val kanbanUnreadCount by db.itemsDao().observeKanbanUnreadCount(nowEpoch).collectAsState(initial = 0)
    val attentionUnreadCount by db.itemsDao().observeAttentionUnreadCount(nowEpoch).collectAsState(initial = 0)
    val jobs by db.jobsDao().observeAll().collectAsState(initial = emptyList())
    val brokenJobsCount by db.jobsDao().observeBrokenCount().collectAsState(initial = 0)
    val schedules by db.rulesDao().observeSchedules().collectAsState(initial = emptyList())
    val deliveryLog by db.rulesDao().observeEvents().collectAsState(initial = emptyList())

    val visibleInboxItems = when (inboxFilter) {
        InboxFilter.ALL -> resultsItems
        InboxFilter.ATTENTION -> attentionItems
        InboxFilter.KANBAN -> kanbanItems
        InboxFilter.FILES -> fileItems
        InboxFilter.STARRED -> starredItems
        InboxFilter.SNOOZED -> snoozedItems
        InboxFilter.ARCHIVE -> archivedItems
    }
    val visibleDigestItems = when (digestsFilter) {
        DigestsFilter.ALL -> allDeliveries
        DigestsFilter.DIGEST -> digestDeliveries
        DigestsFilter.REPORT -> reportDeliveries
        DigestsFilter.BRIEFING -> briefingDeliveries
        DigestsFilter.STARRED -> starredDeliveries
        DigestsFilter.ARCHIVE -> archivedDeliveries
    }

    val matrixImmediateJobs = remember(jobs, matrixPromptDismissed) {
        if (matrixPromptDismissed) emptyList()
        else jobs.filter {
            it.mode == "immediate" && it.modeSource == "default" &&
                (it.alsoDeliversToJson.contains("matrix") || it.alsoDeliversToJson.contains("slack"))
        }
    }
    val needsReviewJobs = remember(jobs) {
        jobs.filter { it.classConfidence != "high" && it.classSource == "auto" }
    }

    // Item Reader full-screen surface (with clean Back return to Inbox/Activity)
    val activeItemId = openItemId
    if (activeItemId != null) {
        BackHandler(enabled = editingRuleJob == null) {
            openItemId = null
        }
        val item by db.itemsDao().observeById(activeItemId).collectAsState(initial = null)
        val prov by db.rulesDao().observeLatestEventForItem(activeItemId).collectAsState(initial = null)
        val itemJob = remember(item, jobs) {
            item?.let { itRow -> jobs.firstOrNull { it.profile == itRow.profile && it.id == itRow.groupKey } }
        }
        LaunchedEffect(activeItemId) {
            sync.fetchItemDetail(activeItemId)
            sync.queueItemMutation(activeItemId, read = true)
        }
        ItemReaderScreen(
            item = item,
            provenance = prov,
            jobModeLabel = itemJob?.mode?.replace('_', ' '),
            onBack = { openItemId = null },
            onStar = { item?.let { scope.launch { sync.queueItemMutation(it.id, starred = !it.starred) } } },
            onSnooze1h = {
                item?.let {
                    scope.launch {
                        sync.queueItemMutation(it.id, snoozedUntil = (System.currentTimeMillis() / 1000.0) + 3600.0)
                        openItemId = null
                    }
                }
            },
            onArchive = {
                item?.let {
                    scope.launch {
                        sync.queueItemMutation(it.id, archived = !it.archived)
                        openItemId = null
                    }
                }
            },
            onMarkUnread = { item?.let { scope.launch { sync.queueItemMutation(it.id, read = false) } } },
            onMuteJob4h = {
                itemJob?.let { j ->
                    scope.launch {
                        sync.updateJobRule(j.profile, j.id, buildJsonObject { put("mute_for", JsonPrimitive(14400)) })
                    }
                }
            },
            onOpenRuleSheet = { itemJob?.let { editingRuleJob = it } },
            onOpenUrl = { safeUrl ->
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl))) }
            },
        )
        editingRuleJob?.let { targetJob ->
            JobRuleBottomSheet(
                job = targetJob,
                onDismiss = { editingRuleJob = null },
                onSave = { fields ->
                    scope.launch {
                        sync.updateJobRule(targetJob.profile, targetJob.id, fields)
                        editingRuleJob = null
                    }
                },
            )
        }
        return
    }

    if (showSearch) {
        BackHandler { showSearch = false }
        SearchOverlay(
            query = searchQuery,
            results = searchResults,
            onQueryChange = { q ->
                searchQuery = q
                scope.launch {
                    val cleaned = q.trim().replace(Regex("[^\\w\\s.-]"), "")
                    searchResults = if (cleaned.isBlank()) emptyList() else runCatching {
                        db.itemsDao().searchFts("$cleaned*")
                    }.getOrDefault(emptyList())
                }
            },
            onSelectItem = { id ->
                showSearch = false
                openItemId = id
            },
            onClose = { showSearch = false },
        )
        return
    }

    if (showUsage) {
        BackHandler { showUsage = false }
        LaunchedEffect(Unit) { usageData = sync.fetchUsage(30) }
        UsageOverlay(usage = usageData, onClose = { showUsage = false })
        return
    }

    val isTablet = LocalConfiguration.current.screenWidthDp >= 600
    val visibleUnreadIds = when (currentTab) {
        TopTab.INBOX -> visibleInboxItems.filter { !it.read }.map { it.id }
        TopTab.DIGESTS -> visibleDigestItems.filter { !it.read }.map { it.id }
        TopTab.ACTIVITY -> activityItems.filter { !it.read }.map { it.id }
        else -> emptyList()
    }
    val markAllScopeLabel = when (currentTab) {
        TopTab.INBOX -> if (inboxFilter == InboxFilter.ALL) "Inbox" else inboxFilter.label
        TopTab.DIGESTS -> if (digestsFilter == DigestsFilter.ALL) "Digests" else digestsFilter.label
        TopTab.ACTIVITY -> "Activity"
        else -> ""
    }

    BackHandler(enabled = currentTab != TopTab.INBOX && editingRuleJob == null && !confirmMarkAllRead) {
        currentTab = TopTab.INBOX
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (currentTab) {
                            TopTab.INBOX -> if (unreadResultsCount > 0) "Inbox ($unreadResultsCount)" else "Inbox"
                            TopTab.DIGESTS -> if (unreadDeliveriesCount > 0) "Digests ($unreadDeliveriesCount)" else "Digests"
                            TopTab.ACTIVITY -> "Activity"
                            TopTab.JOBS -> "Jobs (${jobs.size})"
                            TopTab.RULES -> "Rules"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    if (visibleUnreadIds.isNotEmpty()) {
                        IconButton(
                            onClick = { confirmMarkAllRead = true },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(Icons.Default.DoneAll, contentDescription = "Mark all read")
                        }
                    }
                    IconButton(onClick = { showSearch = true }, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.Default.Search, contentDescription = "Search")
                    }
                    IconButton(onClick = { showUsage = true }, modifier = Modifier.minimumInteractiveComponentSize()) {
                        Icon(Icons.Default.BarChart, contentDescription = "Usage and cost")
                    }
                },
            )
        },
        bottomBar = {
            if (!isTablet) {
                NavigationBar {
                    TopTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { TabIcon(tab, unreadResultsCount, unreadDeliveriesCount, brokenJobsCount) },
                            label = { Text(tab.label, maxLines = 1, softWrap = false) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (isTablet) {
                NavigationRail {
                    TopTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = { TabIcon(tab, unreadResultsCount, unreadDeliveriesCount, brokenJobsCount) },
                            label = { Text(tab.label, maxLines = 1, softWrap = false) },
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                when (currentTab) {
                    TopTab.INBOX -> InboxScreen(
                        items = visibleInboxItems,
                        activeFilter = inboxFilter,
                        onSelectFilter = { inboxFilter = it },
                        attentionCount = attentionUnreadCount,
                        kanbanUnreadCount = kanbanUnreadCount,
                        matrixImmediateJobs = matrixImmediateJobs,
                        needsReviewJobs = needsReviewJobs,
                        onSwitchMatrixToFailures = {
                            scope.launch {
                                matrixImmediateJobs.forEach { j ->
                                    sync.updateJobRule(j.profile, j.id, buildJsonObject { put("mode", JsonPrimitive("failures")) })
                                }
                                matrixPromptDismissed = true
                            }
                        },
                        onOpenJobsReview = {
                            jobsFilter = JobsFilter.REVIEW
                            currentTab = TopTab.JOBS
                        },
                        onDismissMatrixPrompt = { matrixPromptDismissed = true },
                        onOpenItem = { openItemId = it },
                        onToggleRead = { itRow ->
                            scope.launch { sync.queueItemMutation(itRow.id, read = !itRow.read) }
                        },
                        onArchiveItem = { itRow ->
                            scope.launch { sync.queueItemMutation(itRow.id, archived = true) }
                        },
                    )
                    TopTab.DIGESTS -> DigestsScreen(
                        items = visibleDigestItems,
                        activeFilter = digestsFilter,
                        onSelectFilter = { digestsFilter = it },
                        onOpenItem = { openItemId = it },
                        onToggleRead = { itRow ->
                            scope.launch { sync.queueItemMutation(itRow.id, read = !itRow.read) }
                        },
                        onArchiveItem = { itRow ->
                            scope.launch { sync.queueItemMutation(itRow.id, archived = true) }
                        },
                    )
                    TopTab.ACTIVITY -> ActivityScreen(
                        items = activityItems,
                        onOpenItem = { openItemId = it },
                    )
                    TopTab.JOBS -> JobsHubScreen(
                        jobs = jobs,
                        initialFilter = jobsFilter,
                        onEditJobRule = { editingRuleJob = it },
                    )
                    TopTab.RULES -> RulesScreen(
                        rules = syncHealth.rulesSnapshot,
                        schedules = schedules,
                        deliveryLog = deliveryLog,
                        syncHealth = syncHealth,
                        blockedChannels = blockedChannels,
                        distributors = installedDistributors,
                        pushRegistered = container.pushKeyManager.getRegisteredEndpoint() != null,
                        needsNotificationPermission = !hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                        onMuteAll = { secs -> scope.launch { sync.muteAll(secs) } },
                        onSetBreakthrough = { qb ->
                            scope.launch {
                                sync.updateGlobalRules(buildJsonObject { put("quiet_breakthrough", JsonPrimitive(qb)) })
                            }
                        },
                        onToggleHardDnd = { enable ->
                            scope.launch {
                                val until = if (enable) (System.currentTimeMillis() / 1000.0) + 14400.0 else null
                                sync.setDnd(until, hard = enable)
                            }
                        },
                        onDeliverDigestNow = { scope.launch { sync.flushDigestNow() } },
                        onRequestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onRegisterDistributor = { pkg -> UnifiedPushTransport.registerDistributor(context, pkg) },
                        onOpenChannelSettings = { chId ->
                            runCatching { context.startActivity(NotificationChannels.channelSettingsIntent(context, chId)) }
                        },
                        onDisablePush = { scope.launch { sync.disablePushOnThisDevice() } },
                        onUnpair = { scope.launch { sync.unpairCurrentServer() } },
                    )
                }
            }
        }
    }

    if (confirmMarkAllRead && visibleUnreadIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { confirmMarkAllRead = false },
            title = { Text("Mark all read?") },
            text = {
                Text("Mark ${visibleUnreadIds.size} unread item${if (visibleUnreadIds.size == 1) "" else "s"} in $markAllScopeLabel as read?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val ids = visibleUnreadIds
                        confirmMarkAllRead = false
                        scope.launch { sync.queueBulkMarkRead(ids) }
                    },
                ) {
                    Text("Mark All Read")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmMarkAllRead = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    editingRuleJob?.let { targetJob ->
        JobRuleBottomSheet(
            job = targetJob,
            onDismiss = { editingRuleJob = null },
            onSave = { fields ->
                scope.launch {
                    sync.updateJobRule(targetJob.profile, targetJob.id, fields)
                    editingRuleJob = null
                }
            },
        )
    }
}

@Composable
private fun TabIcon(tab: TopTab, unreadInbox: Int, unreadDigests: Int, brokenJobs: Int) {
    when (tab) {
        TopTab.INBOX -> BadgedBox(badge = { if (unreadInbox > 0) Badge { Text(unreadInbox.toString()) } }) {
            Icon(Icons.Default.Inbox, contentDescription = "Inbox")
        }
        TopTab.DIGESTS -> BadgedBox(badge = { if (unreadDigests > 0) Badge { Text(unreadDigests.toString()) } }) {
            Icon(Icons.AutoMirrored.Filled.Article, contentDescription = "Digests")
        }
        TopTab.ACTIVITY -> Icon(Icons.Default.ListAlt, contentDescription = "Activity")
        TopTab.JOBS -> BadgedBox(badge = { if (brokenJobs > 0) Badge() }) {
            Icon(Icons.Default.Schedule, contentDescription = "Jobs")
        }
        TopTab.RULES -> Icon(Icons.Default.Tune, contentDescription = "Rules")
    }
}
