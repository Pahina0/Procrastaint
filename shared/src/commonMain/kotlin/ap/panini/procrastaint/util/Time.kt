package ap.panini.procrastaint.util

import ap.panini.kwhen.TimeUnit
import kotlinx.datetime.DateTimePeriod
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.plus
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

enum class Time {
    SECOND, MINUTE, HOUR, DAY, WEEK, MONTH, YEAR;

    companion object {
        fun TimeUnit.toTime() = when (this) {
            TimeUnit.SECOND -> SECOND
            TimeUnit.MINUTE -> MINUTE
            TimeUnit.HOUR -> HOUR
            TimeUnit.DAY -> DAY
            TimeUnit.WEEK -> WEEK
            TimeUnit.MONTH -> MONTH
            TimeUnit.YEAR -> YEAR
        }
    }

    override fun toString(): String = when (this) {
        SECOND -> "Second"
        MINUTE -> "Minute"
        HOUR -> "Hour"
        DAY -> "Day"
        WEEK -> "Week"
        MONTH -> "Month"
        YEAR -> "Year"
    }

    fun toTimeRepeatString(): String = when (this) {
        SECOND -> "SECONDLY"
        MINUTE -> "MINUTELY"
        HOUR -> "HOURLY"
        DAY -> "DAILY"
        WEEK -> "WEEKLY"
        MONTH -> "MONTHLY"
        YEAR -> "YEARLY"
    }

    /**
     * Length of one unit in milliseconds when it is a fixed duration (seconds, minutes, hours), or null when
     * it depends on the calendar (days and longer can shift with daylight saving and month lengths).
     */
    val fixedMillis: Long?
        get() = when (this) {
            SECOND -> MillisPerSecond
            MINUTE -> MillisPerMinute
            HOUR -> MillisPerHour
            DAY, WEEK, MONTH, YEAR -> null
        }

    @OptIn(ExperimentalTime::class)
    fun incrementBy(curTime: Instant, amount: Int) =
        incrementBy(curTime, amount, TimeZoneContext.System.currentTimeZone())

    @OptIn(ExperimentalTime::class)
    fun incrementBy(curTime: Instant, amount: Int, timeZone: TimeZone) = when (this) {
        SECOND -> curTime.plus(DateTimePeriod(seconds = amount), timeZone)
        MINUTE -> curTime.plus(DateTimePeriod(minutes = amount), timeZone)
        HOUR -> curTime.plus(DateTimePeriod(hours = amount), timeZone)
        DAY -> curTime.plus(DateTimePeriod(days = amount), timeZone)
        WEEK -> curTime.plus(DateTimePeriod(days = DaysPerWeek * amount), timeZone)
        MONTH -> curTime.plus(DateTimePeriod(months = amount), timeZone)
        YEAR -> curTime.plus(DateTimePeriod(years = amount), timeZone)
    }
}

private const val MillisPerSecond = 1_000L
private const val MillisPerMinute = 60 * MillisPerSecond
private const val MillisPerHour = 60 * MillisPerMinute
private const val DaysPerWeek = 7
