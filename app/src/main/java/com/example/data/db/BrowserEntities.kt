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


