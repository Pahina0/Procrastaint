package ap.panini.procrastaint.services

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import ap.panini.procrastaint.notification.NotificationAlarmReceiver
import ap.panini.procrastaint.notifications.NotificationManager

class NotificationWorker(
    private val notificationManager: NotificationManager,
    val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {
    override suspend fun doWork(): Result {
        notificationManager.callback =
            { NotificationAlarmReceiver.notificationCallback(it, context) }
        notificationManager.getNextDayNotifications()
        return Result.success()
    }
}
