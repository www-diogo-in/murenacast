package org.murenacast.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.murenacast.app.data.AppSettings
import org.murenacast.app.data.EpisodeEntity
import org.murenacast.app.data.EpisodeFilter
import org.murenacast.app.data.PodcastEntity
import org.murenacast.app.data.PodcastRepository
import org.murenacast.app.data.SettingsStore
import org.murenacast.app.network.ParsedFeed
import org.murenacast.app.network.PodcastSearchResult
import org.murenacast.app.player.PlayerController
import org.murenacast.app.worker.NightlyScheduler

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = PodcastRepository(application)
    private val settingsStore = SettingsStore(application)
    val playerController = PlayerController(application)

    val podcasts: StateFlow<List<PodcastEntity>> = repository.podcastsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val episodes: StateFlow<List<EpisodeEntity>> = repository.episodesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AppSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    private val _searchResults = MutableStateFlow<List<PodcastSearchResult>>(emptyList())
    val searchResults: StateFlow<List<PodcastSearchResult>> = _searchResults.asStateFlow()

    private val _previewFeed = MutableStateFlow<ParsedFeed?>(null)
    val previewFeed: StateFlow<ParsedFeed?> = _previewFeed.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    fun searchDirectory(query: String) {
        viewModelScope.launch {
            _isBusy.value = true
            _previewFeed.value = null
            _searchResults.value = repository.searchDirectory(query)
            _isBusy.value = false
        }
    }

    fun viewShow(feedUrl: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.fetchFeedPreview(feedUrl)
            result.onSuccess { _previewFeed.value = it }
            result.onFailure { _statusMessage.value = "Failed to load show: ${it.message}" }
            _isBusy.value = false
        }
    }

    fun clearPreview() {
        _previewFeed.value = null
    }

    fun subscribeByRss(feedUrl: String) {
        if (feedUrl.isBlank()) return
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.subscribeByRss(feedUrl)
            _statusMessage.value = result.fold(
                onSuccess = { "Subscribed to ${it.title}" },
                onFailure = { "Failed: ${it.message}" }
            )
            _isBusy.value = false
        }
    }

    fun unsubscribe(feedUrl: String) {
        viewModelScope.launch {
            repository.unsubscribe(feedUrl)
            _statusMessage.value = "Unsubscribed"
        }
    }

    fun downloadEpisode(episode: EpisodeEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.downloadEpisode(episode, isAuto = false)
            _statusMessage.value = result.fold(
                onSuccess = { "Downloaded ${episode.title}" },
                onFailure = { "Download error: ${it.message}" }
            )
            _isBusy.value = false
        }
    }

    fun deleteDownload(guid: String) {
        viewModelScope.launch {
            repository.deleteDownloadedEpisode(guid)
            _statusMessage.value = "Deleted local file"
        }
    }

    fun markPlayed(guid: String) {
        viewModelScope.launch {
            val currentSettings = settings.value
            repository.markEpisodePlayedAndMaybeDelete(guid, currentSettings.deleteAfterListen)
        }
    }

    fun syncNow() {
        NightlyScheduler.triggerImmediateSync(getApplication(), settings.value.allowCellularDownloads)
        _statusMessage.value = "Background sync queued"
    }

    fun runCleanupNow() {
        viewModelScope.launch {
            val deleted = repository.cleanupExpiredAutoDownloads(settings.value.autoDeleteDays)
            _statusMessage.value = "Cleaned up $deleted expired auto-downloaded episode(s)"
        }
    }

    fun setAllowCellular(allowed: Boolean) {
        viewModelScope.launch {
            settingsStore.setAllowCellularDownloads(allowed)
            NightlyScheduler.scheduleNightlySync(getApplication(), settings.value.copy(allowCellularDownloads = allowed))
        }
    }

    fun setNightlyHour(hour: Int) {
        viewModelScope.launch {
            settingsStore.setNightlyTime(hour, 0)
            NightlyScheduler.scheduleNightlySync(getApplication(), settings.value.copy(nightlyHour = hour, nightlyMinute = 0))
        }
    }

    fun setDeleteAfterListen(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.setDeleteAfterListen(enabled)
        }
    }

    fun setAutoDeleteDays(days: Int) {
        viewModelScope.launch {
            settingsStore.setAutoDeleteDays(days)
        }
    }

    fun setDefaultEpisodeFilter(filter: EpisodeFilter) {
        viewModelScope.launch {
            settingsStore.setDefaultEpisodeFilter(filter)
        }
    }

    fun clearStatus() {
        _statusMessage.value = null
    }

    override fun onCleared() {
        super.onCleared()
        playerController.release()
    }
}
