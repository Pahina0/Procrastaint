package ap.panini.procrastaint.data.repositories.calendars

import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskCompletion
import io.ktor.client.plugins.ResponseException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.flow.Flow

sealed interface CalendarRepository {

    sealed interface Response {
        data object Success : Response

        /**
         * The calendar was gone and a new one was made, so every task has to be uploaded again.
         */
        data object CalendarReset : Response

        /**
         * @property retryable whether trying again later can work; when false the change is dropped
         */
        class Error(val errors: List<Throwable>, val retryable: Boolean = true) : Response {
            constructor(ex: Throwable, retryable: Boolean = true) : this(listOf(ex), retryable)

            /**
             * Whether the calendar answered at all. Network failures don't count towards giving up on a change.
             */
            val reachedServer: Boolean get() = errors.any { it.httpStatus != null }
        }
    }

    fun isLoggedIn(): Flow<Boolean>

    /**
     * Logout of the account
     *
     */
    suspend fun logout()

    /**
     * Login and create a calendar
     *
     * @param accessToken
     * @param refreshToken
     * @return [Response.Success] once the calendar is ready; on failure nothing stays logged in
     */
    suspend fun login(accessToken: String?, refreshToken: String?): Response

    suspend fun createCalendar(): Response

    suspend fun createTask(
        task: Task,
    ): Response

    suspend fun deleteTask(
        task: Task
    ): Response

    suspend fun addCompletion(
        task: Task,
        completion: TaskCompletion,
    ): Response

    suspend fun removeCompletion(
        task: Task,
        completion: TaskCompletion,
    ): Response

    suspend fun updateTask(
        task: Task,
    ): Response
}

/**
 * The HTTP status the calendar answered with, or null when it was never reached.
 */
internal val Throwable.httpStatus: HttpStatusCode?
    get() = (this as? ResponseException)?.response?.status

/**
 * Turns a failed call into an [CalendarRepository.Response.Error].
 * Network errors, auth, rate limits and server errors can pass later. Any other 4xx will fail the same way again.
 */
internal fun Throwable.toSyncError(): CalendarRepository.Response.Error {
    val code = httpStatus?.value
    val retryable = code == null ||
        code == HttpStatusCode.Unauthorized.value ||
        code == HttpStatusCode.Forbidden.value ||
        code == HttpStatusCode.RequestTimeout.value ||
        code == HttpStatusCode.TooManyRequests.value ||
        code >= HttpStatusCode.InternalServerError.value
    return CalendarRepository.Response.Error(this, retryable)
}
