package org.murenacast.app.player

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.murenacast.app.MainActivity
import org.murenacast.app.data.EpisodeEntity
import org.murenacast.app.data.LastPlaybackState
import org.murenacast.app.data.PodcastRepository
import org.murenacast.app.data.SettingsStore
import java.io.File

data class PlayerUiState(
    val currentEpisode: EpisodeEntity? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f
)

private fun EpisodeEntity.toMediaItem(streamOnly: Boolean = false): MediaItem {
    val uri = if (!streamOnly) {
        localFilePath
            ?.takeIf { File(it).exists() }
            ?.let { Uri.fromFile(File(it)) }
            ?: Uri.parse(audioUrl)
    } else {
        Uri.parse(audioUrl)
    }

    val extras = Bundle().apply {
        putString("guid", guid)
        putString("feedUrl", feedUrl)
        putString("audioUrl", audioUrl)
        putBoolean("streamOnly", streamOnly)
    }

    return MediaItem.Builder()
        .setMediaId(guid)
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(podcastTitle)
                .setArtworkUri(artworkUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) })
                .setExtras(extras)
                .build()
        )
        .build()
}

private fun LastPlaybackState.toMediaItem(): MediaItem {
    val extras = Bundle().apply {
        putString("guid", guid)
        putString("feedUrl", feedUrl)
        putString("audioUrl", audioUrl)
        putBoolean("streamOnly", false)
    }
    return MediaItem.Builder()
        .setMediaId(guid)
        .setUri(Uri.parse(audioUrl))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(podcastTitle)
                .setArtworkUri(artworkUrl.takeIf { it.isNotBlank() }?.let { Uri.parse(it) })
                .setExtras(extras)
                .build()
        )
        .build()
}

private fun MediaItem.toDisplayEpisode(): EpisodeEntity {
    val extras = mediaMetadata.extras
    return EpisodeEntity(
        guid = mediaId,
        feedUrl = extras?.getString("feedUrl").orEmpty(),
        podcastTitle = mediaMetadata.artist?.toString().orEmpty(),
        title = mediaMetadata.title?.toString().orEmpty(),
        audioUrl = extras?.getString("audioUrl").orEmpty(),
        artworkUrl = mediaMetadata.artworkUri?.toString().orEmpty(),
        publishedAtMillis = 0L
    )
}

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private lateinit var player: ExoPlayer
    private lateinit var repository: PodcastRepository
    private lateinit var settingsStore: SettingsStore
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var memorySaveJob: Job? = null

    @UnstableApi
    override fun onCreate() {
        super.onCreate()
        repository = PodcastRepository(applicationContext)
        settingsStore = SettingsStore(applicationContext)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(15_000L)
            .setSeekForwardIncrementMs(15_000L)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    startMemorySaver()
                } else {
                    memorySaveJob?.cancel()
                    persistCurrentPosition()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                persistCurrentPosition()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    val finishedItem = player.currentMediaItem ?: return
                    val guid = finishedItem.mediaId
                    val isStreamOnly = finishedItem.mediaMetadata.extras?.getBoolean("streamOnly") == true

                    serviceScope.launch {
                        settingsStore.clearSavedPosition(guid)
                        if (isStreamOnly) {
                            if (!player.hasNextMediaItem()) {
                                settingsStore.clearLastPlayback()
                            }
                        } else {
                            val settings = settingsStore.getSnapshot()
                            repository.markEpisodePlayedAndMaybeDelete(
                                guid = guid,
                                deleteAfterListen = settings.deleteAfterListen
                            )
                            val nextEpisode = repository.getNextUnplayedEpisode(afterGuid = guid)
                            if (nextEpisode != null) {
                                player.setMediaItem(nextEpisode.toMediaItem())
                                player.prepare()
                                val savedPos = maxOf(
                                    nextEpisode.playbackPositionMs,
                                    settingsStore.getSavedPosition(nextEpisode.guid)
                                )
                                if (savedPos > 0L) {
                                    player.seekTo(savedPos)
                                }
                                player.play()
                            } else {
                                settingsStore.clearLastPlayback()
                            }
                        }
                    }
                }
            }
        })

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val sessionPlayer = object : ForwardingPlayer(player) {
            override fun getAvailableCommands(): Player.Commands {
                return super.getAvailableCommands().buildUpon()
                    .addAll(
                        Player.COMMAND_SEEK_TO_NEXT,
                        Player.COMMAND_SEEK_TO_PREVIOUS,
                        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                        Player.COMMAND_SEEK_BACK,
                        Player.COMMAND_SEEK_FORWARD
                    )
                    .build()
            }

            override fun hasNextMediaItem(): Boolean = true
            override fun hasPreviousMediaItem(): Boolean = true

            override fun seekToNext() {
                super.seekForward()
            }

            override fun seekToNextMediaItem() {
                super.seekForward()
            }

            override fun seekToPrevious() {
                super.seekBack()
            }

            override fun seekToPreviousMediaItem() {
                super.seekBack()
            }
        }

        mediaSession = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(sessionActivityIntent)
            .build()
    }

    private fun startMemorySaver() {
        memorySaveJob?.cancel()
        memorySaveJob = serviceScope.launch {
            while (isActive) {
                persistCurrentPosition()
                delay(5000L)
            }
        }
    }

    private fun persistCurrentPosition() {
        val item = player.currentMediaItem ?: return
        val guid = item.mediaId
        if (guid.isBlank()) return
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(0L)
        val extras = item.mediaMetadata.extras

        val memory = LastPlaybackState(
            guid = guid,
            feedUrl = extras?.getString("feedUrl").orEmpty(),
            title = item.mediaMetadata.title?.toString().orEmpty(),
            podcastTitle = item.mediaMetadata.artist?.toString().orEmpty(),
            audioUrl = extras?.getString("audioUrl").orEmpty(),
            artworkUrl = item.mediaMetadata.artworkUri?.toString().orEmpty(),
            positionMs = pos,
            durationMs = dur
        )

        serviceScope.launch {
            settingsStore.savePlaybackMemory(memory)
            repository.updatePlaybackPosition(guid, pos)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        persistCurrentPosition()
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        memorySaveJob?.cancel()
        persistCurrentPosition()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}

class PlayerController(
    private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val repository = PodcastRepository(context.applicationContext)
    private val settingsStore = SettingsStore(context.applicationContext)
    private var mediaController: MediaController? = null
    private var progressJob: Job? = null

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    init {
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture.addListener({
            val controller = runCatching { controllerFuture.get() }.getOrNull() ?: return@addListener
            mediaController = controller
            attachControllerListener(controller)
            restoreOrSyncController(controller)
        }, ContextCompat.getMainExecutor(context))
    }

    private fun restoreOrSyncController(controller: MediaController) {
        if (controller.mediaItemCount > 0) {
            syncStateFromController(controller)
            return
        }
        scope.launch {
            val savedSpeed = settingsStore.getSnapshot().playbackSpeed
            controller.setPlaybackSpeed(savedSpeed)
            _uiState.value = _uiState.value.copy(playbackSpeed = savedSpeed)

            val memory = settingsStore.getLastPlaybackMemory() ?: return@launch
            val savedEpisode = repository.getEpisodeByGuid(memory.guid)
            val mediaItem = savedEpisode?.toMediaItem() ?: memory.toMediaItem()
            val displayEpisode = savedEpisode ?: mediaItem.toDisplayEpisode()

            controller.setMediaItem(mediaItem)
            controller.prepare()
            if (memory.positionMs > 0L) {
                controller.seekTo(memory.positionMs)
            }
            controller.pause()

            _uiState.value = PlayerUiState(
                currentEpisode = displayEpisode,
                isPlaying = false,
                positionMs = memory.positionMs,
                durationMs = memory.durationMs,
                playbackSpeed = savedSpeed
            )
        }
    }

    private fun attachControllerListener(controller: MediaController) {
        controller.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val item = mediaItem ?: return
                scope.launch {
                    val episode = repository.getEpisodeByGuid(item.mediaId) ?: item.toDisplayEpisode()
                    _uiState.value = _uiState.value.copy(
                        currentEpisode = episode,
                        positionMs = controller.currentPosition.coerceAtLeast(0L),
                        durationMs = controller.duration.coerceAtLeast(0L)
                    )
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.value = _uiState.value.copy(
                    isPlaying = isPlaying,
                    positionMs = controller.currentPosition.coerceAtLeast(0L),
                    durationMs = controller.duration.coerceAtLeast(0L)
                )
                if (isPlaying) startProgressPolling(controller) else stopProgressPolling()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && !controller.hasNextMediaItem()) {
                    scope.launch {
                        delay(400L)
                        if (controller.playbackState == Player.STATE_ENDED && !controller.isPlaying) {
                            stopProgressPolling()
                            _uiState.value = PlayerUiState()
                        }
                    }
                } else {
                    syncStateFromController(controller)
                }
            }
        })
        if (controller.isPlaying) {
            startProgressPolling(controller)
        }
    }

    private fun syncStateFromController(controller: MediaController) {
        val item = controller.currentMediaItem
        if (item != null && _uiState.value.currentEpisode?.guid != item.mediaId) {
            scope.launch {
                val ep = repository.getEpisodeByGuid(item.mediaId) ?: item.toDisplayEpisode()
                _uiState.value = _uiState.value.copy(currentEpisode = ep)
            }
        }
        _uiState.value = _uiState.value.copy(
            isPlaying = controller.isPlaying,
            positionMs = controller.currentPosition.coerceAtLeast(0L),
            durationMs = controller.duration.coerceAtLeast(0L)
        )
    }

    private fun startProgressPolling(controller: MediaController) {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                _uiState.value = _uiState.value.copy(
                    positionMs = controller.currentPosition.coerceAtLeast(0L),
                    durationMs = controller.duration.coerceAtLeast(0L)
                )
                delay(500L)
            }
        }
    }

    private fun stopProgressPolling() {
        progressJob?.cancel()
        progressJob = null
    }

    fun playEpisode(episode: EpisodeEntity) {
        val controller = mediaController ?: return
        scope.launch {
            val savedPos = maxOf(
                episode.playbackPositionMs,
                settingsStore.getSavedPosition(episode.guid)
            )
            controller.setMediaItem(episode.toMediaItem(streamOnly = false))
            controller.prepare()
            if (savedPos > 0L) {
                controller.seekTo(savedPos)
            }
            controller.play()
            _uiState.value = PlayerUiState(
                currentEpisode = episode,
                isPlaying = true,
                positionMs = savedPos,
                durationMs = (episode.durationSeconds * 1000L).coerceAtLeast(0L),
                playbackSpeed = _uiState.value.playbackSpeed
            )
        }
    }

    fun playStreamQueue(episodes: List<EpisodeEntity>, startIndex: Int) {
        val controller = mediaController ?: return
        val queue = episodes.drop(startIndex.coerceAtLeast(0))
        if (queue.isEmpty()) return
        val first = queue.first()
        scope.launch {
            val savedPos = maxOf(
                first.playbackPositionMs,
                settingsStore.getSavedPosition(first.guid)
            )
            val items = queue.map { it.toMediaItem(streamOnly = true) }
            controller.setMediaItems(items, 0, savedPos)
            controller.prepare()
            controller.play()
            _uiState.value = PlayerUiState(
                currentEpisode = first,
                isPlaying = true,
                positionMs = savedPos,
                durationMs = (first.durationSeconds * 1000L).coerceAtLeast(0L),
                playbackSpeed = _uiState.value.playbackSpeed
            )
        }
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            controller.pause()
        } else {
            controller.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        val pos = positionMs.coerceAtLeast(0L)
        controller.seekTo(pos)
        _uiState.value = _uiState.value.copy(positionMs = pos)
        val ep = _uiState.value.currentEpisode ?: return
        scope.launch {
            settingsStore.savePlaybackMemory(
                LastPlaybackState(
                    guid = ep.guid,
                    feedUrl = ep.feedUrl,
                    title = ep.title,
                    podcastTitle = ep.podcastTitle,
                    audioUrl = ep.audioUrl,
                    artworkUrl = ep.artworkUrl,
                    positionMs = pos,
                    durationMs = _uiState.value.durationMs
                )
            )
            repository.updatePlaybackPosition(ep.guid, pos)
        }
    }

    fun seekForward15s() {
        mediaController?.seekForward()
    }

    fun seekBack15s() {
        mediaController?.seekBack()
    }

    fun cyclePlaybackSpeed() {
        val speeds = listOf(1.0f, 1.2f, 1.5f, 1.8f, 2.0f)
        val current = _uiState.value.playbackSpeed
        val next = speeds.firstOrNull { it > current + 0.05f } ?: speeds.first()
        mediaController?.setPlaybackSpeed(next)
        _uiState.value = _uiState.value.copy(playbackSpeed = next)
        scope.launch { settingsStore.setPlaybackSpeed(next) }
    }

    fun release() {
        stopProgressPolling()
        mediaController?.release()
        mediaController = null
    }
}
