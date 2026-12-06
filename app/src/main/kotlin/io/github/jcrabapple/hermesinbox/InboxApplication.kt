package io.github.jcrabapple.hermesinbox

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import io.github.jcrabapple.hermesinbox.di.AppContainer
import io.github.jcrabapple.hermesinbox.push.NotificationChannels
import io.github.jcrabapple.hermesinbox.sync.InboxWorkers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class InboxApplication : Application(), Configuration.Provider {
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var container: AppContainer
        internal set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(container.workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this, appScope)
        NotificationChannels.registerAll(this)
        InboxWorkers.schedulePeriodicReconcile(this)

        // Foreground-only SSE: open on ON_START, close immediately on ON_STOP (zero FGS drain).
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                container.syncCoordinator.startForegroundSse()
                appScope.launch { container.syncCoordinator.syncAll(postMissedNotifications = false) }
            }

            override fun onStop(owner: LifecycleOwner) {
                container.syncCoordinator.stopForegroundSse()
            }
        })
    }
}
