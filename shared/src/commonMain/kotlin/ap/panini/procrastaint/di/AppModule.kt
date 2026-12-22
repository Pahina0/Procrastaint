package ap.panini.procrastaint.di

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import ap.panini.procrastaint.data.database.MIGRATION_2_3
import ap.panini.procrastaint.data.database.MIGRATION_4_5
import ap.panini.procrastaint.data.database.ProcrastaintDatabase
import ap.panini.procrastaint.data.database.TaskChangeObserver
import ap.panini.procrastaint.data.network.createGoogleHttpClient
import ap.panini.procrastaint.data.network.googleCalendarApi
import ap.panini.procrastaint.data.repositories.NetworkCalendarRepository
import ap.panini.procrastaint.data.repositories.PreferenceRepository
import ap.panini.procrastaint.data.repositories.TaskRepository
import ap.panini.procrastaint.data.repositories.calendars.GoogleCalendarRepository
import ap.panini.procrastaint.notifications.NotificationManager
import ap.panini.procrastaint.util.Date
import ap.panini.procrastaint.util.Parser
import io.ktor.client.HttpClient
import io.ktor.client.plugins.auth.clearAuthTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okio.Path.Companion.toPath
import org.koin.core.qualifier.named
import org.koin.dsl.module

private const val GoogleHttpClient = "google"

val appModule = module {
    single<ProcrastaintDatabase> {
        getRoomDatabase(
            getDatabaseBuilder()
                .addMigrations(MIGRATION_2_3, MIGRATION_4_5)
                .fallbackToDestructiveMigrationOnDowngrade(true)
        )
    }

    single { get<ProcrastaintDatabase>().getTaskDao() }
    single { get<ProcrastaintDatabase>().getNetworkSyncDao() }
    single { TaskChangeObserver(get()) }
    single { createDataStore() }

    single { NotificationManager() }
    single { TaskRepository(get(), get(), get(), getAll()) }
    single {
        val repo = PreferenceRepository(get())
        CoroutineScope(Dispatchers.Default + SupervisorJob()).launch {
            repo.getResolvedDateTimeFormat().collect { format ->
                Date.displayConfig = format
            }
        }
        repo
    }

    single(named(GoogleHttpClient)) { createGoogleHttpClient(get()) }
    single { googleCalendarApi(get(named(GoogleHttpClient))) }

    single {
        val client = get<HttpClient>(named(GoogleHttpClient))
        GoogleCalendarRepository(get(), get(), clearAuthCache = { client.clearAuthTokens() })
    }
    single { NetworkCalendarRepository(get(), get(), get()) }

    single { Parser(get(), get()) }
}

private fun getRoomDatabase(builder: RoomDatabase.Builder<ProcrastaintDatabase>): ProcrastaintDatabase {
    return builder
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()
}

internal expect fun getDatabaseBuilder(): RoomDatabase.Builder<ProcrastaintDatabase>

// https://developer.android.com/kotlin/multiplatform/datastore
fun createDataStore(producePath: () -> String): DataStore<Preferences> =
    PreferenceDataStoreFactory.createWithPath(
        produceFile = { producePath().toPath() }
    )

internal const val DataStoreFileName = "procrastaint.preferences_pb"

internal expect fun createDataStore(): DataStore<Preferences>
