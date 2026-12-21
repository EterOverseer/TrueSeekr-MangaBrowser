package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TabEntity::class,
        TabGroupEntity::class,
        BookmarkEntity::class,
        HistoryEntity::class,
        SiteSettingEntity::class,
        DownloadEntity::class,
        SeriesPresetEntity::class,
        MangaTagEntity::class,
        ReadingProgressEntity::class,
        CustomBlockRuleEntity::class,
        ProcessJobEntity::class,
        ProcessActivityLogEntity::class,
        ProcessWorkflowStepEntity::class,
    ],
    version = 7,
    exportSchema = false,
)
abstract class BrowserDatabase : RoomDatabase() {
    abstract fun tabDao(): TabDao
    abstract fun tabGroupDao(): TabGroupDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun historyDao(): HistoryDao
    abstract fun siteSettingDao(): SiteSettingDao
    abstract fun downloadDao(): DownloadDao
    abstract fun seriesPresetDao(): SeriesPresetDao
    abstract fun mangaTagDao(): MangaTagDao
    abstract fun readingProgressDao(): ReadingProgressDao
    abstract fun customBlockRuleDao(): CustomBlockRuleDao
    abstract fun processJobDao(): ProcessJobDao
    abstract fun processActivityLogDao(): ProcessActivityLogDao
    abstract fun processWorkflowStepDao(): ProcessWorkflowStepDao

    companion object {
        @Volatile
        private var instance: BrowserDatabase? = null

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reading_progress` (
                        `chapterKey` TEXT NOT NULL,
                        `lastPageIndex` INTEGER NOT NULL,
                        `totalPages` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`chapterKey`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `custom_block_rules` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `siteHost` TEXT NOT NULL,
                        `pattern` TEXT NOT NULL,
                        `isHostRule` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_custom_block_rules_siteHost` ON `custom_block_rules` (`siteHost`)",
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tab_groups` (
                        `id` INTEGER PRIMARY KEY NOT NULL,
                        `title` TEXT NOT NULL,
                        `isExpanded` INTEGER NOT NULL,
                        `position` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "ALTER TABLE `tabs` ADD COLUMN `groupId` INTEGER DEFAULT NULL",
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `process_jobs` (
                        `jobId` TEXT NOT NULL,
                        `jobType` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `sourceLocation` TEXT NOT NULL,
                        `destinationLocation` TEXT NOT NULL,
                        `createdAtUtcMs` INTEGER NOT NULL,
                        `startedAtUtcMs` INTEGER NOT NULL,
                        `updatedAtUtcMs` INTEGER NOT NULL,
                        `completedAtUtcMs` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `currentStage` TEXT NOT NULL,
                        `progressPercent` INTEGER,
                        `completedItems` INTEGER NOT NULL,
                        `totalItems` INTEGER NOT NULL,
                        `failedItems` INTEGER NOT NULL,
                        `skippedItems` INTEGER NOT NULL,
                        `warningItems` INTEGER NOT NULL,
                        `currentFile` TEXT NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        `supportsPause` INTEGER NOT NULL,
                        `cancelRequested` INTEGER NOT NULL,
                        `isDestructive` INTEGER NOT NULL,
                        `checkpointJson` TEXT NOT NULL,
                        `retryPayloadJson` TEXT NOT NULL,
                        `dedupeKey` TEXT NOT NULL,
                        PRIMARY KEY(`jobId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_process_jobs_status` ON `process_jobs` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_process_jobs_createdAtUtcMs` ON `process_jobs` (`createdAtUtcMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_process_jobs_jobType` ON `process_jobs` (`jobType`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `process_activity_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `jobId` TEXT NOT NULL,
                        `timestampUtcMs` INTEGER NOT NULL,
                        `operationType` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `severity` TEXT NOT NULL,
                        `sourceRef` TEXT NOT NULL,
                        `destinationRef` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `result` TEXT NOT NULL,
                        `technicalDetails` TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_process_activity_logs_jobId` ON `process_activity_logs` (`jobId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_process_activity_logs_timestampUtcMs` ON `process_activity_logs` (`timestampUtcMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_process_activity_logs_severity` ON `process_activity_logs` (`severity`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_process_activity_logs_operationType` ON `process_activity_logs` (`operationType`)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `process_workflow_steps` (
                        `jobId` TEXT NOT NULL,
                        `stepKey` TEXT NOT NULL,
                        `orderIndex` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `requiresUserAction` INTEGER NOT NULL,
                        `updatedAtUtcMs` INTEGER NOT NULL,
                        `checkpointJson` TEXT NOT NULL,
                        PRIMARY KEY(`jobId`, `stepKey`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_process_workflow_steps_jobId` ON `process_workflow_steps` (`jobId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_process_workflow_steps_jobId_orderIndex` ON `process_workflow_steps` (`jobId`, `orderIndex`)")
            }
        }

        fun getInstance(context: Context): BrowserDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BrowserDatabase::class.java,
                    "trueseekr_browser.db",
                ).addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
