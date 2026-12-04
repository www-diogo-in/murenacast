package org.murenacast.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PodcastDao {
    @Query("SELECT * FROM podcasts ORDER BY title ASC")
    fun observePodcasts(): Flow<List<PodcastEntity>>

    @Query("SELECT * FROM podcasts")
    suspend fun getAllPodcasts(): List<PodcastEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(podcast: PodcastEntity)

    @Query("DELETE FROM podcasts WHERE feedUrl = :feedUrl")
    suspend fun deleteByFeedUrl(feedUrl: String)
}

@Dao
interface EpisodeDao {
    @Query("SELECT * FROM episodes ORDER BY publishedAtMillis DESC")
    fun observeAllEpisodes(): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes ORDER BY publishedAtMillis DESC")
    suspend fun getAllEpisodesOnce(): List<EpisodeEntity>

    @Query("SELECT * FROM episodes WHERE localFilePath IS NOT NULL ORDER BY downloadedAtMillis DESC")
    fun observeDownloadedEpisodes(): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes WHERE guid = :guid LIMIT 1")
    suspend fun getByGuid(guid: String): EpisodeEntity?

    @Query("SELECT * FROM episodes WHERE feedUrl = :feedUrl ORDER BY publishedAtMillis DESC")
    suspend fun getByFeedUrl(feedUrl: String): List<EpisodeEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(episodes: List<EpisodeEntity>)

    @Query("UPDATE episodes SET localFilePath = :path, downloadedAtMillis = :downloadedAt, isAutoDownloaded = :isAuto WHERE guid = :guid")
    suspend fun markDownloaded(guid: String, path: String, downloadedAt: Long, isAuto: Boolean)

    @Query("UPDATE episodes SET localFilePath = NULL, downloadedAtMillis = NULL WHERE guid = :guid")
    suspend fun clearDownload(guid: String)

    @Query("UPDATE episodes SET isPlayed = :played, playbackPositionMs = :positionMs WHERE guid = :guid")
    suspend fun updatePlayback(guid: String, played: Boolean, positionMs: Long)

    @Query("SELECT * FROM episodes WHERE localFilePath IS NOT NULL AND isAutoDownloaded = 1 AND downloadedAtMillis < :cutoffMillis")
    suspend fun getExpiredAutoDownloads(cutoffMillis: Long): List<EpisodeEntity>

    @Query("DELETE FROM episodes WHERE feedUrl = :feedUrl")
    suspend fun deleteByFeedUrl(feedUrl: String)
}
