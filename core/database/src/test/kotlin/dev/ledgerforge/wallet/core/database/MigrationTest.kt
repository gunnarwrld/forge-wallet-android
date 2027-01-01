package dev.ledgerforge.wallet.core.database

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper =
        MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            ForgeDatabase::class.java,
            emptyList(),
            FrameworkSQLiteOpenHelperFactory(),
        )

    @Test
    fun allMigrationsFromV1KeepOutbox() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbPath = context.getDatabasePath(TEST_DB).absolutePath
        helper.createDatabase(dbPath, 1).use { db ->
            db.execSQL(
                "INSERT INTO accounts (id, name, currency_code, balance_minor) VALUES ('alice', 'Alice', 'SEK', 100000)",
            )
            db.execSQL(
                """
                INSERT INTO outbox (
                    idempotency_key, source_account_id, destination_account_id,
                    amount_minor, currency_code, created_at_epoch_ms, status
                ) VALUES (
                    'pending-key-21', 'alice', 'bob', 1250, 'SEK', 1000, 'PENDING'
                )
                """.trimIndent(),
            )
        }

        val database =
            Room
                .databaseBuilder(context, ForgeDatabase::class.java, dbPath)
                .addMigrations(*ForgeMigrations.ALL)
                .build()
        try {
            database.openHelper.writableDatabase
                .query(
                    """
                    SELECT idempotency_key, amount_minor, status, attempt_count
                      FROM outbox WHERE idempotency_key = 'pending-key-21'
                    """.trimIndent(),
                ).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("pending-key-21", cursor.getString(0))
                    assertEquals(1250L, cursor.getLong(1))
                    assertEquals("PENDING", cursor.getString(2))
                    assertEquals(0, cursor.getInt(3))
                    assertFalse(cursor.moveToNext())
                }
            database.openHelper.writableDatabase
                .query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'pending_setup'")
                .use { cursor ->
                    assertTrue(cursor.moveToFirst(), "pending_setup must exist after migrating from version 1")
                }
        } finally {
            database.close()
        }
    }

    @Test
    fun everyVersionHasASchemaFile() {
        val schemaDir = schemaDirectory()
        for (v in 1..FORGE_DATABASE_VERSION) {
            val file = File(schemaDir, "$v.json")
            assertTrue(file.isFile, "missing schema file ${file.path}")
        }
    }

    @Test
    fun noDestructiveFallbackAnywhere() {
        val root = repoRoot()
        val hits =
            root
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .filter { it.path.contains("${File.separator}src${File.separator}main${File.separator}") }
                .filter { !it.path.contains("${File.separator}build${File.separator}") }
                .filter { it.readText().contains("fallbackToDestructiveMigration") }
                .map { it.relativeTo(root).path }
                .toList()
        assertTrue(hits.isEmpty(), "destructive fallback in $hits")
    }

    private fun schemaDirectory(): File {
        val relative = "schemas/dev.ledgerforge.wallet.core.database.ForgeDatabase"
        val fromModule = File(relative)
        if (fromModule.isDirectory) return fromModule
        return File(repoRoot(), "core/database/$relative")
    }

    private fun repoRoot(): File {
        var dir = File(".").canonicalFile
        while (!File(dir, "settings.gradle.kts").isFile) {
            dir = dir.parentFile ?: error("settings.gradle.kts not found above ${File(".").canonicalFile}")
        }
        return dir
    }

    private companion object {
        const val TEST_DB = "migration-test-21.db"
    }
}
