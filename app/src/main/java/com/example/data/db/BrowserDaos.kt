package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TabDao {
    @Query("SELECT * FROM tabs ORDER BY position ASC, id ASC")
    fun observeAll(): Flow<List<TabEntity>>

    @Query("SELECT * FROM tabs ORDER BY position ASC, id ASC")
    suspend fun getAllOnce(): List<TabEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tab: TabEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tabs: List<TabEntity>)

    @Query("DELETE FROM tabs WHERE id = :tabId")
    suspend fun deleteById(tabId: Long)

    @Query("DELETE FROM tabs WHERE id IN (:tabIds)")
    suspend fun deleteByIds(tabIds: List<Long>)

    @Query("UPDATE tabs SET url = :url, title = :title, lastAccessedAt = :lastAccessedAt, savedStateBlob = :savedStateBlob WHERE id = :tabId")
    suspend fun updateState(
        tabId: Long,
        url: String,
        title: String,
        lastAccessedAt: Long,
        savedStateBlob: ByteArray?,
    )

    @Query("UPDATE tabs SET isDesktopMode = :isDesktopMode WHERE id = :tabId")
    suspend fun updateDesktopMode(tabId: Long, isDesktopMode: Boolean)

    @Query("DELETE FROM tabs")
    suspend fun clearAll()
}

@Dao
interface TabGroupDao {
    @Query("SELECT * FROM tab_groups ORDER BY position ASC, id ASC")
    fun observeAll(): Flow<List<TabGroupEntity>>

    @Query("SELECT * FROM tab_groups ORDER BY position ASC, id ASC")
    suspend fun getAllOnce(): List<TabGroupEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(group: TabGroupEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(groups: List<TabGroupEntity>)

    @Query("DELETE FROM tab_groups WHERE id = :groupId")
    suspend fun deleteById(groupId: Long)

    @Query("DELETE FROM tab_groups")
    suspend fun clearAll()
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM bookmarks WHERE url = :url)")
    fun observeExists(url: String): Flow<Boolean>

    @Query("SELECT * FROM bookmarks WHERE url = :url LIMIT 1")
    suspend fun findByUrl(url: String): BookmarkEntity?

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: BookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(bookmarks: List<BookmarkEntity>)

    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun deleteByUrl(url: String)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM bookmarks")
    suspend fun clearAll()
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY visitedAt DESC LIMIT 500")
    fun observeRecent(): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history ORDER BY visitedAt DESC")
    suspend fun getAllOnce(): List<HistoryEntity>

    @Query("SELECT * FROM history ORDER BY visitedAt DESC LIMIT 1")
    suspend fun getLatest(): HistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: HistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<HistoryEntity>)

    @Query("UPDATE history SET title = :title, visitedAt = :visitedAt WHERE id = :id")
    suspend fun updateEntry(id: Long, title: String, visitedAt: Long)

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM history")
    suspend fun clearAll()
}

@Dao
interface SiteSettingDao {
    @Query("SELECT * FROM site_settings ORDER BY host ASC")
    fun observeAll(): Flow<List<SiteSettingEntity>>

    @Query("SELECT * FROM site_settings")
    suspend fun getAllOnce(): List<SiteSettingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(setting: SiteSettingEntity)

    @Query("DELETE FROM site_settings WHERE host = :host")
    suspend fun deleteByHost(host: String)

    @Query("DELETE FROM site_settings")
    suspend fun clearAll()
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(download: DownloadEntity)

    @Query("DELETE FROM downloads WHERE downloadManagerId = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface SeriesPresetDao {
    @Query("SELECT * FROM series_presets ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<SeriesPresetEntity>>

    @Query("SELECT * FROM series_presets ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<SeriesPresetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(preset: SeriesPresetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(presets: List<SeriesPresetEntity>)

    @Query("DELETE FROM series_presets")
    suspend fun clearAll()
}

@Dao
interface MangaTagDao {
    @Query("SELECT * FROM manga_tags ORDER BY lastUsedAt DESC LIMIT 60")
    fun observeRecent(): Flow<List<MangaTagEntity>>

    @Query("SELECT * FROM manga_tags ORDER BY lastUsedAt DESC")
    suspend fun getAllOnce(): List<MangaTagEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tags: List<MangaTagEntity>)

    @Query("DELETE FROM manga_tags")
    suspend fun clearAll()
}

@Dao
interface ReadingProgressDao {
    @Query("SELECT * FROM reading_progress ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ReadingProgressEntity>>

    @Query("SELECT * FROM reading_progress ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<ReadingProgressEntity>

    @Query("SELECT * FROM reading_progress WHERE chapterKey = :key LIMIT 1")
    suspend fun getByKey(key: String): ReadingProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: ReadingProgressEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ReadingProgressEntity>)

    @Query("DELETE FROM reading_progress WHERE chapterKey = :key")
    suspend fun deleteByKey(key: String)

    @Query("DELETE FROM reading_progress")
    suspend fun clearAll()
}

@Dao
interface CustomBlockRuleDao {
    @Query("SELECT * FROM custom_block_rules ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<CustomBlockRuleEntity>>

    @Query("SELECT * FROM custom_block_rules ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<CustomBlockRuleEntity>

    @Query("SELECT * FROM custom_block_rules WHERE siteHost = :siteHost AND pattern = :pattern AND isHostRule = :isHostRule LIMIT 1")
    suspend fun findExact(siteHost: String, pattern: String, isHostRule: Boolean): CustomBlockRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rule: CustomBlockRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<CustomBlockRuleEntity>)

    @Query("DELETE FROM custom_block_rules WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM custom_block_rules")
    suspend fun clearAll()
}

@Dao
interface ProcessJobDao {
    @Query("SELECT * FROM process_jobs ORDER BY createdAtUtcMs DESC LIMIT 300")
    fun observeAll(): Flow<List<ProcessJobEntity>>

    @Query("SELECT * FROM process_jobs ORDER BY createdAtUtcMs DESC")
    suspend fun getAllOnce(): List<ProcessJobEntity>

    @Query("SELECT * FROM process_jobs WHERE jobId = :jobId LIMIT 1")
    suspend fun getById(jobId: String): ProcessJobEntity?

    @Query(
        """
        SELECT * FROM process_jobs
        WHERE status IN ('QUEUED', 'RUNNING', 'PAUSE_REQUESTED', 'PAUSED', 'WAITING_FOR_USER', 'CANCEL_REQUESTED', 'CANCELLING')
        ORDER BY createdAtUtcMs ASC
        """,
    )
    suspend fun getUnfinishedOnce(): List<ProcessJobEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: ProcessJobEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(jobs: List<ProcessJobEntity>)

    @Query("DELETE FROM process_jobs WHERE jobId = :jobId")
    suspend fun deleteById(jobId: String)

    @Query(
        """
        DELETE FROM process_jobs
        WHERE status IN ('COMPLETED', 'COMPLETED_WITH_WARNINGS', 'FAILED', 'CANCELLED')
          AND completedAtUtcMs > 0
          AND completedAtUtcMs < :cutoffUtcMs
        """,
    )
    suspend fun pruneFinishedOlderThan(cutoffUtcMs: Long): Int

    @Query(
        """
        DELETE FROM process_jobs
        WHERE status IN ('COMPLETED', 'COMPLETED_WITH_WARNINGS', 'FAILED', 'CANCELLED')
        """,
    )
    suspend fun clearFinished(): Int
}

@Dao
interface ProcessWorkflowStepDao {
    @Query("SELECT * FROM process_workflow_steps WHERE jobId = :jobId ORDER BY orderIndex ASC")
    fun observeForJob(jobId: String): Flow<List<ProcessWorkflowStepEntity>>

    @Query("SELECT * FROM process_workflow_steps ORDER BY jobId ASC, orderIndex ASC")
    suspend fun getAllOnce(): List<ProcessWorkflowStepEntity>

    @Query("SELECT * FROM process_workflow_steps WHERE jobId = :jobId ORDER BY orderIndex ASC")
    suspend fun getForJobOnce(jobId: String): List<ProcessWorkflowStepEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(step: ProcessWorkflowStepEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(steps: List<ProcessWorkflowStepEntity>)

    @Query("DELETE FROM process_workflow_steps WHERE jobId = :jobId")
    suspend fun deleteForJob(jobId: String)

    @Query("DELETE FROM process_workflow_steps")
    suspend fun clearAll()

    @Query("DELETE FROM process_workflow_steps WHERE jobId NOT IN (SELECT jobId FROM process_jobs)")
    suspend fun deleteOrphaned(): Int
}

@Dao
interface ProcessActivityLogDao {
    @Query("SELECT * FROM process_activity_logs ORDER BY timestampUtcMs DESC, id DESC LIMIT 1000")
    fun observeRecent(): Flow<List<ProcessActivityLogEntity>>

    @Query("SELECT * FROM process_activity_logs WHERE jobId = :jobId ORDER BY timestampUtcMs ASC, id ASC")
    fun observeByJobId(jobId: String): Flow<List<ProcessActivityLogEntity>>

    @Query("SELECT * FROM process_activity_logs ORDER BY timestampUtcMs DESC, id DESC LIMIT :limit")
    suspend fun getRecentOnce(limit: Int = 2000): List<ProcessActivityLogEntity>

    @Query("SELECT * FROM process_activity_logs WHERE jobId = :jobId ORDER BY timestampUtcMs ASC, id ASC")
    suspend fun getByJobIdOnce(jobId: String): List<ProcessActivityLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: ProcessActivityLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<ProcessActivityLogEntity>)

    @Query(
        """
        DELETE FROM process_activity_logs
        WHERE timestampUtcMs < :cutoffUtcMs
          AND jobId NOT IN (
              SELECT jobId FROM process_jobs
              WHERE status IN ('QUEUED', 'RUNNING', 'PAUSE_REQUESTED', 'PAUSED', 'CANCEL_REQUESTED', 'CANCELLING', 'WAITING_FOR_USER', 'NEEDS_ATTENTION')
          )
        """,
    )
    suspend fun deleteOlderThanPreservingUnfinished(cutoffUtcMs: Long): Int

    @Query(
        """
        DELETE FROM process_activity_logs
        WHERE jobId NOT IN (
            SELECT jobId FROM process_jobs
            WHERE status IN ('QUEUED', 'RUNNING', 'PAUSE_REQUESTED', 'PAUSED', 'CANCEL_REQUESTED', 'CANCELLING', 'NEEDS_ATTENTION')
        )
        """,
    )
    suspend fun clearFinishedLogs(): Int
}


