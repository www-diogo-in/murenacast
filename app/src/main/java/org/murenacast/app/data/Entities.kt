package org.murenacast.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "podcasts")
data class PodcastEntity(
    @PrimaryKey val feedUrl: String,
    val title: String,
    val author: String = "",
    val description: String = "",
    val artworkUrl: String = "",
    val autoDownload: Boolean = true,
    val addedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "episodes")
data class EpisodeEntity(
    @PrimaryKey val guid: String,
    val feedUrl: String,
    val podcastTitle: String,
    val title: String,
    val description: String = "",
    val audioUrl: String,
    val artworkUrl: String = "",
    val publishedAtMillis: Long,
    val durationSeconds: Long = 0L,
    val localFilePath: String? = null,
    val downloadedAtMillis: Long? = null,
    val isAutoDownloaded: Boolean = false,
    val isPlayed: Boolean = false,
    val playbackPositionMs: Long = 0L
)
