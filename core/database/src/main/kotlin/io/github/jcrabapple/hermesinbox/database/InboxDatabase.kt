package io.github.jcrabapple.hermesinbox.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import io.github.jcrabapple.hermesinbox.database.dao.ItemsDao
import io.github.jcrabapple.hermesinbox.database.dao.JobsDao
import io.github.jcrabapple.hermesinbox.database.dao.OutboxDao
import io.github.jcrabapple.hermesinbox.database.dao.RulesDao
import io.github.jcrabapple.hermesinbox.database.dao.SeenDeliveryDao
import io.github.jcrabapple.hermesinbox.database.dao.ServerDao
import io.github.jcrabapple.hermesinbox.database.entity.ItemEntity
import io.github.jcrabapple.hermesinbox.database.entity.ItemFtsEntity
import io.github.jcrabapple.hermesinbox.database.entity.JobEntity
import io.github.jcrabapple.hermesinbox.database.entity.NotificationEventEntity
import io.github.jcrabapple.hermesinbox.database.entity.PendingMutationEntity
import io.github.jcrabapple.hermesinbox.database.entity.ScheduleEntity
import io.github.jcrabapple.hermesinbox.database.entity.SeenDeliveryEntity
import io.github.jcrabapple.hermesinbox.database.entity.ServerEntity

@Database(
    entities = [
        ServerEntity::class,
        ItemEntity::class,
        ItemFtsEntity::class,
        JobEntity::class,
        ScheduleEntity::class,
        NotificationEventEntity::class,
        PendingMutationEntity::class,
        SeenDeliveryEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class InboxDatabase : RoomDatabase() {
    abstract fun serverDao(): ServerDao
    abstract fun itemsDao(): ItemsDao
    abstract fun jobsDao(): JobsDao
    abstract fun rulesDao(): RulesDao
    abstract fun outboxDao(): OutboxDao
    abstract fun seenDeliveryDao(): SeenDeliveryDao

    companion object {
        const val DB_NAME = "hermes_inbox_client.db"

        fun create(context: Context): InboxDatabase =
            Room.databaseBuilder(context.applicationContext, InboxDatabase::class.java, DB_NAME)
                .setDriver(BundledSQLiteDriver())
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()

        fun createInMemory(context: Context): InboxDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, InboxDatabase::class.java)
                .setDriver(BundledSQLiteDriver())
                .allowMainThreadQueries()
                .build()
    }
}
