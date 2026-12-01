package org.murenacast.app.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.murenacast.app.data.EpisodeEntity
import org.murenacast.app.data.PodcastRepository
import org.murenacast.app.data.SettingsStore
import java.io.File

data class PlayerUiState(
    val currentEpisode: EpisodeEntity? = null,
    val isPlaying: Boolean = false
)

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this).build()
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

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
    private val context: Context,
    private val repository: PodcastRepository,
    private val settingsStore: SettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val exoPlayer: ExoPlayer = ExoPlayer.Builder(context).build()

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    init {
        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.value = _uiState.value.copy(isPlaying = isPlaying)
                val ep = _uiState.value.currentEpisode ?: return
                if (!isPlaying) {
                    val pos = exoPlayer.currentPosition
                    scope.launch { repository.updatePlaybackPosition(ep.guid, pos) }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    val finished = _uiState.value.currentEpisode ?: return
                    scope.launch {
                        val settings = settingsStore.getSnapshot()
                        repository.markEpisodePlayedAndMaybeDelete(
                            guid = finished.guid,
                            deleteAfterListen = settings.deleteAfterListen
                        )
                        _uiState.value = PlayerUiState()
                    }
                }
            }
        })
    }

    fun playEpisode(episode: EpisodeEntity) {
        val uri = episode.localFilePath
            ?.takeIf { File(it).exists() }
            ?.let { Uri.fromFile(File(it)) }
            ?: Uri.parse(episode.audioUrl)

        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(episode.title)
                    .setArtist(episode.podcastTitle)
                    .build()
            )
            .build()

        exoPlayer.setMediaItem(mediaItem)
        exoPlayer.prepare()
        if (episode.playbackPositionMs > 0L) {
            exoPlayer.seekTo(episode.playbackPositionMs)
        }
        exoPlayer.playWhenReady = true
        _uiState.value = PlayerUiState(currentEpisode = episode, isPlaying = true)
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            exoPlayer.play()
        }
    }

    fun seekForward30s() {
        exoPlayer.seekTo((exoPlayer.currentPosition + 30_000L).coerceAtMost(exoPlayer.duration.coerceAtLeast(0L)))
    }

    fun seekBack15s() {
        exoPlayer.seekTo((exoPlayer.currentPosition - 15_000L).coerceAtLeast(0L))
    }

    fun release() {
        exoPlayer.release()
    }
}
