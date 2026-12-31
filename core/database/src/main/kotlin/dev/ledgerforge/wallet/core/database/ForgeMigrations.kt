package dev.ledgerforge.wallet.core.database

import androidx.room.migration.Migration

/**
 * Every Room migration the app and the migration tests share. A version bump adds a
 * [Migration] here and a test that opens the previous schema with a queued payment in it.
 */
object ForgeMigrations {
    val ALL: Array<Migration> = emptyArray()
}
