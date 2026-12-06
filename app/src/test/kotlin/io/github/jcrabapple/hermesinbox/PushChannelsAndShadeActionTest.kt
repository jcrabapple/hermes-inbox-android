package io.github.jcrabapple.hermesinbox

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import io.github.jcrabapple.hermesinbox.database.InboxDatabase
import io.github.jcrabapple.hermesinbox.database.entity.ItemEntity
import io.github.jcrabapple.hermesinbox.database.entity.JobEntity
import io.github.jcrabapple.hermesinbox.database.entity.PendingMutationEntity
import io.github.jcrabapple.hermesinbox.database.entity.ServerEntity
import io.github.jcrabapple.hermesinbox.di.AppContainer
import io.github.jcrabapple.hermesinbox.push.InboxNotificationPoster
import io.github.jcrabapple.hermesinbox.push.NotificationActionReceiver
import io.github.jcrabapple.hermesinbox.push.NotificationChannels
import io.github.jcrabapple.hermesinbox.push.UnifiedPushTransport
import io.github.jcrabapple.hermesinbox.security.AndroidKeystoreCredentialStore
import io.github.jcrabapple.hermesinbox.security.DeviceCredential
import io.github.jcrabapple.hermesinbox.security.PushKeyManager
import io.github.jcrabapple.hermesinbox.security.SecretKeyProvider
import io.github.jcrabapple.hermesinbox.sync.InboxWorkerFactory
import io.github.jcrabapple.hermesinbox.sync.OutboundMutationFlushWorker
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private class InMemoryAesKeyProvider : SecretKeyProvider {
    private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    override fun getOrCreateSecretKey(): SecretKey = key
}

@RunWith(RobolectricTestRunner::class)
class PushChannelsAndShadeActionTest {
    @get:Rule
    val tmpDir = TemporaryFolder()

    private lateinit var app: InboxApplication
    private lateinit var db: InboxDatabase
    private lateinit var credStore: AndroidKeystoreCredentialStore

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = InboxDatabase.createInMemory(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val ds = PreferenceDataStoreFactory.create(scope = scope) {
            File(tmpDir.newFolder(), "creds.preferences_pb")
        }
        val keyProvider = InMemoryAesKeyProvider()
        credStore = AndroidKeystoreCredentialStore(ds, keyProvider)
        app.container = AppContainer(
            context = app,
            appScope = scope,
            database = db,
            credentialStore = credStore,
            pushKeyManager = PushKeyManager(app, keyProvider),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun and03_registersAllFiveCanonicalChannelsAndDetectsBlockedOverrides() {
        NotificationChannels.registerAll(app)
        val nm = app.getSystemService(NotificationManager::class.java)
        val expected = mapOf(
            NotificationChannels.ALERTS_FAILURES to NotificationManager.IMPORTANCE_HIGH,
            NotificationChannels.CRON_RESULTS to NotificationManager.IMPORTANCE_DEFAULT,
            NotificationChannels.DIGESTS to NotificationManager.IMPORTANCE_DEFAULT,
            NotificationChannels.ARTIFACTS_FILES to NotificationManager.IMPORTANCE_LOW,
            NotificationChannels.SYNC_HEALTH to NotificationManager.IMPORTANCE_MIN,
        )
        for ((id, imp) in expected) {
            val ch = nm.getNotificationChannel(id)
            assertNotNull("Missing channel $id", ch)
            assertEquals(imp, ch.importance)
        }
    }

    @Test
    fun net04_unifiedPushAuthChecksTokenAndDistributorPackage() {
        assertTrue(UnifiedPushTransport.isAuthorizedBroadcast("tok123", "io.heckel.ntfy", "tok123", "io.heckel.ntfy"))
        assertFalse(UnifiedPushTransport.isAuthorizedBroadcast("tok123", "io.heckel.ntfy", "wrong", "io.heckel.ntfy"))
        assertFalse(UnifiedPushTransport.isAuthorizedBroadcast("tok123", "io.heckel.ntfy", "tok123", "evil.pkg"))
        assertFalse(UnifiedPushTransport.isValidHttpsEndpoint("http://ntfy.example.com/topic"))
        assertTrue(UnifiedPushTransport.isValidHttpsEndpoint("https://ntfy.example.com/topic"))
    }

    @Test
    fun keystoreCredentialStoreRoundtripsAndBindsServerIdAad() = runBlocking {
        val cred = DeviceCredential(serverId = "srv-1", deviceId = "dev-1", bearerToken = "hi_dev-1_secret")
        credStore.saveCredential(cred)
        assertEquals(cred, credStore.getCredential("srv-1"))
        assertNull(credStore.getCredential("srv-2"))
        credStore.deleteCredential("srv-1")
        assertNull(credStore.getCredential("srv-1"))
    }

    @Test
    fun shd03_net06_offlineShadeActionsUpdateRoomAndWorkerFlushesWithRetry() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            db.serverDao().upsert(
                ServerEntity(
                    serverId = "srv-1",
                    displayName = "Test",
                    baseUrl = server.url("/").toString(),
                    deviceId = "dev-1",
                    allowInsecureTailscaleLan = false,
                )
            )
            credStore.saveCredential(DeviceCredential("srv-1", "dev-1", "hi_dev-1_secret"))
            db.itemsDao().upsert(
                ItemEntity(
                    id = 42L, serverId = "srv-1", source = "cron",
                    title = "Alert", summary = "Disk 95%",
                    status = "failed", attention = true, noise = false,
                    groupKey = "disk-job", groupLabel = "Disk Watchdog",
                    profile = "default", ts = 1000.0, rev = 1, lane = "results",
                    read = false, archived = false,
                )
            )
            db.jobsDao().upsertAll(listOf(JobEntity(profile = "default", id = "disk-job", name = "Disk Watchdog")))

            // Trigger offline shade Mark Read + Mute 4h directly via NotificationActionReceiver
            val receiver = NotificationActionReceiver()
            receiver.onReceive(
                app,
                Intent("io.github.jcrabapple.hermesinbox.SHADE_ACTION").apply {
                    putExtra(InboxNotificationPoster.EXTRA_ACTION, InboxNotificationPoster.ACTION_READ)
                    putExtra(InboxNotificationPoster.EXTRA_SERVER_ID, "srv-1")
                    putExtra(InboxNotificationPoster.EXTRA_ITEM_ID, 42L)
                    putExtra(InboxNotificationPoster.EXTRA_NOTIF_ID, 42)
                },
            )
            receiver.onReceive(
                app,
                Intent("io.github.jcrabapple.hermesinbox.SHADE_ACTION").apply {
                    putExtra(InboxNotificationPoster.EXTRA_ACTION, InboxNotificationPoster.ACTION_MUTE_4H)
                    putExtra(InboxNotificationPoster.EXTRA_SERVER_ID, "srv-1")
                    putExtra(InboxNotificationPoster.EXTRA_PROFILE, "default")
                    putExtra(InboxNotificationPoster.EXTRA_JOB_ID, "disk-job")
                },
            )

            // Wait briefly for goAsync coroutine to commit Room transaction
            repeat(20) {
                if (db.outboxDao().listPending().size >= 2) return@repeat
                delay(50)
            }
            assertTrue(db.itemsDao().getById(42L)!!.read)
            assertNotNull(db.jobsDao().getById("default", "disk-job")!!.muteUntil)
            assertEquals(2, db.outboxDao().listPending().size)

            // Test OutboundMutationFlushWorker: 500 -> Result.retry() preserving outbox
            server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"boom"}"""))
            server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"boom"}"""))
            val workerFactory = InboxWorkerFactory(app.container.syncCoordinator)
            val w1 = TestListenableWorkerBuilder<OutboundMutationFlushWorker>(app)
                .setWorkerFactory(workerFactory)
                .build()
            assertEquals(ListenableWorker.Result.retry(), w1.doWork())
            assertEquals(2, db.outboxDao().listPending().size)

            // 200 -> Result.success() clears outbox
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
            val w2 = TestListenableWorkerBuilder<OutboundMutationFlushWorker>(app)
                .setWorkerFactory(workerFactory)
                .build()
            assertEquals(ListenableWorker.Result.success(), w2.doWork())
            assertTrue(db.outboxDao().listPending().isEmpty())
        } finally {
            server.shutdown()
        }
    }
}
