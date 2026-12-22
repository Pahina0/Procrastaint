package ap.panini.procrastaint.ui.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Keeps a single alarm armed for just after the next local midnight, so the widget's relative
 * labels ("Today", "Tomorrow", "Missed") roll over with the date instead of waiting for a data change.
 */
object WidgetMidnightScheduler {
    const val ACTION_DAY_CHANGED = "ap.panini.procrastaint.widget.ACTION_DAY_CHANGED"

    private const val RequestCode = 0x5744 // "WD"
    private const val MidnightSlackMillis = 1_000L
    private const val FallbackWindowMillis = 60_000L

    @OptIn(ExperimentalTime::class)
    internal fun nextMidnightMillis(
        clock: Clock = Clock.System,
        timeZone: TimeZone = TimeZoneContext.System.currentTimeZone()
    ): Long = clock.todayIn(timeZone)
        .plus(1, DateTimeUnit.DAY)
        .atStartOfDayIn(timeZone)
        .toEpochMilliseconds() + MidnightSlackMillis

    fun schedule(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = nextMidnightMillis()
        val pendingIntent = pendingIntent(context)

        // Non-wakeup RTC: if the device is asleep the alarm is delivered as soon as it wakes,
        // which is before anyone can look at the widget.
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        if (canExact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC, triggerAt, pendingIntent)
        } else {
            alarmManager.setWindow(AlarmManager.RTC, triggerAt, FallbackWindowMillis, pendingIntent)
        }
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(pendingIntent(context))
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, UpcomingWidgetReceiver::class.java).apply {
            action = ACTION_DAY_CHANGED
        }
        return PendingIntent.getBroadcast(
            context,
            RequestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
