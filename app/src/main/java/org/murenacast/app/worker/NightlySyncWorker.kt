package org.murenacast.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import org.murenacast.app.data.PodcastRepository
import org.murenacast.app.data.SettingsStore

class NightlySyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = SettingsStore(applicationContext).getSnapshot()
        val repository = PodcastRepository(applicationContext)

        return try {
            repository.refreshAllFeeds()
            repository.downloadLatestForSubscribed(maxPerFeed = 2, isAuto = true)
            repository.cleanupExpiredAutoDownloads(maxAgeDays = settings.autoDeleteDays)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
