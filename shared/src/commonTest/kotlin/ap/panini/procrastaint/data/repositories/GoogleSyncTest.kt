package ap.panini.procrastaint.data.repositories

import ap.panini.procrastaint.data.database.dao.NetworkSyncDao
import ap.panini.procrastaint.data.entities.NetworkSyncItem
import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskCompletion
import ap.panini.procrastaint.data.entities.TaskInfo
import ap.panini.procrastaint.data.entities.TaskMeta
import ap.panini.procrastaint.data.network.createGoogleHttpClient
import ap.panini.procrastaint.data.network.googleCalendarApi
import ap.panini.procrastaint.data.repositories.calendars.CalendarRepository
import ap.panini.procrastaint.data.repositories.calendars.GoogleCalendarRepository
import ap.panini.procrastaint.di.createDataStore
import ap.panini.procrastaint.util.Time
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.auth.clearAuthTokens
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.format
import kotlinx.datetime.format.DateTimeComponents
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okio.FileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private class FakeNetworkSyncDao : NetworkSyncDao {
    private var nextId = 1L
    val items = MutableStateFlow<List<NetworkSyncItem>>(emptyList())

    override suspend fun insertNetworkSyncItem(item: NetworkSyncItem): Long {
        val id = nextId++
        items.value += item.copy(id = id)
        return id
    }

    override suspend fun deleteSyncItem(item: NetworkSyncItem) {
        items.value = items.value.filter { it.id != item.id }
    }

    override suspend fun updateSyncItem(item: NetworkSyncItem) {
        items.value = items.value.map { if (it.id == item.id) item else it }
    }

    private fun drop(predicate: (NetworkSyncItem) -> Boolean) {
        items.value = items.value.filterNot(predicate)
    }

    override suspend fun deleteChecked(taskId: Long, metaId: Long, forTime: Long) = drop {
        it.taskId == taskId && it.metaId == metaId && it.forTime == forTime &&
            it.action == NetworkSyncItem.SyncAction.CHECK
    }

    override suspend fun deleteUnchecked(taskId: Long, metaId: Long, forTime: Long) = drop {
        it.taskId == taskId && it.metaId == metaId && it.forTime == forTime &&
            it.action == NetworkSyncItem.SyncAction.UNCHECK
    }

    override suspend fun deleteTask(taskId: Long) = drop { it.taskId == taskId }

    override suspend fun deleteByLocation(location: String) = drop { it.location.name == location }

    override suspend fun countForTask(taskId: Long, location: String): Int =
        items.value.count { it.taskId == taskId && it.location.name == location }

    override fun getSyncItems(): Flow<List<NetworkSyncItem>> = items
}

/**
 * Just enough of the Google Calendar API: calendars, events (deleted ones keep their id, like Google),
 * occurrences of repeating events, and the token endpoint.
 */
@OptIn(ExperimentalTime::class)
private class FakeGoogle {
    val json = Json { ignoreUnknownKeys = true }

    val calendars = mutableListOf("cal1")
    private var nextCalendar = 2
    val events = mutableMapOf<String, JsonObject>()
    val validTokens = mutableSetOf("token-a")
    val authHeaders = mutableListOf<String>()
    val requests = mutableListOf<String>()

    /** Occurrence start times of repeating events, by event id. */
    val occurrences = mutableMapOf<String, List<Long>>()

    /** Returns a status to fail the request with, or null to handle it. Gets the method, path and body. */
    var fail: (HttpMethod, String, String) -> HttpStatusCode? = { _, _, _ -> null }

    var refreshResponse: Pair<HttpStatusCode, String> = HttpStatusCode.OK to
        """{"access_token":"token-refreshed","expires_in":3600,"scope":"s","token_type":"Bearer"}"""

    fun event(id: String) = events.getValue("cal1/$id")
    fun summary(id: String) = event(id)["summary"]!!.jsonPrimitive.content
    fun isLive(key: String) = events[key]?.get("status")?.jsonPrimitive?.content != "cancelled"
    fun liveEvents() = events.filter { (key, _) -> isLive(key) }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))

    private fun MockRequestHandleScope.error(status: HttpStatusCode) =
        json("""{"error":{"code":${status.value},"message":"${status.description}"}}""", status)

    @Suppress("CyclomaticComplexMethod", "LongMethod", "ReturnCount")
    suspend fun MockRequestHandleScope.handle(request: HttpRequestData): HttpResponseData {
        val path = request.url.encodedPath.removePrefix("/calendar/v3/")
        val body = request.body.toByteArray().decodeToString()

        if (request.url.host == "accounts.google.com") {
            val (status, response) = refreshResponse
            if (status == HttpStatusCode.OK) {
                validTokens += json.parseToJsonElement(response).jsonObject["access_token"]!!.jsonPrimitive.content
            }
            return json(response, status)
        }

        val auth = request.headers[HttpHeaders.Authorization].orEmpty()
        authHeaders += auth
        requests += "${request.method.value} $path"
        if (auth.removePrefix("Bearer ") !in validTokens) {
            return respond(
                "",
                HttpStatusCode.Unauthorized,
                headersOf(HttpHeaders.WWWAuthenticate, "Bearer realm=\"google\"")
            )
        }
        fail(request.method, path, body)?.let { return error(it) }

        if (path == "users/me/calendarList") {
            val items = calendars.joinToString(",") { """{"summary":"Procrastaint","id":"$it"}""" }
            return json("""{"items":[$items]}""")
        }
        if (path == "calendars" && request.method == HttpMethod.Post) {
            val id = "cal${nextCalendar++}"
            calendars += id
            return json("""{"summary":"Procrastaint","id":"$id"}""")
        }

        // calendars/{calendar}/events[/{event}[/instances]]
        val parts = path.removePrefix("calendars/").split("/")
        val calendar = parts[0]
        if (calendar !in calendars) return error(HttpStatusCode.NotFound)
        val eventId = parts.getOrNull(2)
        val key = "$calendar/$eventId"

        return when {
            request.method == HttpMethod.Post -> {
                val event = json.parseToJsonElement(body).jsonObject
                val id = event["id"]!!.jsonPrimitive.content
                if ("$calendar/$id" in events) return error(HttpStatusCode.Conflict)
                events["$calendar/$id"] = event
                json(body)
            }

            parts.getOrNull(3) == "instances" -> {
                if (!isLive(key) || key !in events) return error(HttpStatusCode.NotFound)
                val master = events.getValue(key)
                val items = occurrences[eventId].orEmpty().map { start -> instance(master, eventId!!, start) }
                json("""{"items":${JsonArray(items)}}""")
            }

            request.method == HttpMethod.Put -> {
                val isOccurrence = eventId!!.contains('_')
                if (!isOccurrence && key !in events) return error(HttpStatusCode.NotFound)
                events[key] = json.parseToJsonElement(body).jsonObject
                json(body)
            }

            request.method == HttpMethod.Delete -> {
                if (key !in events || !isLive(key)) return error(HttpStatusCode.Gone)
                events[key] = JsonObject(events.getValue(key) + ("status" to JsonPrimitive("cancelled")))
                respond("", HttpStatusCode.NoContent)
            }

            else -> error(HttpStatusCode.BadRequest)
        }
    }

    /** An occurrence as Google sends it: its own id, and its time in an offset rather than Z. */
    private fun instance(master: JsonObject, eventId: String, start: Long): JsonObject {
        val dateTime = Instant.fromEpochMilliseconds(start)
            .format(DateTimeComponents.Formats.ISO_DATE_TIME_OFFSET, UtcOffset(hours = -5))
        return buildJsonObject {
            put("id", "${eventId}_$start")
            put("summary", master["summary"]!!)
            put("recurringEventId", eventId)
            put("start", buildJsonObject { put("dateTime", dateTime) })
            put("end", buildJsonObject { put("dateTime", dateTime) })
            put("originalStartTime", buildJsonObject { put("dateTime", dateTime) })
        }
    }

    fun occurrenceSummary(eventId: String, start: Long) = summary("${eventId}_$start")
    fun reminders(id: String) = event(id)["reminders"]!!.jsonObject["overrides"]!!.jsonArray
}

@OptIn(ExperimentalUuidApi::class, ExperimentalTime::class)
@Suppress("LargeClass")
class GoogleSyncTest {
    private val start = 1_800_000_000_000L
    private val day = 1.days.inWholeMilliseconds

    private val google = FakeGoogle()
    private val prefs = PreferenceRepository(
        createDataStore {
            (FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "sync_${Uuid.random().toHexString()}.preferences_pb").toString()
        }
    )
    private val client = createGoogleHttpClient(
        prefs,
        MockEngine { request -> with(google) { handle(request) } },
        clientId = { "test-client" }
    )
    private val googleRepo = GoogleCalendarRepository(
        prefs,
        googleCalendarApi(client),
        clearAuthCache = { client.clearAuthTokens() },
        timeZone = { TimeZone.UTC }
    )
    private val taskDao = FakeTaskDao()
    private val nsDao = FakeNetworkSyncDao()
    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private val network = NetworkCalendarRepository(nsDao, taskDao, googleRepo, scope, now = { 42L })

    private val uuid get() = prefs.getUuid()
    private fun eventId(task: Task, meta: Int = 0) = "${task.taskInfo.taskId}$uuid${task.meta[meta].metaId}"

    private suspend fun logIn() {
        prefs.setString(PreferenceRepository.GOOGLE_ACCESS_TOKEN, "token-a")
        prefs.setString(PreferenceRepository.GOOGLE_REFRESH_TOKEN, "refresh-a")
        prefs.setString(PreferenceRepository.GOOGLE_CALENDAR_ID, "cal1")
        prefs.setBoolean(PreferenceRepository.GOOGLE_EVENTS_REUPLOADED, true)
    }

    private suspend fun store(vararg meta: TaskMeta, title: String = "Task"): Task {
        val id = taskDao.insertFullTask(Task(TaskInfo(title = title), meta.toList()))
        return taskDao.getTask(id)
    }

    private suspend fun daily() = store(TaskMeta(startTime = start, repeatTag = Time.DAY, repeatOften = 1))

    private suspend fun complete(task: Task, forTime: Long): Pair<Task, TaskCompletion> {
        val completion = TaskCompletion(forTime, forTime, task.taskInfo.taskId, task.meta.first().metaId)
        val id = taskDao.insertTaskCompletion(completion)
        return taskDao.getTask(task.taskInfo.taskId) to completion.copy(completionId = id)
    }

    private fun queue() = nsDao.items.value

    @Test
    fun testQueuedDeleteRemovesEveryEvent() = runBlocking {
        logIn()
        val task = store(TaskMeta(startTime = start), TaskMeta(startTime = start + day))
        network.createTask(task)
        assertEquals(2, google.liveEvents().size)

        google.fail = { method, _, _ -> if (method == HttpMethod.Delete) HttpStatusCode.ServiceUnavailable else null }
        taskDao.deleteFullTask(task.taskInfo)
        network.deleteTask(task)
        assertEquals(listOf(task.meta[0].metaId, task.meta[1].metaId), queue().map { it.metaId })

        google.fail = { _, _, _ -> null }
        assertEquals(CalendarRepository.Response.Success, network.trySync())
        assertTrue(google.liveEvents().isEmpty())
        assertTrue(queue().isEmpty())
    }

    @Test
    fun testQueuedCheckOfRepeatingTaskMarksThatOccurrence() = runBlocking {
        logIn()
        val task = daily()
        network.createTask(task)
        val master = eventId(task)
        google.occurrences[master] = (0..3).map { start + it * day }

        google.fail = { method, path, _ ->
            if (method == HttpMethod.Put && path.contains('_')) HttpStatusCode.ServiceUnavailable else null
        }
        val (checkedTask, completion) = complete(task, start + 2 * day)
        network.addCompletion(checkedTask, completion)
        assertEquals(start + 2 * day, queue().single().forTime)

        google.fail = { _, _, _ -> null }
        assertEquals(CalendarRepository.Response.Success, network.trySync())
        assertEquals("✓ Task", google.occurrenceSummary(master, start + 2 * day))
        assertTrue(
            google.event("${master}_${start + 2 * day}")["reminders"]!!.jsonObject["overrides"]!!.jsonArray.isEmpty()
        )
    }

    @Test
    fun testCheckDoesNotCancelAnotherOccurrencesUncheck() = runBlocking {
        logIn()
        val task = daily()
        network.createTask(task)
        google.occurrences[eventId(task)] = (0..3).map { start + it * day }

        google.fail = { method, path, _ ->
            if (method == HttpMethod.Put && path.contains('_')) HttpStatusCode.ServiceUnavailable else null
        }
        val metaId = task.meta.first().metaId
        network.removeCompletion(task, TaskCompletion(0, start + day, task.taskInfo.taskId, metaId))
        network.addCompletion(task, TaskCompletion(0, start + 2 * day, task.taskInfo.taskId, metaId, completionId = 5))

        assertEquals(
            listOf(
                NetworkSyncItem.SyncAction.UNCHECK to start + day,
                NetworkSyncItem.SyncAction.CHECK to start + 2 * day
            ),
            queue().map { it.action to it.forTime }
        )
    }

    @Test
    fun testRefusedChangeIsDroppedAndDoesNotBlockOthers() = runBlocking {
        logIn()
        val refused = store(TaskMeta(startTime = start), title = "Refused")
        val other = store(TaskMeta(startTime = start), title = "Other")
        listOf(refused, other).forEach {
            nsDao.insertNetworkSyncItem(
                NetworkSyncItem(
                    1,
                    NetworkSyncItem.SyncData.GOOGLE,
                    NetworkSyncItem.SyncAction.CREATE_TASK,
                    taskId = it.taskInfo.taskId
                )
            )
        }
        val refusedId = eventId(refused)
        google.fail = { method, _, body ->
            if (method == HttpMethod.Post && refusedId in body) HttpStatusCode.BadRequest else null
        }

        assertEquals(CalendarRepository.Response.Success, network.trySync())
        assertTrue(queue().isEmpty())
        assertEquals("Other", google.summary(eventId(other)))
    }

    @Test
    fun testFailingTaskOnlyHoldsBackItsOwnChanges() = runBlocking {
        logIn()
        val failing = store(TaskMeta(startTime = start), title = "Failing")
        val other = store(TaskMeta(startTime = start), title = "Other")
        val failingId = eventId(failing)
        listOf(failing, failing, other).forEachIndexed { i, task ->
            val action = if (i == 1) NetworkSyncItem.SyncAction.UPDATE_TASK else NetworkSyncItem.SyncAction.CREATE_TASK
            nsDao.insertNetworkSyncItem(
                NetworkSyncItem(1, NetworkSyncItem.SyncData.GOOGLE, action, taskId = task.taskInfo.taskId)
            )
        }
        google.fail = { _, path, body ->
            if (failingId in body || path.endsWith(failingId)) HttpStatusCode.ServiceUnavailable else null
        }

        val result = network.trySync()
        assertTrue(result is CalendarRepository.Response.Error && result.retryable)
        // the failed create keeps its place and the update behind it waits; the other task went through
        assertEquals(
            listOf(NetworkSyncItem.SyncAction.CREATE_TASK to 1, NetworkSyncItem.SyncAction.UPDATE_TASK to 0),
            queue().map { it.action to it.failCount }
        )
        assertEquals("Other", google.summary(eventId(other)))
    }

    @Test
    fun testCreatingAgainSavesOverTheEvent() = runBlocking {
        logIn()
        val task = store(TaskMeta(startTime = start), title = "Old title")
        network.createTask(task)

        // a create sent again (it timed out after Google made the event) with a newer title
        taskDao.updateTaskInfo(task.taskInfo.copy(title = "New title"))
        nsDao.insertNetworkSyncItem(
            NetworkSyncItem(
                1,
                NetworkSyncItem.SyncData.GOOGLE,
                NetworkSyncItem.SyncAction.CREATE_TASK,
                taskId = task.taskInfo.taskId
            )
        )

        assertEquals(CalendarRepository.Response.Success, network.trySync())
        assertTrue(queue().isEmpty())
        assertEquals("New title", google.summary(eventId(task)))
    }

    @Test
    fun testFailedDeleteIsQueuedButMissingEventIsNot() = runBlocking {
        logIn()
        val neverSent = store(TaskMeta(startTime = start))
        network.deleteTask(neverSent)
        assertTrue(queue().isEmpty())

        val task = store(TaskMeta(startTime = start))
        network.createTask(task)
        google.fail = { method, _, _ -> if (method == HttpMethod.Delete) HttpStatusCode.InternalServerError else null }
        network.deleteTask(task)
        assertEquals(NetworkSyncItem.SyncAction.DELETE_TASK, queue().single().action)
    }

    @Test
    fun testNewAccountGetsTheNewToken() = runBlocking {
        logIn()
        google.validTokens += "token-b"
        network.createTask(store(TaskMeta(startTime = start)))
        assertEquals("Bearer token-a", google.authHeaders.last())

        network.logoutGoogle()
        assertEquals(CalendarRepository.Response.Success, network.connectGoogle("token-b", "refresh-b"))
        scope.coroutineContext.job.children.forEach { it.join() }
        network.createTask(store(TaskMeta(startTime = start)))

        val sinceLogin = google.authHeaders.drop(1)
        assertTrue(sinceLogin.isNotEmpty())
        assertTrue(sinceLogin.all { it == "Bearer token-b" }, sinceLogin.toString())
    }

    @Test
    fun testLoggedOutQueuesNothingAndConnectingUploadsEverything() = runBlocking {
        val first = store(TaskMeta(startTime = start), title = "First")
        val untimed = store(TaskMeta(startTime = null), title = "Untimed")
        network.createTask(first)
        network.createTask(untimed)
        assertTrue(queue().isEmpty())
        assertTrue(google.requests.isEmpty())

        assertEquals(CalendarRepository.Response.Success, network.connectGoogle("token-a", "refresh-a"))
        scope.coroutineContext.job.children.forEach { it.join() }
        network.trySync()

        assertTrue(queue().isEmpty())
        assertEquals("First", google.summary(eventId(first)))
        assertEquals("Untimed", google.summary(eventId(untimed)))
        assertTrue(google.event(eventId(untimed))["start"]!!.jsonObject.containsKey("date"))
    }

    @Test
    fun testUncheckingRestoresTheReminder() = runBlocking {
        logIn()
        val task = store(TaskMeta(startTime = start))
        network.createTask(task)

        val (checkedTask, completion) = complete(task, start)
        network.addCompletion(checkedTask, completion)
        assertEquals("✓ Task", google.summary(eventId(task)))
        assertTrue(google.reminders(eventId(task)).isEmpty())

        taskDao.deleteTaskCompletion(completion)
        network.removeCompletion(taskDao.getTask(task.taskInfo.taskId), completion)
        assertEquals("Task", google.summary(eventId(task)))
        assertEquals(1, google.reminders(eventId(task)).size)
    }

    @Test
    fun testExpiredTokenIsRefreshed() = runBlocking {
        logIn()
        google.validTokens.clear()
        val task = store(TaskMeta(startTime = start))
        network.createTask(task)

        assertEquals("Task", google.summary(eventId(task)))
        assertEquals("token-refreshed", prefs.getString(PreferenceRepository.GOOGLE_ACCESS_TOKEN).first())
        assertTrue(queue().isEmpty())
    }

    @Test
    fun testRevokedTokenLogsOut() = runBlocking {
        logIn()
        google.validTokens.clear()
        google.refreshResponse = HttpStatusCode.BadRequest to """{"error":"invalid_grant"}"""

        network.createTask(store(TaskMeta(startTime = start)))

        assertFalse(googleRepo.isLoggedIn().first())
        assertTrue(queue().isEmpty())
    }

    @Test
    fun testDeletedCalendarIsMadeAgainAndRefilled() = runBlocking {
        logIn()
        val older = store(TaskMeta(startTime = start), title = "Older")
        network.createTask(older)
        google.calendars.remove("cal1")

        val newer = store(TaskMeta(startTime = start), title = "Newer")
        network.createTask(newer)
        scope.coroutineContext.job.children.forEach { it.join() }
        network.trySync()

        assertEquals("cal2", prefs.getString(PreferenceRepository.GOOGLE_CALENDAR_ID).first())
        val inNewCalendar = google.events.keys.filter { it.startsWith("cal2/") }.toSet()
        assertEquals(setOf("cal2/${eventId(older)}", "cal2/${eventId(newer)}"), inNewCalendar)
        assertTrue(queue().isEmpty())
    }

    @Test
    fun testEventsFromBeforeTheFixesAreSavedAgainOnce() = runBlocking {
        logIn()
        prefs.setBoolean(PreferenceRepository.GOOGLE_EVENTS_REUPLOADED, false)
        val task = store(TaskMeta(startTime = start, repeatTag = Time.WEEK, repeatOften = 2))
        // as an older version made it: weekly, in UTC
        google.events["cal1/${eventId(task)}"] = buildJsonObject {
            put("id", eventId(task))
            put("summary", "Task")
            put("recurrence", JsonArray(listOf(JsonPrimitive("RRULE:FREQ=WEEKLY"))))
        }

        assertEquals(CalendarRepository.Response.Success, network.trySync())
        assertEquals(
            "RRULE:FREQ=WEEKLY;INTERVAL=2",
            google.event(eventId(task))["recurrence"]!!.jsonArray.single().jsonPrimitive.content
        )

        val requests = google.requests.size
        network.trySync()
        assertEquals(requests, google.requests.size)
        assertTrue(queue().isEmpty())
    }
}
