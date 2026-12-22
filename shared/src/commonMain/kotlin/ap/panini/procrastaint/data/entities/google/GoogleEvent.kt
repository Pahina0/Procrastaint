package ap.panini.procrastaint.data.entities.google

import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskMeta
import ap.panini.procrastaint.util.toRFC3339
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.format
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@Serializable
internal data class GoogleEvent(
    val summary: String = "",

    val id: String,

    val start: Time,

    val end: Time,

    @Transient
    val metaId: Long = 0,

    val description: String = "",

    val recurrence: List<String> = emptyList(),

    val reminders: Reminder = Reminder(),

    // saving an event again brings it back if it was deleted, as Google keeps deleted ids around
    val status: String = "confirmed",

    // only set on single occurrences of a repeating event, and kept when they are saved
    val recurringEventId: String? = null,

    val originalStartTime: Time? = null,
) {

    /**
     * Either [dateTime] for a timed event or [date] (yyyy-mm-dd) for an all-day event.
     *
     * @property timeZone the zone repeats are expanded in
     */
    @Serializable
    data class Time(
        val dateTime: String? = null,
        val date: String? = null,
        val timeZone: String? = null,
    )

    @Serializable
    data class Reminder(
        val useDefault: Boolean = false,

        val overrides: List<Override> = listOf(Override())
    ) {
        @Serializable
        data class Override(
            val method: String = "popup",
            val minutes: Int = 0
        )

        companion object {
            val None = Reminder(overrides = emptyList())
        }
    }

    /**
     * Whether this event (usually one occurrence of a repeating event) starts at [time].
     * Compared to the second, as that is all Google keeps.
     */
    @OptIn(ExperimentalTime::class)
    fun startsAt(time: Long, timeZone: TimeZone): Boolean {
        start.dateTime?.let { dateTime ->
            val startSeconds = runCatching { Instant.parse(dateTime).epochSeconds }.getOrNull() ?: return false
            return startSeconds == Instant.fromEpochMilliseconds(time).epochSeconds
        }
        return start.date != null && start.date == time.localDate(timeZone).toString()
    }

    companion object {
        private val Duration = 30.minutes

        fun checkedTitle(title: String) = "✓ $title"

        /**
         * The id of the event made for one meta of a task. Stable, so a change can be sent again safely.
         */
        fun eventId(taskId: Long, metaId: Long, uuid: String) = "$taskId$uuid$metaId"

        /**
         * One event per meta of [task], showing whether it is checked off.
         * Metas repeating every hour, minute or second are left out, as Google can't repeat that often.
         *
         * @param uuid [ap.panini.procrastaint.data.repositories.PreferenceRepository.getUuid]
         */
        internal fun buildGoogleEvents(
            task: Task,
            uuid: String,
            timeZone: TimeZone = TimeZoneContext.System.currentTimeZone(),
        ): List<GoogleEvent> = task.meta.mapNotNull { it.toGoogleEvent(task, uuid, timeZone) }

        @OptIn(ExperimentalTime::class)
        private fun TaskMeta.toGoogleEvent(task: Task, uuid: String, timeZone: TimeZone): GoogleEvent? {
            val repeats = repeatTag != null && repeatOften != null
            if (repeats && repeatTag.fixedMillis != null) return null

            val startTime = startTime
            val (start, end) = if (startTime != null) {
                Time(dateTime = startTime.toRFC3339(), timeZone = timeZone.id) to
                    Time(dateTime = (startTime + Duration.inWholeMilliseconds).toRFC3339(), timeZone = timeZone.id)
            } else {
                // no time, so it shows all day on the day it was made
                val day = task.taskInfo.createdAt.localDate(timeZone)
                Time(date = day.toString(), timeZone = timeZone.id) to
                    Time(date = day.plus(1, DateTimeUnit.DAY).toString(), timeZone = timeZone.id)
            }

            val recurrence = recurrenceRule(timeZone)?.let(::listOf).orEmpty()

            // a repeating event is checked one occurrence at a time, not here
            val checked = !repeats && task.completions.any { it.metaId == metaId }

            return GoogleEvent(
                summary = if (checked) checkedTitle(task.taskInfo.title) else task.taskInfo.title,
                description = task.taskInfo.description,
                id = eventId(taskId = task.taskInfo.taskId, metaId = metaId, uuid = uuid),
                start = start,
                end = end,
                recurrence = recurrence,
                // all-day events would remind at midnight, so they don't remind at all
                reminders = if (checked || startTime == null) Reminder.None else Reminder(),
                metaId = metaId,
            )
        }

        /**
         * The RRULE of a repeating meta, or null when it doesn't repeat.
         */
        private fun TaskMeta.recurrenceRule(timeZone: TimeZone): String? {
            val repeatTag = repeatTag ?: return null
            val repeatOften = repeatOften ?: return null
            return buildString {
                append("RRULE:FREQ=${repeatTag.toTimeRepeatString()}")
                if (repeatOften > 1) append(";INTERVAL=$repeatOften")
                endTime?.let {
                    // an all-day event repeats until a date, a timed one until a moment
                    val until = if (startTime == null) {
                        it.localDate(timeZone).format(LocalDate.Formats.ISO_BASIC)
                    } else {
                        it.toRFC3339(includeFiller = false)
                    }
                    append(";UNTIL=$until")
                }
            }
        }

        @OptIn(ExperimentalTime::class)
        private fun Long.localDate(timeZone: TimeZone): LocalDate =
            Instant.fromEpochMilliseconds(this).toLocalDateTime(timeZone).date
    }
}
