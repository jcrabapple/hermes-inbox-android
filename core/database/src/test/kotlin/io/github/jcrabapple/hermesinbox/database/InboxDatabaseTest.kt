package io.github.jcrabapple.hermesinbox.database

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.jcrabapple.hermesinbox.database.entity.ItemEntity
import io.github.jcrabapple.hermesinbox.database.entity.PendingMutationEntity
import io.github.jcrabapple.hermesinbox.database.entity.SeenDeliveryEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class InboxDatabaseTest {
    private lateinit var db: InboxDatabase

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = InboxDatabase.createInMemory(ctx)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun dualLaneQueriesFtsOutboxAndSeenDedupWorkOnBundledSqlite() = runTest {
        val now = 1_796_566_950.0
        db.itemsDao().upsertAll(
            listOf(
                ItemEntity(
                    id = 1L, serverId = "srv1", source = "cron",
                    title = "Tech News Digest", summary = "Kernel 6.18 released",
                    body = "Full markdown about Linux kernel 6.18",
                    status = "ok", attention = false, noise = false,
                    groupKey = "job-matrix-news", groupLabel = "Tech News Digest",
                    profile = "default", ts = now, rev = 1, lane = "results",
                ),
                ItemEntity(
                    id = 2L, serverId = "srv1", source = "cron",
                    title = "Session Cleanup", summary = "Cleaned 12 sessions",
                    body = "Routine cleanup completed",
                    status = "ok", attention = false, noise = false,
                    groupKey = "job-local-clean", groupLabel = "Weekly Session Cleanup",
                    profile = "default", ts = now - 10, rev = 2, lane = "activity",
                ),
                ItemEntity(
                    id = 3L, serverId = "srv1", source = "note",
                    title = "Backup verification failed", summary = "Checksum mismatch",
                    body = "Snapshot checksum error",
                    status = "error", attention = true, noise = false,
                    groupKey = "notes", groupLabel = "Notes",
                    profile = "default", ts = now + 10, rev = 3, lane = "results",
                ),
                ItemEntity(
                    id = 4L, serverId = "srv1", source = "kanban",
                    title = "Kanban task completed", summary = "Shipped PR",
                    body = "Kanban details",
                    status = "completed", attention = false, noise = false,
                    groupKey = "board-1", groupLabel = "Board 1",
                    profile = "default", ts = now + 20, rev = 4, lane = "results",
                ),
            )
        )

        val results = db.itemsDao().observeResults(now + 20).first()
        val kanban = db.itemsDao().observeKanban(now + 20).first()
        val activity = db.itemsDao().observeActivity(now + 20).first()
        assertEquals(listOf(3L, 1L), results.map { it.id })
        assertEquals(listOf(4L), kanban.map { it.id })
        assertEquals(listOf(2L), activity.map { it.id })
        assertEquals(2, db.itemsDao().observeResultsUnreadCount(now + 20).first())
        assertEquals(1, db.itemsDao().observeKanbanUnreadCount(now + 20).first())

        // FTS4 search finds across both lanes
        val hits = db.itemsDao().searchFts("Checksum*")
        assertEquals(listOf(3L), hits.map { it.id })

        // Offline outbox queue
        db.outboxDao().enqueue(
            PendingMutationEntity(
                idempotencyKey = "read-3", serverId = "srv1",
                endpoint = "/api/items/3", bodyJson = """{"read":true}""",
                createdAtMs = 1000L,
            )
        )
        assertEquals(1, db.outboxDao().listPending().size)
        db.outboxDao().delete("read-3")
        assertTrue(db.outboxDao().listPending().isEmpty())

        // Cross-transport deduplication via SeenDeliveryDao
        assertFalse(db.seenDeliveryDao().isSeen("srv1", 9813L))
        assertTrue(db.seenDeliveryDao().markSeen(SeenDeliveryEntity("srv1", 9813L, 1000L)) > 0)
        assertTrue(db.seenDeliveryDao().isSeen("srv1", 9813L))
        // Duplicate insert ignored -> returns -1
        assertEquals(-1L, db.seenDeliveryDao().markSeen(SeenDeliveryEntity("srv1", 9813L, 2000L)))
    }
}
