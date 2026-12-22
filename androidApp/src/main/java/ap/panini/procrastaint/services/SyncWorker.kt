package ap.panini.procrastaint.services

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import ap.panini.procrastaint.data.repositories.NetworkCalendarRepository
import ap.panini.procrastaint.data.repositories.calendars.CalendarRepository

class SyncWorker(
    private val nsRepo: NetworkCalendarRepository,
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(
    appContext,
    params
) {
    override suspend fun doWork(): Result {
        return when (val response = nsRepo.trySync()) {
            CalendarRepository.Response.Success -> Result.success()
            CalendarRepository.Response.CalendarReset -> Result.retry()
            is CalendarRepository.Response.Error -> if (response.retryable) Result.retry() else Result.success()
        }
    }
}
