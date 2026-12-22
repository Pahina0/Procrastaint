package ap.panini.procrastaint.data.repositories.calendars

import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskCompletion
import ap.panini.procrastaint.data.entities.google.GoogleCalendar
import ap.panini.procrastaint.data.entities.google.GoogleEvent
import ap.panini.procrastaint.data.entities.google.GoogleEvent.Companion.buildGoogleEvents
import ap.panini.procrastaint.data.network.api.GoogleCalendarApi
import ap.panini.procrastaint.data.repositories.PreferenceRepository
import ap.panini.procrastaint.util.toRFC3339
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlin.time.Duration.Companion.minutes

@Suppress("TooManyFunctions")
class GoogleCalendarRepository internal constructor(
    private val preference: PreferenceRepository,
    private val gcApi: GoogleCalendarApi,
    // forgets the tokens the HTTP client cached, so the next call loads the ones stored now
    private val clearAuthCache: () -> Unit = {},
    private val timeZone: () -> TimeZone = { TimeZoneContext.System.currentTimeZone() },
) : CalendarRepository {

    private companion object {
        const val CalendarName = "Procrastaint"
    }

    override fun isLoggedIn(): Flow<Boolean> {
        return combine(
            preference.getString(PreferenceRepository.GOOGLE_ACCESS_TOKEN),
            preference.getString(PreferenceRepository.GOOGLE_CALENDAR_ID),
            preference.getString(PreferenceRepository.GOOGLE_REFRESH_TOKEN)
        ) { token, id, refresh ->
            token.isNotBlank() && id.isNotBlank() && refresh.isNotBlank()
        }
    }

    override suspend fun logout() {
        preference.setString(PreferenceRepository.GOOGLE_ACCESS_TOKEN)
        preference.setString(PreferenceRepository.GOOGLE_CALENDAR_ID)
        preference.setString(PreferenceRepository.GOOGLE_REFRESH_TOKEN)
        clearAuthCache()
    }

    override suspend fun login(accessToken: String?, refreshToken: String?): CalendarRepository.Response {
        if (accessToken.isNullOrBlank() || refreshToken.isNullOrBlank()) {
            return CalendarRepository.Response.Error(IllegalArgumentException("Google gave no tokens"), false)
        }

        // a previous account's tokens may still be cached
        logout()
        preference.setString(PreferenceRepository.GOOGLE_ACCESS_TOKEN, accessToken)
        preference.setString(PreferenceRepository.GOOGLE_REFRESH_TOKEN, refreshToken)

        val response = createCalendar()
        if (response !is CalendarRepository.Response.Success) logout()
        return response
    }

    /**
     * Whether events made before the sync fixes still have to be saved again, as they can have the wrong
     * repeat interval or time zone.
     */
    internal suspend fun needsReupload(): Boolean =
        !preference.getBoolean(PreferenceRepository.GOOGLE_EVENTS_REUPLOADED).first()

    internal suspend fun markReuploaded() {
        preference.setBoolean(PreferenceRepository.GOOGLE_EVENTS_REUPLOADED, true)
    }

    override suspend fun createCalendar(): CalendarRepository.Response {
        // uses the existing calendar if there is one; if the list fails, a second calendar could be made, so stop
        val calendars = request { gcApi.getCalendars() }.getOrElse { return it.toSyncError() }

        val id = calendars.items.firstOrNull { it.summary == CalendarName }?.id
            ?: request { gcApi.createCalendar(GoogleCalendar(CalendarName)) }
                .getOrElse { return it.toSyncError() }
                .id
            ?: return CalendarRepository.Response.Error(IllegalStateException("Google gave no calendar id"))

        preference.setString(PreferenceRepository.GOOGLE_CALENDAR_ID, id)
        return CalendarRepository.Response.Success
    }

    override suspend fun createTask(task: Task): CalendarRepository.Response =
        events(task).map { insert(it) }.merge()

    override suspend fun updateTask(task: Task): CalendarRepository.Response =
        events(task).map { update(it) }.merge()

    override suspend fun deleteTask(task: Task): CalendarRepository.Response {
        val uuid = preference.getUuid()
        // every meta, not just the ones with an event now: older versions made events for all of them
        return task.meta.map { meta ->
            val id = GoogleEvent.eventId(task.taskInfo.taskId, meta.metaId, uuid)
            request { gcApi.deleteEvent(calendarId(), id) }.fold(
                onSuccess = { CalendarRepository.Response.Success },
                onFailure = {
                    // already gone is what we wanted
                    if (it.httpStatus == HttpStatusCode.NotFound || it.httpStatus == HttpStatusCode.Gone) {
                        CalendarRepository.Response.Success
                    } else {
                        it.toSyncError()
                    }
                }
            )
        }.merge()
    }

    override suspend fun addCompletion(
        task: Task,
        completion: TaskCompletion,
    ): CalendarRepository.Response = setCompleted(task, completion, checked = true)

    override suspend fun removeCompletion(
        task: Task,
        completion: TaskCompletion
    ): CalendarRepository.Response = setCompleted(task, completion, checked = false)

    /**
     * Marks one occurrence as checked or not.
     *
     * @param task the task as it is stored now
     * @param completion **taskId** is completely irrelevant
     */
    private suspend fun setCompleted(
        task: Task,
        completion: TaskCompletion,
        checked: Boolean,
    ): CalendarRepository.Response {
        val meta = task.meta.firstOrNull { it.metaId == completion.metaId }
            ?: return CalendarRepository.Response.Success
        val event = events(task.copy(meta = listOf(meta))).firstOrNull()
            ?: return CalendarRepository.Response.Success // a meta Google can't show

        if (event.recurrence.isEmpty()) {
            // the event is built from the stored completions, so it already shows the right state
            return update(event)
        }

        val instances = request {
            gcApi.getInstances(
                calendarId(),
                event.id,
                (completion.forTime + 1.minutes.inWholeMilliseconds).toRFC3339(),
                (completion.forTime - 1.minutes.inWholeMilliseconds).toRFC3339(),
            )
        }.getOrElse { return it.toSyncError() }

        // they don't have it in the calendar anymore, most likely user delete, ignore
        val instance = instances.items.firstOrNull { it.startsAt(completion.forTime, timeZone()) }
            ?: return CalendarRepository.Response.Success

        val updated = instance.copy(
            summary = if (checked) GoogleEvent.checkedTitle(event.summary) else event.summary,
            reminders = if (checked) GoogleEvent.Reminder.None else event.reminders,
        )
        return request { gcApi.updateEvent(updated, calendarId(), updated.id) }
            .fold(onSuccess = { CalendarRepository.Response.Success }, onFailure = { it.toSyncError() })
    }

    private fun events(task: Task) = buildGoogleEvents(task, preference.getUuid(), timeZone())

    /**
     * Creates the event, or saves over it when it already exists, so sending a create again is safe.
     */
    private suspend fun insert(event: GoogleEvent): CalendarRepository.Response {
        val error = request { gcApi.createEvent(event, calendarId()) }.exceptionOrNull()
            ?: return CalendarRepository.Response.Success

        return when (error.httpStatus) {
            HttpStatusCode.Conflict -> request { gcApi.updateEvent(event, calendarId(), event.id) }
                .fold(onSuccess = { CalendarRepository.Response.Success }, onFailure = { it.toSyncError() })

            // creating only fails this way when the calendar itself is gone
            HttpStatusCode.NotFound -> recreateCalendar(error)
            else -> error.toSyncError()
        }
    }

    /**
     * Saves over the event, or creates it when it doesn't exist yet.
     */
    private suspend fun update(event: GoogleEvent): CalendarRepository.Response {
        val error = request { gcApi.updateEvent(event, calendarId(), event.id) }.exceptionOrNull()
            ?: return CalendarRepository.Response.Success

        return if (error.httpStatus == HttpStatusCode.NotFound) insert(event) else error.toSyncError()
    }

    private suspend fun recreateCalendar(error: Throwable): CalendarRepository.Response {
        val oldId = calendarId()
        val response = createCalendar()
        return when {
            response !is CalendarRepository.Response.Success -> response
            calendarId() != oldId -> CalendarRepository.Response.CalendarReset
            else -> error.toSyncError()
        }
    }

    private suspend fun calendarId() = preference.getString(PreferenceRepository.GOOGLE_CALENDAR_ID).first()

    private suspend fun <T> request(call: suspend () -> Flow<T>): Result<T> =
        try {
            Result.success(call().first())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    /**
     * One response for several calls: a reset wins, then any error.
     */
    private fun List<CalendarRepository.Response>.merge(): CalendarRepository.Response {
        if (any { it is CalendarRepository.Response.CalendarReset }) return CalendarRepository.Response.CalendarReset
        val errors = filterIsInstance<CalendarRepository.Response.Error>()
        if (errors.isEmpty()) return CalendarRepository.Response.Success
        return CalendarRepository.Response.Error(errors.flatMap { it.errors }, errors.any { it.retryable })
    }
}
