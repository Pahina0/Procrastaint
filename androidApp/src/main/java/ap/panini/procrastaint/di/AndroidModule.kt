package ap.panini.procrastaint.di

import ap.panini.procrastaint.data.repositories.DeviceCalendarRepository
import ap.panini.procrastaint.data.repositories.RepositoryCallback
import ap.panini.procrastaint.services.NotificationWorker
import ap.panini.procrastaint.services.SyncWorker
import ap.panini.procrastaint.ui.MainActivityViewModel
import ap.panini.procrastaint.ui.agenda.AgendaViewModel
import ap.panini.procrastaint.ui.settings.SettingsViewModel
import ap.panini.procrastaint.ui.settings.auth.GoogleAuth
import ap.panini.procrastaint.ui.settings.parser.ParserSettingsViewModel
import ap.panini.procrastaint.ui.settings.sync.SyncViewModel
import ap.panini.procrastaint.ui.tag.TagViewModel
import ap.panini.procrastaint.ui.widget.UpcomingWidgetViewModel
import ap.panini.procrastaint.ui.widget.WidgetRefresher
import org.koin.android.ext.koin.androidApplication
import org.koin.androidx.workmanager.dsl.worker
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val androidModule = module {
    viewModel { MainActivityViewModel(get(), get()) }
    viewModel { SettingsViewModel(get(), get(), get(), get()) }
    viewModel { ParserSettingsViewModel(get()) }
    viewModel { SyncViewModel(get()) }
    viewModel { TagViewModel(it[0], get()) }
    viewModel { AgendaViewModel(get(), get(), get(), get()) }

    single { DeviceCalendarRepository(androidApplication()) }
    single { UpcomingWidgetViewModel(get()) }
    single { WidgetRefresher(androidApplication(), get()) }

    single { GoogleAuth(androidApplication()) }

    single<RepositoryCallback> {
        val koin = getKoin()
        WidgetUpdaterCallback(lazy { koin.get<WidgetRefresher>() })
    }

    worker { SyncWorker(get(), get(), it.get()) }
    worker { NotificationWorker(get(), get(), it.get()) }
}
