package dev.ledgerforge.wallet.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

/** Current Room schema version. Bump this with every table change. */
const val FORGE_DATABASE_VERSION: Int = 3

/**
 * Every version bump adds an AutoMigration or a manual [androidx.room.migration.Migration]
 * in [ForgeMigrations.ALL], plus a test that opens the previous schema with rows in it.
 * Never drop tables to recover from a missing migration: the outbox holds payments that
 * may already have moved.
 */
@Database(
    entities = [AccountEntity::class, OutboxEntity::class, StatementLineEntity::class, PendingSetupEntity::class],
    version = FORGE_DATABASE_VERSION,
    exportSchema = true,
    autoMigrations = [],
)
abstract class ForgeDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao

    abstract fun outboxDao(): OutboxDao

    abstract fun syncDao(): SyncDao

    abstract fun activityDao(): ActivityDao

    abstract fun pendingSetupDao(): PendingSetupDao
}
