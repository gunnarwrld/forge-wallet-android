package dev.ledgerforge.wallet.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Every Room migration the app and the migration tests share. A version bump adds a
 * [Migration] here and a test that opens the previous schema with a queued payment in it.
 */
object ForgeMigrations {
    val MIGRATION_1_2 =
        object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE outbox ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE outbox ADD COLUMN last_attempt_at_epoch_ms INTEGER")
                db.execSQL("ALTER TABLE outbox ADD COLUMN last_error TEXT")
            }
        }

    val ALL: Array<Migration> = arrayOf(MIGRATION_1_2)
}
