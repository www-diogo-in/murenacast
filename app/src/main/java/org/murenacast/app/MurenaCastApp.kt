package org.murenacast.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.murenacast.app.data.SettingsStore
import org.murenacast.app.worker.NightlyScheduler

class MurenaCastApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            val settings = SettingsStore(this@MurenaCastApp).getSnapshot()
            NightlyScheduler.scheduleNightlySync(this@MurenaCastApp, settings)
        }
    }
}
