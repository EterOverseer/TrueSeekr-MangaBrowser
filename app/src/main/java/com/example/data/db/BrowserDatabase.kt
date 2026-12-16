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
        BookmarkEntity::class,
        HistoryEntity::class,
        SiteSettingEntity::class,
        DownloadEntity::class,
        SeriesPresetEntity::class,
        MangaTagEntity::class,
        ReadingProgressEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class BrowserDatabase : RoomDatabase() {
    abstract fun tabDao(): TabDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun historyDao(): HistoryDao
    abstract fun siteSettingDao(): SiteSettingDao
    abstract fun downloadDao(): DownloadDao
    abstract fun seriesPresetDao(): SeriesPresetDao
    abstract fun mangaTagDao(): MangaTagDao
    abstract fun readingProgressDao(): ReadingProgressDao

    companion object {
        @Volatile
        private var instance: BrowserDatabase? = null

        private val MIGRATION_2_3 = object : Migration(2, 3) {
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

        fun getInstance(context: Context): BrowserDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BrowserDatabase::class.java,
                    "trueseekr_browser.db",
                ).addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
