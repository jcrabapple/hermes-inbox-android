package io.github.jcrabapple.hermesinbox.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.github.jcrabapple.hermesinbox.database.entity.ItemEntity
import io.github.jcrabapple.hermesinbox.database.entity.JobEntity
import io.github.jcrabapple.hermesinbox.database.entity.NotificationEventEntity
import io.github.jcrabapple.hermesinbox.database.entity.PendingMutationEntity
import io.github.jcrabapple.hermesinbox.database.entity.ScheduleEntity
import io.github.jcrabapple.hermesinbox.database.entity.SeenDeliveryEntity
import io.github.jcrabapple.hermesinbox.database.entity.ServerEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers WHERE active = 1 LIMIT 1")
    fun observeActive(): Flow<ServerEntity?>

    @Query("SELECT * FROM servers WHERE active = 1 LIMIT 1")
    suspend fun getActive(): ServerEntity?

    @Query("SELECT * FROM servers WHERE serverId = :serverId LIMIT 1")
    suspend fun getById(serverId: String): ServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(server: ServerEntity)

    @Query("UPDATE servers SET lastSyncRev = :rev, rulesVersion = :rulesVersion, updatedAtMs = :nowMs WHERE serverId = :serverId")
    suspend fun updateSyncCursor(serverId: String, rev: Long, rulesVersion: Int, nowMs: Long)

    @Query("UPDATE servers SET lastNotificationCursor = :cursor WHERE serverId = :serverId")
    suspend fun updateNotificationCursor(serverId: String, cursor: Long)

    @Query("DELETE FROM servers WHERE serverId = :serverId")
    suspend fun delete(serverId: String)
}

@Dao
interface ItemsDao {
    @Query(
        """SELECT * FROM items
           WHERE lane = 'results' AND source NOT IN ('kanban', 'delivery') AND archived = 0
             AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)
           ORDER BY ts DESC, id DESC"""
    )
    fun observeResults(nowEpoch: Double): Flow<List<ItemEntity>>

    @Query(
        """SELECT * FROM items
           WHERE source = 'delivery' AND archived = 0
             AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)
           ORDER BY ts DESC, id DESC"""
    )
    fun observeDeliveries(nowEpoch: Double): Flow<List<ItemEntity>>

    @Query(
        """SELECT * FROM items
           WHERE source = 'delivery' AND status = :category AND archived = 0
             AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)
           ORDER BY ts DESC, id DESC"""
    )
    fun observeDeliveriesByCategory(category: String, nowEpoch: Double): Flow<List<ItemEntity>>

    @Query(
        """SELECT * FROM items
           WHERE source = 'delivery' AND starred = 1
             AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)
           ORDER BY ts DESC, id DESC"""
    )
    fun observeStarredDeliveries(nowEpoch: Double): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE source = 'delivery' AND archived = 1 ORDER BY ts DESC, id DESC")
    fun observeArchivedDeliveries(): Flow<List<ItemEntity>>

    @Query(
        """SELECT * FROM items
           WHERE source = 'kanban' AND archived = 0
             AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)
           ORDER BY ts DESC, id DESC"""
    )
    fun observeKanban(nowEpoch: Double): Flow<List<ItemEntity>>

    @Query(
        """SELECT * FROM items
           WHERE lane = 'results' AND archived = 0 AND attention = 1
             AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)
           ORDER BY ts DESC, id DESC"""
    )
    fun observeAttention(nowEpoch: Double): Flow<List<ItemEntity>>

    @Query(
        """SELECT * FROM items
           WHERE lane = 'results' AND archived = 0 AND source = 'artifact'
             AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)
           ORDER BY ts DESC, id DESC"""
    )
    fun observeFiles(nowEpoch: Double): Flow<List<ItemEntity>>

    @Query(
        """SELECT * FROM items
           WHERE starred = 1 AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)
           ORDER BY ts DESC, id DESC"""
    )
    fun observeStarred(nowEpoch: Double): Flow<List<ItemEntity>>

    @Query(
        """SELECT * FROM items
           WHERE archived = 0 AND snoozedUntil IS NOT NULL AND snoozedUntil > :nowEpoch
           ORDER BY snoozedUntil ASC"""
    )
    fun observeSnoozed(nowEpoch: Double): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE archived = 1 ORDER BY ts DESC, id DESC")
    fun observeArchived(): Flow<List<ItemEntity>>

    @Query(
        """SELECT * FROM items
           WHERE lane = 'activity' AND archived = 0
             AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)
           ORDER BY ts DESC, id DESC"""
    )
    fun observeActivity(nowEpoch: Double): Flow<List<ItemEntity>>

    @Query(
        """SELECT COUNT(*) FROM items
           WHERE lane = 'results' AND source NOT IN ('kanban', 'delivery') AND archived = 0 AND read = 0
             AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)"""
    )
    fun observeResultsUnreadCount(nowEpoch: Double): Flow<Int>

    @Query(
        """SELECT COUNT(*) FROM items
           WHERE source = 'delivery' AND archived = 0 AND read = 0
             AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)"""
    )
    fun observeDeliveriesUnreadCount(nowEpoch: Double): Flow<Int>

    @Query(
        """SELECT COUNT(*) FROM items
           WHERE source = 'kanban' AND archived = 0 AND read = 0
             AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)"""
    )
    fun observeKanbanUnreadCount(nowEpoch: Double): Flow<Int>

    @Query(
        """SELECT COUNT(*) FROM items
           WHERE lane = 'results' AND archived = 0 AND read = 0 AND attention = 1
             AND (snoozedUntil IS NULL OR snoozedUntil <= :nowEpoch)"""
    )
    fun observeAttentionUnreadCount(nowEpoch: Double): Flow<Int>

    @Query(
        """SELECT items.* FROM items
           JOIN items_fts ON items.id = items_fts.rowid
           WHERE items_fts MATCH :ftsQuery
           ORDER BY items.ts DESC LIMIT 100"""
    )
    suspend fun searchFts(ftsQuery: String): List<ItemEntity>

    @Query("SELECT * FROM items WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<ItemEntity?>

    @Query("SELECT * FROM items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ItemEntity?

    @Query("SELECT * FROM items WHERE profile = :profile AND groupKey = :groupKey ORDER BY ts DESC LIMIT 50")
    fun observeForJob(profile: String, groupKey: String): Flow<List<ItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ItemEntity)

    @Query("UPDATE items SET body = :body, diffJson = :diffJson, tokensIn = :tokensIn, tokensOut = :tokensOut WHERE id = :id")
    suspend fun updateDetail(id: Long, body: String, diffJson: String?, tokensIn: Long?, tokensOut: Long?)

    @Query("UPDATE items SET read = :read WHERE id = :id")
    suspend fun setRead(id: Long, read: Boolean)

    @Query("UPDATE items SET read = 1 WHERE id IN (:ids)")
    suspend fun markAllRead(ids: List<Long>)

    @Query("UPDATE items SET starred = :starred WHERE id = :id")
    suspend fun setStarred(id: Long, starred: Boolean)

    @Query("UPDATE items SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Query("UPDATE items SET archived = 1 WHERE id IN (:ids)")
    suspend fun archiveAll(ids: List<Long>)

    @Query("UPDATE items SET snoozedUntil = :snoozedUntil WHERE id = :id")
    suspend fun setSnoozedUntil(id: Long, snoozedUntil: Double?)

    @Query("DELETE FROM items WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)
}

@Dao
interface JobsDao {
    @Query("SELECT * FROM jobs WHERE inJobsJson = 1 ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<JobEntity>>

    @Query("SELECT * FROM jobs WHERE profile = :profile AND id = :jobId LIMIT 1")
    fun observeById(profile: String, jobId: String): Flow<JobEntity?>

    @Query("SELECT * FROM jobs WHERE profile = :profile AND id = :jobId LIMIT 1")
    suspend fun getById(profile: String, jobId: String): JobEntity?

    @Query("SELECT COUNT(*) FROM jobs WHERE inJobsJson = 1 AND (failureStreak >= 2 OR lastDeliveryError IS NOT NULL)")
    fun observeBrokenCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(jobs: List<JobEntity>)

    @Query("UPDATE jobs SET muteUntil = :muteUntil WHERE profile = :profile AND id = :jobId")
    suspend fun setMuteUntil(profile: String, jobId: String, muteUntil: Double?)

    @Query("DELETE FROM jobs")
    suspend fun clearAll()
}

@Dao
interface RulesDao {
    @Query("SELECT * FROM schedules ORDER BY id ASC")
    fun observeSchedules(): Flow<List<ScheduleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSchedules(schedules: List<ScheduleEntity>)

    @Query("DELETE FROM schedules")
    suspend fun clearSchedules()

    @Query("SELECT * FROM notification_events ORDER BY id DESC LIMIT 100")
    fun observeEvents(): Flow<List<NotificationEventEntity>>

    @Query("SELECT * FROM notification_events WHERE itemId = :itemId ORDER BY id DESC LIMIT 1")
    fun observeLatestEventForItem(itemId: Long): Flow<NotificationEventEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEvents(events: List<NotificationEventEntity>)
}

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(mutation: PendingMutationEntity)

    @Query("SELECT * FROM pending_mutations ORDER BY createdAtMs ASC LIMIT :limit")
    suspend fun listPending(limit: Int = 50): List<PendingMutationEntity>

    @Query("SELECT COUNT(*) FROM pending_mutations")
    fun observePendingCount(): Flow<Int>

    @Query("UPDATE pending_mutations SET attempts = attempts + 1, lastError = :error WHERE idempotencyKey = :key")
    suspend fun recordFailure(key: String, error: String)

    @Query("DELETE FROM pending_mutations WHERE idempotencyKey = :key")
    suspend fun delete(key: String)
}

@Dao
interface SeenDeliveryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markSeen(entry: SeenDeliveryEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM seen_deliveries WHERE serverId = :serverId AND eventId = :eventId)")
    suspend fun isSeen(serverId: String, eventId: Long): Boolean

    @Query("DELETE FROM seen_deliveries WHERE seenAtMs < :olderThanMs")
    suspend fun pruneOlderThan(olderThanMs: Long)
}
