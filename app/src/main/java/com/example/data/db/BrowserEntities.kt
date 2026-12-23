package com.example.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "tabs")
data class TabEntity(
    @PrimaryKey val id: Long,
    val url: String,
    val title: String,
    val isDesktopMode: Boolean = false,
    val position: Int = 0,
    val lastAccessedAt: Long = System.currentTimeMillis(),
    val savedStateBlob: ByteArray? = null,
    @ColumnInfo(defaultValue = "NULL") val groupId: Long? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as TabEntity
        return id == other.id &&
            url == other.url &&
            title == other.title &&
            isDesktopMode == other.isDesktopMode &&
            position == other.position &&
            lastAccessedAt == other.lastAccessedAt &&
            groupId == other.groupId &&
            savedStateBlob.contentEquals(other.savedStateBlob)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + url.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + isDesktopMode.hashCode()
        result = 31 * result + position
        result = 31 * result + lastAccessedAt.hashCode()
        result = 31 * result + (groupId?.hashCode() ?: 0)
        result = 31 * result + (savedStateBlob?.contentHashCode() ?: 0)
        return result
    }
}

@Entity(tableName = "tab_groups")
data class TabGroupEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val isExpanded: Boolean = true,
    val position: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "bookmarks",
    indices = [Index(value = ["url"], unique = true)],
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "history",
    indices = [Index(value = ["visitedAt"])],
)
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "site_settings")
data class SiteSettingEntity(
    @PrimaryKey val host: String,
    val adBlockEnabled: Boolean,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val downloadManagerId: Long,
    val fileName: String,
    val url: String,
    val mimeType: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "series_presets")
data class SeriesPresetEntity(
    @PrimaryKey val seriesName: String,
    val tags: String = "",
    val genre: String = "",
    val seriesGroup: String = "",
    val languageIso: String = "th",
    val rightToLeft: Boolean = true,
    val writer: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "manga_tags")
data class MangaTagEntity(
    @PrimaryKey val tag: String,
    val lastUsedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "reading_progress")
data class ReadingProgressEntity(
    @PrimaryKey val chapterKey: String,
    val lastPageIndex: Int = 0,
    val totalPages: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "custom_block_rules",
    indices = [Index(value = ["siteHost"])],
)
data class CustomBlockRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val siteHost: String,
    val pattern: String,
    val isHostRule: Boolean,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "process_jobs",
    indices = [
        Index(value = ["status"]),
        Index(value = ["createdAtUtcMs"]),
        Index(value = ["jobType"]),
    ],
)
data class ProcessJobEntity(
    @PrimaryKey val jobId: String,
    val jobType: String,
    val displayName: String,
    val description: String = "",
    val sourceLocation: String = "",
    val destinationLocation: String = "",
    val createdAtUtcMs: Long,
    val startedAtUtcMs: Long = 0L,
    val updatedAtUtcMs: Long,
    val completedAtUtcMs: Long = 0L,
    val status: String,
    val currentStage: String = "",
    val progressPercent: Int? = null,
    val completedItems: Int = 0,
    val totalItems: Int = 0,
    val failedItems: Int = 0,
    val skippedItems: Int = 0,
    val warningItems: Int = 0,
    val currentFile: String = "",
    val errorMessage: String = "",
    val supportsPause: Boolean = false,
    val cancelRequested: Boolean = false,
    val isDestructive: Boolean = false,
    val checkpointJson: String = "",
    val retryPayloadJson: String = "",
    val dedupeKey: String = "",
)

@Entity(
    tableName = "process_workflow_steps",
    primaryKeys = ["jobId", "stepKey"],
    indices = [
        Index(value = ["jobId"]),
        Index(value = ["jobId", "orderIndex"]),
    ],
)
data class ProcessWorkflowStepEntity(
    val jobId: String,
    val stepKey: String,
    val orderIndex: Int,
    val title: String,
    val description: String = "",
    val status: String,
    val requiresUserAction: Boolean = false,
    val updatedAtUtcMs: Long,
    val checkpointJson: String = "",
)

@Entity(
    tableName = "process_activity_logs",
    indices = [
        Index(value = ["jobId"]),
        Index(value = ["timestampUtcMs"]),
        Index(value = ["severity"]),
        Index(value = ["operationType"]),
    ],
)
data class ProcessActivityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: String = "",
    val timestampUtcMs: Long,
    val operationType: String,
    val category: String,
    val severity: String,
    val sourceRef: String = "",
    val destinationRef: String = "",
    val fileName: String = "",
    val description: String,
    val result: String = "",
    val technicalDetails: String = "",
)


