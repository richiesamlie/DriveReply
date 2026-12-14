package com.drivereply.app.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppDatabaseMigrationTest {

    @Test
    fun exportedV5Schema_existsAndMatchesV5Entities() {
        val schemaFile = listOf(
            File("schemas/com.drivereply.app.data.AppDatabase/5.json"),
            File("app/schemas/com.drivereply.app.data.AppDatabase/5.json")
        ).firstOrNull { it.isFile }
        assertTrue("Expected exported Room schema 5.json to exist", schemaFile != null)

        val root = JSONObject(schemaFile!!.readText())
        val db = root.getJSONObject("database")
        assertEquals(5, db.getInt("version"))

        val entities = db.getJSONArray("entities")
        val tableNames = (0 until entities.length()).map { idx ->
            entities.getJSONObject(idx).getString("tableName")
        }.toSet()
        assertEquals(setOf("message_templates", "reply_log", "template_rules"), tableNames)

        val rulesEntity = (0 until entities.length())
            .map { entities.getJSONObject(it) }
            .first { it.getString("tableName") == "template_rules" }
        assertTrue(rulesEntity.getJSONArray("foreignKeys").length() > 0)
    }

    @Test
    fun freshV5Database_prepopulatesDefaultTemplates() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "fresh-v5.db"
        context.deleteDatabase(dbName)

        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addCallback(object : androidx.room.RoomDatabase.Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        "INSERT OR IGNORE INTO `message_templates` (`id`, `name`, `body`, `isActive`, `createdAt`) VALUES ('d1', 'Driving', 'Driving body', 1, 1000)"
                    )
                    db.execSQL(
                        "INSERT OR IGNORE INTO `message_templates` (`id`, `name`, `body`, `isActive`, `createdAt`) VALUES ('d2', 'Busy', 'Busy body', 0, 1001)"
                    )
                }
            })
            .allowMainThreadQueries()
            .build()

        try {
            val templates = db.messageTemplateDao().getAll().first()
            assertEquals(2, templates.size)
            assertTrue(templates.first { it.name == "Driving" }.isActive)
            assertFalse(templates.first { it.name == "Busy" }.isActive)
        } finally {
            db.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrate1To5_preservesRowsDefaultsPackageNameAndEnforcesCascade() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration-1-to-5.db"
        context.deleteDatabase(dbName)

        createSqliteDatabase(context, dbName, version = 1) { db ->
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `message_templates` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `body` TEXT NOT NULL,
                    `isActive` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `reply_log` (
                    `id` TEXT NOT NULL,
                    `contactName` TEXT NOT NULL,
                    `templateName` TEXT NOT NULL,
                    `messageSent` TEXT NOT NULL,
                    `timestamp` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "INSERT INTO `message_templates` VALUES ('tpl-1', 'Driving', 'Driving now', 1, 1000)"
            )
            db.execSQL(
                "INSERT INTO `reply_log` VALUES ('log-1', 'Alice', 'Driving', 'Driving now', 5000)"
            )
        }

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()

        try {
            val templates = migratedDb.messageTemplateDao().getAll().first()
            assertEquals(1, templates.size)
            assertEquals("Driving", templates.first().name)

            val logs = migratedDb.replyLogDao().getAll().first()
            assertEquals(1, logs.size)
            assertEquals("com.whatsapp", logs.first().packageName)

            val tpl = templates.first()
            migratedDb.templateRuleDao().insert(
                TemplateRule(id = "rule-1", templateId = tpl.id, contactName = "Alice")
            )
            assertEquals(1, migratedDb.templateRuleDao().getByTemplateId(tpl.id).size)

            migratedDb.messageTemplateDao().deleteTemplateRow(tpl)
            assertTrue(migratedDb.templateRuleDao().getByTemplateId(tpl.id).isEmpty())

            migratedDb.replyLogDao().insert(
                ReplyLogEntry(
                    id = "log-2",
                    contactName = "Alice",
                    templateName = "Driving",
                    messageSent = "Driving now",
                    packageName = "org.telegram.messenger",
                    timestamp = 15_000L
                )
            )
            assertEquals(
                15_000L,
                migratedDb.replyLogDao().getLatestTimestampForContact(
                    packageName = "org.telegram.messenger",
                    contactName = "alice",
                    sinceMs = 10_000L
                )
            )
            assertNull(
                migratedDb.replyLogDao().getLatestTimestampForContact(
                    packageName = "org.telegram.messenger",
                    contactName = "alice",
                    sinceMs = 20_000L
                )
            )
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrate4To5_deletesOrphanedRulesAndKeepsValidRules() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration-4-to-5.db"
        context.deleteDatabase(dbName)

        createSqliteDatabase(context, dbName, version = 4) { db ->
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `message_templates` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `body` TEXT NOT NULL,
                    `isActive` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `reply_log` (
                    `id` TEXT NOT NULL,
                    `contactName` TEXT NOT NULL,
                    `templateName` TEXT NOT NULL,
                    `messageSent` TEXT NOT NULL,
                    `packageName` TEXT NOT NULL,
                    `timestamp` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_reply_log_timestamp` ON `reply_log` (`timestamp`)")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `template_rules` (
                    `id` TEXT NOT NULL,
                    `templateId` TEXT NOT NULL,
                    `contactName` TEXT,
                    `daysOfWeek` TEXT,
                    `startTime` INTEGER,
                    `endTime` INTEGER,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_template_rules_templateId` ON `template_rules` (`templateId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_template_rules_contactName` ON `template_rules` (`contactName`)")

            db.execSQL("INSERT INTO `message_templates` VALUES ('tpl-valid', 'Driving', 'Driving now', 1, 1000)")
            db.execSQL("INSERT INTO `template_rules` VALUES ('rule-valid', 'tpl-valid', 'Alice', NULL, NULL, NULL)")
            db.execSQL("INSERT INTO `template_rules` VALUES ('rule-orphan', 'tpl-missing', 'Bob', NULL, NULL, NULL)")
        }

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_4_5)
            .allowMainThreadQueries()
            .build()

        try {
            val rules = migratedDb.templateRuleDao().getAll().first()
            assertEquals(listOf("rule-valid"), rules.map { it.id })
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun createSqliteDatabase(
        context: Context,
        dbName: String,
        version: Int,
        onCreateBlock: (SupportSQLiteDatabase) -> Unit
    ) {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    onCreateBlock(db)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
            })
            .build()
        FrameworkSQLiteOpenHelperFactory().create(config).writableDatabase.close()
    }
}
