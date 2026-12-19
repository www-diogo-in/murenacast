package org.murenacast.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore(name = "murenacast_settings")

enum class EpisodeFilter(val label: String) {
    NOT_PLAYED("Not Played"),
    ALL("All"),
    DOWNLOADED("Downloaded")
}

data class LastPlaybackState(
    val guid: String = "",
    val feedUrl: String = "",
    val title: String = "",
    val podcastTitle: String = "",
    val audioUrl: String = "",
    val artworkUrl: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
) {
    val isValid: Boolean get() = guid.isNotBlank() && audioUrl.isNotBlank()
}

data class AppSettings(
    val allowCellularDownloads: Boolean = true,
    val nightlyHour: Int = 2,
    val nightlyMinute: Int = 0,
    val deleteAfterListen: Boolean = true,
    val autoDeleteDays: Int = 30,
    val defaultEpisodeFilter: EpisodeFilter = EpisodeFilter.NOT_PLAYED,
    val playbackSpeed: Float = 1.0f
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val ALLOW_CELLULAR = booleanPreferencesKey("allow_cellular_downloads")
        val NIGHTLY_HOUR = intPreferencesKey("nightly_hour")
        val NIGHTLY_MINUTE = intPreferencesKey("nightly_minute")
        val DELETE_AFTER_LISTEN = booleanPreferencesKey("delete_after_listen")
        val AUTO_DELETE_DAYS = intPreferencesKey("auto_delete_days")
        val DEFAULT_EPISODE_FILTER = stringPreferencesKey("default_episode_filter")
        val LAST_PLAYBACK_JSON = stringPreferencesKey("last_playback_json")
        val EPISODE_POSITIONS_JSON = stringPreferencesKey("episode_positions_json")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val filterName = prefs[Keys.DEFAULT_EPISODE_FILTER] ?: EpisodeFilter.NOT_PLAYED.name
        val filter = runCatching { EpisodeFilter.valueOf(filterName) }.getOrDefault(EpisodeFilter.NOT_PLAYED)
        AppSettings(
            allowCellularDownloads = prefs[Keys.ALLOW_CELLULAR] ?: true,
            nightlyHour = prefs[Keys.NIGHTLY_HOUR] ?: 2,
            nightlyMinute = prefs[Keys.NIGHTLY_MINUTE] ?: 0,
            deleteAfterListen = prefs[Keys.DELETE_AFTER_LISTEN] ?: true,
            autoDeleteDays = prefs[Keys.AUTO_DELETE_DAYS] ?: 30,
            defaultEpisodeFilter = filter,
            playbackSpeed = prefs[Keys.PLAYBACK_SPEED] ?: 1.0f
        )
    }

    suspend fun getSnapshot(): AppSettings = settingsFlow.first()

    suspend fun setAllowCellularDownloads(allowed: Boolean) {
        context.dataStore.edit { it[Keys.ALLOW_CELLULAR] = allowed }
    }

    suspend fun setNightlyTime(hour: Int, minute: Int) {
        context.dataStore.edit {
            it[Keys.NIGHTLY_HOUR] = hour.coerceIn(0, 23)
            it[Keys.NIGHTLY_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun setDeleteAfterListen(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DELETE_AFTER_LISTEN] = enabled }
    }

    suspend fun setAutoDeleteDays(days: Int) {
        context.dataStore.edit { it[Keys.AUTO_DELETE_DAYS] = days.coerceAtLeast(1) }
    }

    suspend fun setDefaultEpisodeFilter(filter: EpisodeFilter) {
        context.dataStore.edit { it[Keys.DEFAULT_EPISODE_FILTER] = filter.name }
    }

    suspend fun setPlaybackSpeed(speed: Float) {
        context.dataStore.edit { it[Keys.PLAYBACK_SPEED] = speed.coerceIn(0.5f, 2.5f) }
    }

    suspend fun savePlaybackMemory(state: LastPlaybackState) {
        if (!state.isValid) return
        context.dataStore.edit { prefs ->
            val obj = JSONObject().apply {
                put("guid", state.guid)
                put("feedUrl", state.feedUrl)
                put("title", state.title)
                put("podcastTitle", state.podcastTitle)
                put("audioUrl", state.audioUrl)
                put("artworkUrl", state.artworkUrl)
                put("positionMs", state.positionMs)
                put("durationMs", state.durationMs)
            }
            prefs[Keys.LAST_PLAYBACK_JSON] = obj.toString()

            val posMap = runCatching {
                JSONObject(prefs[Keys.EPISODE_POSITIONS_JSON] ?: "{}")
            }.getOrElse { JSONObject() }
            posMap.put(state.guid, state.positionMs)
            prefs[Keys.EPISODE_POSITIONS_JSON] = posMap.toString()
        }
    }

    suspend fun clearLastPlayback() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.LAST_PLAYBACK_JSON)
        }
    }

    suspend fun getLastPlaybackMemory(): LastPlaybackState? {
        val raw = context.dataStore.data.first()[Keys.LAST_PLAYBACK_JSON] ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            LastPlaybackState(
                guid = obj.optString("guid", ""),
                feedUrl = obj.optString("feedUrl", ""),
                title = obj.optString("title", ""),
                podcastTitle = obj.optString("podcastTitle", ""),
                audioUrl = obj.optString("audioUrl", ""),
                artworkUrl = obj.optString("artworkUrl", ""),
                positionMs = obj.optLong("positionMs", 0L),
                durationMs = obj.optLong("durationMs", 0L)
            ).takeIf { it.isValid }
        }.getOrNull()
    }

    suspend fun getSavedPosition(guid: String): Long {
        val raw = context.dataStore.data.first()[Keys.EPISODE_POSITIONS_JSON] ?: return 0L
        return runCatching {
            JSONObject(raw).optLong(guid, 0L)
        }.getOrDefault(0L)
    }

    suspend fun clearSavedPosition(guid: String) {
        context.dataStore.edit { prefs ->
            val posMap = runCatching {
                JSONObject(prefs[Keys.EPISODE_POSITIONS_JSON] ?: "{}")
            }.getOrElse { JSONObject() }
            posMap.remove(guid)
            prefs[Keys.EPISODE_POSITIONS_JSON] = posMap.toString()
        }
    }
}
