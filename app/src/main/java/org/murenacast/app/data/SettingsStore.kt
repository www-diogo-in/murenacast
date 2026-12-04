package org.murenacast.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "murenacast_settings")

enum class EpisodeFilter(val label: String) {
    NOT_PLAYED("Not Played"),
    ALL("All"),
    DOWNLOADED("Downloaded")
}

data class AppSettings(
    val allowCellularDownloads: Boolean = true,
    val nightlyHour: Int = 2,
    val nightlyMinute: Int = 0,
    val deleteAfterListen: Boolean = true,
    val autoDeleteDays: Int = 30,
    val defaultEpisodeFilter: EpisodeFilter = EpisodeFilter.NOT_PLAYED
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val ALLOW_CELLULAR = booleanPreferencesKey("allow_cellular_downloads")
        val NIGHTLY_HOUR = intPreferencesKey("nightly_hour")
        val NIGHTLY_MINUTE = intPreferencesKey("nightly_minute")
        val DELETE_AFTER_LISTEN = booleanPreferencesKey("delete_after_listen")
        val AUTO_DELETE_DAYS = intPreferencesKey("auto_delete_days")
        val DEFAULT_EPISODE_FILTER = stringPreferencesKey("default_episode_filter")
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
            defaultEpisodeFilter = filter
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
}
