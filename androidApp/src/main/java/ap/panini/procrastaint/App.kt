package ap.panini.procrastaint

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import ap.panini.procrastaint.data.database.TaskChangeObserver
import ap.panini.procrastaint.data.repositories.PreferenceRepository
import ap.panini.procrastaint.di.androidModule
import ap.panini.procrastaint.di.appModule
import ap.panini.procrastaint.notification.NotificationAlarmReceiver
import ap.panini.procrastaint.notification.Notifications
import ap.panini.procrastaint.notifications.NotificationManager
import ap.panini.procrastaint.services.NotificationWorker
import ap.panini.procrastaint.services.SyncWorker
import ap.panini.procrastaint.ui.widget.WidgetPreviewPublisher
import ap.panini.procrastaint.ui.widget.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin
import java.util.concurrent.TimeUnit

class App : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()

        startKoin {
            androidContext(this@App)
            modules(appModule, androidModule)
            workManagerFactory()
        }

        setupWorkers()
        Notifications.createChannels(this)

        val notificationManager: NotificationManager by inject()
        notificationManager.callback = { NotificationAlarmReceiver.notificationCallback(it, this) }

        observeWidgetSources()
    }

    /**
     * Keeps the home screen widget in step with everything it shows: any write to the task tables
     * (from the app, sync, workers or notification actions) and any change to the date/time format.
     */
    private fun observeWidgetSources() {
        val refresher: WidgetRefresher by inject()
        val taskChanges: TaskChangeObserver by inject()
        val preferences: PreferenceRepository by inject()

        merge(
            // Emits once on start too, which redraws the widget and re-arms its midnight alarm.
            taskChanges.changes(),
            preferences.getResolvedDateTimeFormat().distinctUntilChanged().drop(1)
        )
            .onEach { refresher.requestRefresh() }
            .launchIn(appScope)

        appScope.launch { WidgetPreviewPublisher.publishIfNeeded(this@App) }
    }

    companion object {
        private const val DAY = 24L
    }

    private fun setupWorkers() {
        WorkManager.getInstance(this)
            .enqueueUniquePeriodicWork(
                "sync_calendar",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(
                    1,
                    TimeUnit.HOURS
                ).setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                    .build()
            )

        WorkManager.getInstance(this)
            .enqueueUniquePeriodicWork(
                "update_notifications",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<NotificationWorker>(DAY, TimeUnit.HOURS)
                    .build()
            )
    }
}
