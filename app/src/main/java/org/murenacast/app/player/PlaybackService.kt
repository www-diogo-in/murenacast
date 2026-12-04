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
import org.murenacast.app.data.PodcastRepository
import org.murenacast.app.data.SettingsStore
import java.io.File

data class PlayerUiState(
    val currentEpisode: EpisodeEntity? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

private fun EpisodeEntity.toMediaItem(): MediaItem {
    val uri = localFilePath
        ?.takeIf { File(it).exists() }
        ?.let { Uri.fromFile(File(it)) }
        ?: Uri.parse(audioUrl)

    val extras = Bundle().apply {
        putString("guid", guid)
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

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @UnstableApi
    override fun onCreate() {
        super.onCreate()
        val repository = PodcastRepository(applicationContext)
        val settingsStore = SettingsStore(applicationContext)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
            .build()

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(15_000L)
            .setSeekForwardIncrementMs(15_000L)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val guid = player.currentMediaItem?.mediaId ?: return
                if (!isPlaying) {
                    val pos = player.currentPosition
                    serviceScope.launch { repository.updatePlaybackPosition(guid, pos) }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    val guid = player.currentMediaItem?.mediaId ?: return
                    serviceScope.launch {
                        val settings = settingsStore.getSnapshot()
                        repository.markEpisodePlayedAndMaybeDelete(
                            guid = guid,
                            deleteAfterListen = settings.deleteAfterListen
                        )
                        val nextEpisode = repository.getNextUnplayedEpisode(afterGuid = guid)
                        if (nextEpisode != null) {
                            player.setMediaItem(nextEpisode.toMediaItem())
                            player.prepare()
                            if (nextEpisode.playbackPositionMs > 0L) {
                                player.seekTo(nextEpisode.playbackPositionMs)
                            }
                            player.play()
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

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivityIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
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
            syncStateFromController(controller)
        }, ContextCompat.getMainExecutor(context))
    }

    private fun attachControllerListener(controller: MediaController) {
        controller.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val guid = mediaItem?.mediaId ?: return
                scope.launch {
                    val episode = repository.getEpisodeByGuid(guid)
                    _uiState.value = _uiState.value.copy(
                        currentEpisode = episode ?: _uiState.value.currentEpisode,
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
        val guid = controller.currentMediaItem?.mediaId
        if (guid != null && _uiState.value.currentEpisode?.guid != guid) {
            scope.launch {
                val ep = repository.getEpisodeByGuid(guid)
                if (ep != null) {
                    _uiState.value = _uiState.value.copy(currentEpisode = ep)
                }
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
        controller.setMediaItem(episode.toMediaItem())
        controller.prepare()
        if (episode.playbackPositionMs > 0L) {
            controller.seekTo(episode.playbackPositionMs)
        }
        controller.play()
        _uiState.value = PlayerUiState(
            currentEpisode = episode,
            isPlaying = true,
            positionMs = episode.playbackPositionMs,
            durationMs = (episode.durationSeconds * 1000L).coerceAtLeast(0L)
        )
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
        controller.seekTo(positionMs.coerceAtLeast(0L))
        _uiState.value = _uiState.value.copy(positionMs = positionMs.coerceAtLeast(0L))
    }

    fun seekForward15s() {
        mediaController?.seekForward()
    }

    fun seekBack15s() {
        mediaController?.seekBack()
    }

    fun release() {
        stopProgressPolling()
        mediaController?.release()
        mediaController = null
    }
}
