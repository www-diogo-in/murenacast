package org.murenacast.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.murenacast.app.network.ParsedFeed
import org.murenacast.app.network.PodcastSearchClient
import org.murenacast.app.network.PodcastSearchResult
import org.murenacast.app.network.RssParser
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class PodcastRepository(
    private val context: Context,
    private val db: AppDatabase = AppDatabase.get(context),
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
) {
    private val podcastDao = db.podcastDao()
    private val episodeDao = db.episodeDao()
    private val searchClient = PodcastSearchClient(httpClient)

    val podcastsFlow = podcastDao.observePodcasts()
    val episodesFlow = episodeDao.observeAllEpisodes()

    private val downloadDir: File
        get() = File(context.filesDir, "episodes").apply { mkdirs() }

    suspend fun searchDirectory(query: String): List<PodcastSearchResult> {
        return searchClient.search(query)
    }

    suspend fun fetchFeedPreview(feedUrl: String): Result<ParsedFeed> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = feedUrl.trim()
            val request = Request.Builder().url(normalizedUrl).build()
            httpClient.newCall(request).execute().use { response ->
                require(response.isSuccessful) { "HTTP ${response.code} fetching feed" }
                val stream = response.body?.byteStream() ?: error("Empty RSS response")
                RssParser.parse(normalizedUrl, stream)
            }
        }
    }

    suspend fun subscribeByRss(feedUrl: String): Result<PodcastEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = feedUrl.trim()
            val request = Request.Builder().url(normalizedUrl).build()
            httpClient.newCall(request).execute().use { response ->
                require(response.isSuccessful) { "HTTP ${response.code} fetching feed" }
                val stream = response.body?.byteStream() ?: error("Empty RSS response")
                val parsed = RssParser.parse(normalizedUrl, stream)
                podcastDao.upsert(parsed.podcast)
                episodeDao.insertAllIgnore(parsed.episodes)
                parsed.podcast
            }
        }
    }

    suspend fun unsubscribe(feedUrl: String) = withContext(Dispatchers.IO) {
        val episodes = episodeDao.getByFeedUrl(feedUrl)
        episodes.forEach { ep ->
            ep.localFilePath?.let { File(it).delete() }
        }
        episodeDao.deleteByFeedUrl(feedUrl)
        podcastDao.deleteByFeedUrl(feedUrl)
    }

    suspend fun refreshAllFeeds(): Int = withContext(Dispatchers.IO) {
        val podcasts = podcastDao.getAllPodcasts()
        var newEpisodes = 0
        for (podcast in podcasts) {
            runCatching {
                val request = Request.Builder().url(podcast.feedUrl).build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val stream = response.body?.byteStream() ?: return@use
                    val parsed = RssParser.parse(podcast.feedUrl, stream)
                    val before = episodeDao.getByFeedUrl(podcast.feedUrl).size
                    episodeDao.insertAllIgnore(parsed.episodes)
                    val after = episodeDao.getByFeedUrl(podcast.feedUrl).size
                    newEpisodes += (after - before).coerceAtLeast(0)
                }
            }
        }
        newEpisodes
    }

    suspend fun downloadLatestForSubscribed(maxPerFeed: Int = 2, isAuto: Boolean = true): Int = withContext(Dispatchers.IO) {
        val podcasts = podcastDao.getAllPodcasts().filter { it.autoDownload }
        var downloadedCount = 0
        for (podcast in podcasts) {
            val candidates = episodeDao.getByFeedUrl(podcast.feedUrl)
                .filter { !it.isPlayed && it.localFilePath == null }
                .take(maxPerFeed)
            for (episode in candidates) {
                if (downloadEpisode(episode, isAuto = isAuto).isSuccess) {
                    downloadedCount++
                }
            }
        }
        downloadedCount
    }

    suspend fun downloadEpisode(episode: EpisodeEntity, isAuto: Boolean = false): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val ext = if (episode.audioUrl.contains(".m4a", ignoreCase = true)) "m4a" else "mp3"
            val file = File(downloadDir, "${sha256(episode.guid)}.$ext")
            val request = Request.Builder().url(episode.audioUrl).build()
            httpClient.newCall(request).execute().use { response ->
                require(response.isSuccessful) { "HTTP ${response.code} downloading episode" }
                val body = response.body ?: error("Empty audio body")
                file.outputStream().use { out ->
                    body.byteStream().copyTo(out)
                }
            }
            episodeDao.markDownloaded(
                guid = episode.guid,
                path = file.absolutePath,
                downloadedAt = System.currentTimeMillis(),
                isAuto = isAuto
            )
            file
        }
    }

    suspend fun deleteDownloadedEpisode(guid: String) = withContext(Dispatchers.IO) {
        val episode = episodeDao.getByGuid(guid) ?: return@withContext
        episode.localFilePath?.let { File(it).delete() }
        episodeDao.clearDownload(guid)
    }

    suspend fun markEpisodePlayedAndMaybeDelete(guid: String, deleteAfterListen: Boolean) = withContext(Dispatchers.IO) {
        episodeDao.updatePlayback(guid = guid, played = true, positionMs = 0L)
        if (deleteAfterListen) {
            deleteDownloadedEpisode(guid)
        }
    }

    suspend fun updatePlaybackPosition(guid: String, positionMs: Long) = withContext(Dispatchers.IO) {
        val ep = episodeDao.getByGuid(guid) ?: return@withContext
        episodeDao.updatePlayback(guid = guid, played = ep.isPlayed, positionMs = positionMs)
    }

    suspend fun cleanupExpiredAutoDownloads(maxAgeDays: Int): Int = withContext(Dispatchers.IO) {
        val cutoffMillis = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(maxAgeDays.toLong())
        val expired = episodeDao.getExpiredAutoDownloads(cutoffMillis)
        for (ep in expired) {
            ep.localFilePath?.let { File(it).delete() }
            episodeDao.clearDownload(ep.guid)
        }
        expired.size
    }

    suspend fun getEpisodeByGuid(guid: String): EpisodeEntity? = withContext(Dispatchers.IO) {
        episodeDao.getByGuid(guid)
    }

    suspend fun getNextUnplayedEpisode(afterGuid: String): EpisodeEntity? = withContext(Dispatchers.IO) {
        val all = episodeDao.getAllEpisodesOnce()
        val currentIndex = all.indexOfFirst { it.guid == afterGuid }
        val orderedAfter = if (currentIndex >= 0) {
            all.drop(currentIndex + 1) + all.take(currentIndex)
        } else {
            all
        }
        val unplayed = orderedAfter.filter { !it.isPlayed && it.guid != afterGuid }
        val nextDownloaded = unplayed.firstOrNull { ep ->
            ep.localFilePath != null && File(ep.localFilePath).exists()
        }
        nextDownloaded ?: unplayed.firstOrNull()
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }.take(32)
    }
}
