package ap.panini.procrastaint.data.repositories

import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskCompletion
import ap.panini.procrastaint.data.entities.TaskInfo
import ap.panini.procrastaint.data.entities.TaskMeta
import ap.panini.procrastaint.data.entities.TaskSingle
import ap.panini.procrastaint.notifications.NotificationManager
import ap.panini.procrastaint.util.Date
import ap.panini.procrastaint.util.Time
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.toInstant
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(ExperimentalTime::class)
class TaskOccurrencesTest {

    // has a daylight saving change inside the test window (2025-03-09)
    private val zone = TimeZoneContext.System.get("America/New_York")

    private fun at(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0) =
        LocalDateTime(year, month, day, hour, minute)
            .toInstant(zone, TransitionHandler.USE_OFFSET_BEFORE)
            .toEpochMilliseconds()

    private val windowFrom = at(2025, 3, 1)
    private val windowTo = at(2025, 4, 15)

    /**
     * The expansion algorithm before this change: step one repetition at a time from the start, keyed by task id.
     * New code must produce exactly the same occurrences, otherwise saved completions stop matching.
     */
    private fun referenceExpand(rows: List<TaskSingle>, from: Long, to: Long): List<TaskSingle> {
        val unique = mutableListOf<TaskSingle>()
        val completed = mutableMapOf<Long, MutableMap<Long, Long>>()
        for (row in rows) {
            if (row.completed != null) {
                completed.getOrPut(row.taskId) { mutableMapOf() }[row.currentEventTime] = row.completionId
            }
            if (unique.isEmpty() || row.metaId != unique.last().metaId) unique += row
        }
        return unique.flatMap { referenceRepeats(it, from, to, completed[it.taskId].orEmpty()) }
            .sortedBy { it.currentEventTime }
    }

    private fun referenceRepeats(task: TaskSingle, from: Long, to: Long, completed: Map<Long, Long>): List<TaskSingle> {
        val repeatTag = task.repeatTag
        val repeatOften = task.repeatOften
        if (repeatTag == null || repeatOften == null) {
            return listOf(task.copy(currentEventTime = task.startTime ?: 0))
        }
        val items = mutableListOf<TaskSingle>()
        val toTime = Instant.fromEpochMilliseconds(min(task.endTime ?: to, to))
        var cur = Instant.fromEpochMilliseconds(task.startTime ?: Date.getTodayStart())
        val fromTime = Instant.fromEpochMilliseconds(from)
        while (cur < fromTime) cur = repeatTag.incrementBy(cur, repeatOften, zone)
        while (cur <= toTime) {
            val ms = cur.toEpochMilliseconds()
            items += task.copy(
                currentEventTime = ms,
                completed = if (ms in completed) ms else null,
                completionId = completed[ms] ?: 0
            )
            cur = repeatTag.incrementBy(cur, repeatOften, zone)
        }
        return items
    }

    private fun row(
        metaId: Long,
        start: Long?,
        repeat: Time?,
        often: Int?,
        end: Long? = null,
        completedAt: Long? = null,
        completionId: Long = 0
    ) = TaskSingle(
        taskId = metaId,
        metaId = metaId,
        completionId = completionId,
        title = "task $metaId",
        description = "",
        completed = completedAt,
        startTime = start,
        endTime = end,
        repeatTag = repeat,
        repeatOften = often,
        currentEventTime = completedAt ?: -1
    )

    /** Rows for a repeating meta with a completion on every [everyNth] occurrence, inside and before the window. */
    private fun rowsWithCompletions(
        metaId: Long,
        start: Long,
        repeat: Time,
        often: Int,
        end: Long? = null,
        everyNth: Int = 3
    ): List<TaskSingle> {
        val plain = row(metaId, start, repeat, often, end)
        val occurrences = referenceExpand(listOf(plain), 0, windowTo)
        val done = occurrences.filterIndexed { i, _ -> i % everyNth == 0 }
        if (done.isEmpty()) return listOf(plain)
        return done.mapIndexed { i, occurrence ->
            row(metaId, start, repeat, often, end, occurrence.currentEventTime, metaId * 100_000 + i + 1)
        }
    }

    private val cases: List<Pair<String, List<TaskSingle>>> by lazy {
        listOf(
            "hourly for 2 years" to rowsWithCompletions(1, at(2023, 3, 1, 9), Time.HOUR, 1, everyNth = 50),
            "every 5 hours" to rowsWithCompletions(2, at(2024, 1, 1, 7, 30), Time.HOUR, 5, everyNth = 7),
            "every 15 minutes" to rowsWithCompletions(3, at(2025, 2, 27, 23, 50), Time.MINUTE, 15, everyNth = 40),
            "daily, starts in the DST gap" to rowsWithCompletions(4, at(2024, 3, 10, 2, 30), Time.DAY, 1),
            "daily" to rowsWithCompletions(5, at(2023, 5, 4, 8), Time.DAY, 1),
            "weekly" to rowsWithCompletions(6, at(2023, 6, 6, 18), Time.WEEK, 1),
            "monthly on the 31st" to rowsWithCompletions(7, at(2023, 1, 31, 10), Time.MONTH, 1, everyNth = 1),
            "repeats removed mid-window" to rowsWithCompletions(
                8,
                at(2024, 2, 1, 6),
                Time.DAY,
                2,
                end = at(2025, 3, 20)
            ),
        )
    }

    @Test
    fun testExpansionMatchesStepByStep() {
        for ((name, rows) in cases) {
            val expected = referenceExpand(rows, windowFrom, windowTo)
            val actual = expandTaskRows(rows, emptyMap(), windowFrom, windowTo, timeZone = zone)
            assertTrue(expected.isNotEmpty(), name)
            assertEquals(expected, actual, name)
            assertTrue(actual.any { it.completed != null }, "$name should have completions in the window")
        }
    }

    @Test
    fun testOnlyWindowCompletionsAreNeeded() {
        for ((name, rows) in cases) {
            // what the windowed SQL join returns
            val windowed = rows.filter { it.completed == null || it.currentEventTime in windowFrom..windowTo }
                .ifEmpty { listOf(rows.first().copy(completed = null, completionId = 0, currentEventTime = -1)) }
            assertEquals(
                expandTaskRows(rows, emptyMap(), windowFrom, windowTo, timeZone = zone),
                expandTaskRows(windowed, emptyMap(), windowFrom, windowTo, timeZone = zone),
                name
            )
        }
    }

    @Test
    fun testCompletedTaskWithoutTimeStaysCompleted() = runBlocking<Unit> {
        val repository = TaskRepository(FakeTaskDao())
        repository.insertTask(Task(taskInfo = TaskInfo(title = "No time"), meta = listOf(TaskMeta())))

        val today = Date.getTodayStart()
        val task = repository.getTasks(from = today, includeNoTimeTasks = true).first().single()
        repository.completeTask(task)

        val after = repository.getTasks(from = today, includeNoTimeTasks = true).first().single()
        assertNotNull(after.completed)
    }

    private fun recordingNotificationManager(): Pair<NotificationManager, Channel<NotificationManager.CallbackBundle>> {
        val channel = Channel<NotificationManager.CallbackBundle>(Channel.UNLIMITED)
        val manager = NotificationManager()
        manager.callback = { channel.trySend(it) }
        return manager to channel
    }

    private suspend fun Channel<NotificationManager.CallbackBundle>.drain(): List<NotificationManager.CallbackBundle> {
        val first = withTimeout(5_000) { receive() }
        val rest = mutableListOf(first)
        while (true) rest += withTimeoutOrNull(300) { receive() } ?: break
        return rest
    }

    /** Inserts an hourly task with a plain repository, so its notification side effects aren't recorded. */
    private suspend fun insertHourlyTask(dao: FakeTaskDao): Task {
        val start = Clock.System.now().toEpochMilliseconds() - 1.hours.inWholeMilliseconds
        TaskRepository(dao).insertTask(
            Task(
                taskInfo = TaskInfo(title = "Hourly"),
                meta = listOf(TaskMeta(startTime = start, repeatTag = Time.HOUR, repeatOften = 1))
            )
        )
        return dao.getTask(1)
    }

    @Test
    fun testDeletingRepeatingTaskCancelsItsNotifications() = runBlocking<Unit> {
        val dao = FakeTaskDao()
        val task = insertHourlyTask(dao)
        val (manager, events) = recordingNotificationManager()

        TaskRepository(dao, notificationManager = manager).deleteTask(task)

        val deleted = events.drain()
        // previously nothing was cancelled because the rows were already gone when notifications were looked up
        assertTrue(deleted.size >= 30, "expected the next day's hourly notifications, got ${deleted.size}")
        assertTrue(deleted.all { it is NotificationManager.CallbackBundle.Delete })
    }

    @Test
    fun testRemovingFutureRepeatsCancelsLaterNotifications() = runBlocking<Unit> {
        val dao = FakeTaskDao()
        val task = insertHourlyTask(dao)
        val (manager, events) = recordingNotificationManager()

        val cutoff = Clock.System.now().toEpochMilliseconds() + 5.hours.inWholeMilliseconds
        TaskRepository(dao, notificationManager = manager).removeFutureRepeats(task, from = cutoff)

        val deleted = events.drain()
        assertTrue(deleted.size >= 25, "expected notifications after the cutoff, got ${deleted.size}")
        assertTrue(deleted.all { it is NotificationManager.CallbackBundle.Delete && it.scheduledTime > cutoff })
        assertEquals(cutoff, dao.getTask(1).meta.single().endTime)
    }

    @Test
    fun testOverdueSkipsCompletedOneOffTasksInQuery() = runBlocking<Unit> {
        val dao = FakeTaskDao()
        val repository = TaskRepository(dao)
        repository.insertTask(Task(taskInfo = TaskInfo(title = "Done"), meta = listOf(TaskMeta(startTime = 1_000L))))
        repository.addCompletion(TaskCompletion(completionTime = 1_500L, forTime = 1_000L, taskId = 1, metaId = 1))

        assertTrue(repository.getOverdueTasks(2_000L).first().isEmpty())
        assertEquals(1, dao.overdueQueries)
        assertEquals(1, dao.completionCount())
    }
}
