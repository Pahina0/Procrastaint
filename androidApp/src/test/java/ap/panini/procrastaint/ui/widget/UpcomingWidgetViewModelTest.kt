package ap.panini.procrastaint.ui.widget

import androidx.lifecycle.viewModelScope
import ap.panini.procrastaint.data.database.dao.TaskDao
import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskCompletion
import ap.panini.procrastaint.data.entities.TaskInfo
import ap.panini.procrastaint.data.entities.TaskMeta
import ap.panini.procrastaint.data.entities.TaskSingle
import ap.panini.procrastaint.data.entities.TaskTag
import ap.panini.procrastaint.data.entities.TaskTagCrossRef
import ap.panini.procrastaint.data.models.ResolvedDateTimeFormat
import ap.panini.procrastaint.data.repositories.TaskRepository
import ap.panini.procrastaint.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.toInstant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

private const val OneHourMillis = 3600000L
private const val OneDayMillis = 86400000L
private const val UndoDelayMillis = 1501L

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTime::class)
class UpcomingWidgetViewModelTest {

    private class MutableClock(var instant: Instant) : Clock {
        override fun now(): Instant = instant
    }

    // Row time labels are formatted in the system zone, so build fixtures in it as well.
    private val zone = TimeZoneContext.System.currentTimeZone()

    // 2026-12-22 15:00 local; day starts are computed from this clock, not the machine's.
    private val clock = MutableClock(
        LocalDateTime(2026, 12, 22, 15, 0).toInstant(zone, TransitionHandler.USE_OFFSET_BEFORE)
    )
    private val todayStart = LocalDateTime(2026, 12, 22, 0, 0)
        .toInstant(zone, TransitionHandler.USE_OFFSET_BEFORE)
        .toEpochMilliseconds()
    private val originalDisplayConfig = Date.displayConfig

    private val testDispatcher = UnconfinedTestDispatcher()

    private lateinit var fakeTaskDao: FakeTaskDaoStub
    private lateinit var fakeTaskRepository: FakeTaskRepository
    private val createdViewModels = mutableListOf<UpcomingWidgetViewModel>()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        fakeTaskDao = FakeTaskDaoStub()
        fakeTaskRepository = FakeTaskRepository(fakeTaskDao)
        Date.displayConfig = ResolvedDateTimeFormat(use24Hour = false, useEuropeanDate = false)
    }

    @AfterTest
    fun tearDown() {
        createdViewModels.forEach { it.viewModelScope.cancel() }
        createdViewModels.clear()
        Dispatchers.resetMain()
        Date.displayConfig = originalDisplayConfig
    }

    private fun createViewModel(): UpcomingWidgetViewModel {
        val vm = UpcomingWidgetViewModel(fakeTaskRepository, clock) { zone }
        createdViewModels.add(vm)
        return vm
    }

    @Test
    fun testOverdueTasksEmitsIncompleteTasksDueBeforeToday() = runTest {
        val overdueTask = createTask(id = 1L, title = "Overdue task", eventTime = todayStart - OneDayMillis)

        fakeTaskRepository.overdueTasksFlow.value = listOf(overdueTask)

        val viewModel = createViewModel()
        backgroundScope.launch(testDispatcher) {
            viewModel.overdueTasks.collect()
        }

        assertEquals(1, viewModel.overdueTasks.value.size)
        assertEquals("Overdue task", viewModel.overdueTasks.value.first().title)
        assertEquals(todayStart, fakeTaskRepository.queriedOverdueBefore)
    }

    @Test
    fun testUpcomingTasksEmitsTasksFromTodayOnwards() = runTest {
        val upcomingTask = createTask(id = 2L, title = "Upcoming task", eventTime = todayStart + OneHourMillis)

        fakeTaskRepository.upcomingTasksFlow.value = listOf(upcomingTask)

        val viewModel = createViewModel()
        backgroundScope.launch(testDispatcher) {
            viewModel.upcomingTasks.collect()
        }

        assertEquals(1, viewModel.upcomingTasks.value.size)
        assertEquals("Upcoming task", viewModel.upcomingTasks.value.first().title)
        assertEquals(todayStart, fakeTaskRepository.queriedTasksFrom)
    }

    @Test
    fun testToggleTaskCompletionResolvesOverdueTasks() = runTest {
        val overdueTask = createTask(id = 10L, title = "Overdue 10", eventTime = todayStart - OneHourMillis)

        fakeTaskRepository.overdueTasksFlow.value = listOf(overdueTask)

        val viewModel = createViewModel()
        backgroundScope.launch(testDispatcher) {
            viewModel.overdueTasks.collect()
        }

        viewModel.toggleTaskCompletion(overdueTask.taskId, overdueTask.currentEventTime)

        val completedKey = Pair(overdueTask.taskId, overdueTask.currentEventTime)
        assertTrue(viewModel.recentlyCompleted.value.contains(completedKey))
        assertEquals(0, fakeTaskRepository.addedCompletions.size)

        advanceTimeBy(UndoDelayMillis)

        assertEquals(1, fakeTaskRepository.addedCompletions.size)
        assertEquals(overdueTask.taskId, fakeTaskRepository.addedCompletions.first().taskId)
        assertFalse(viewModel.recentlyCompleted.value.contains(completedKey))
    }

    @Test
    fun testToggleTaskCompletionResolvesUpcomingTasks() = runTest {
        val upcomingTask = createTask(id = 20L, title = "Upcoming 20", eventTime = todayStart + OneHourMillis)

        fakeTaskRepository.upcomingTasksFlow.value = listOf(upcomingTask)

        val viewModel = createViewModel()
        backgroundScope.launch(testDispatcher) {
            viewModel.upcomingTasks.collect()
        }

        viewModel.toggleTaskCompletion(upcomingTask.taskId, upcomingTask.currentEventTime)

        val completedKey = Pair(upcomingTask.taskId, upcomingTask.currentEventTime)
        assertTrue(viewModel.recentlyCompleted.value.contains(completedKey))
        assertEquals(0, fakeTaskRepository.addedCompletions.size)

        advanceTimeBy(UndoDelayMillis)

        assertEquals(1, fakeTaskRepository.addedCompletions.size)
        assertEquals(upcomingTask.taskId, fakeTaskRepository.addedCompletions.first().taskId)
        assertFalse(viewModel.recentlyCompleted.value.contains(completedKey))
    }

    @Test
    fun testUiStateGroupsByDayWithRelativeLabels() = runTest {
        fakeTaskRepository.upcomingTasksFlow.value = listOf(
            createTask(id = 1L, title = "Later today", eventTime = todayStart + 20 * OneHourMillis),
            createTask(id = 2L, title = "Tomorrow task", eventTime = todayStart + OneDayMillis + OneHourMillis),
            createTask(id = 3L, title = "Earlier today", eventTime = todayStart + 9 * OneHourMillis)
        )

        val viewModel = createViewModel()
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect() }

        val state = viewModel.uiState.value
        assertEquals(todayStart, state.todayStart)
        assertEquals(listOf("Today", "Tomorrow"), state.days.map { it.label })
        assertTrue(state.days.first().isToday)
        assertEquals(listOf("Earlier today", "Later today"), state.days.first().rows.map { it.task.title })
        assertEquals(2, state.days.first().remainingCount)
        // Rows under a day header carry only the time, never a relative day word.
        assertEquals("9:00AM", state.days.first().rows.first().timeLabel)
    }

    @Test
    fun testMidnightRolloverShiftsLabelsAndMovesUnfinishedTasksToMissed() = runTest {
        fakeTaskRepository.upcomingTasksFlow.value = listOf(
            createTask(id = 1L, title = "Today task", eventTime = todayStart + 18 * OneHourMillis),
            createTask(id = 2L, title = "Tomorrow task", eventTime = todayStart + OneDayMillis + OneHourMillis)
        )

        val viewModel = createViewModel()
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect() }
        assertEquals(listOf("Today", "Tomorrow"), viewModel.uiState.value.days.map { it.label })

        // The clock passes midnight; the repository has not re-emitted anything yet.
        clock.instant = Instant.fromEpochMilliseconds(todayStart + OneDayMillis + 5 * 60_000L)
        viewModel.refresh()

        val state = viewModel.uiState.value
        assertEquals(todayStart + OneDayMillis, state.todayStart)
        assertEquals(todayStart + OneDayMillis, fakeTaskRepository.queriedOverdueBefore)
        assertEquals(listOf("Today"), state.days.map { it.label })
        assertEquals("Tomorrow task", state.days.single().rows.single().task.title)
        assertEquals("Today task", state.overdue.single().task.title)
        assertEquals("Yesterday · 6:00PM", state.overdue.single().timeLabel)
    }

    @Test
    fun testRefreshAlwaysProducesNewStateEvenWhenDataIsUnchanged() = runTest {
        fakeTaskRepository.upcomingTasksFlow.value = listOf(
            createTask(id = 1L, title = "Task", eventTime = todayStart + 18 * OneHourMillis)
        )

        val viewModel = createViewModel()
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect() }
        val before = viewModel.uiState.value

        viewModel.refresh()

        val after = viewModel.uiState.value
        assertNotEquals(before, after)
        assertEquals(before.days, after.days)
    }

    @Test
    fun testPreviewStateShowsTodayAndTomorrow() {
        val state = previewState(clock, zone)

        assertEquals(todayStart, state.todayStart)
        assertTrue(state.overdue.isEmpty())
        assertEquals(listOf("Today", "Tomorrow"), state.days.map { it.label })
        assertEquals(listOf("Gym", "Do laundry"), state.days.first().rows.map { it.task.title })
        assertEquals(listOf("Doctor visit"), state.days.last().rows.map { it.task.title })
    }

    private fun createTask(
        id: Long,
        title: String,
        eventTime: Long,
        completed: Long? = null
    ): TaskSingle = TaskSingle(
        taskId = id,
        metaId = id,
        completionId = 0L,
        title = title,
        description = "",
        completed = completed,
        startTime = eventTime,
        endTime = eventTime + OneHourMillis,
        repeatTag = null,
        repeatOften = null,
        currentEventTime = eventTime,
        tags = emptyList()
    )

    private class FakeTaskRepository(taskDao: TaskDao) : TaskRepository(taskDao) {
        val overdueTasksFlow = MutableStateFlow<List<TaskSingle>>(emptyList())
        val upcomingTasksFlow = MutableStateFlow<List<TaskSingle>>(emptyList())
        val addedCompletions = mutableListOf<TaskCompletion>()

        var queriedOverdueBefore: Long? = null
        var queriedTasksFrom: Long? = null

        override fun getOverdueTasks(before: Long): Flow<List<TaskSingle>> {
            queriedOverdueBefore = before
            return overdueTasksFlow
        }

        override fun getTasks(
            from: Long,
            to: Long?,
            taskId: Long?,
            tagId: Long?,
            maxRepetition: Long,
            includeNoTimeTasks: Boolean
        ): Flow<List<TaskSingle>> {
            queriedTasksFrom = from
            return upcomingTasksFlow
        }

        override suspend fun addCompletion(taskCompletion: TaskCompletion) {
            addedCompletions.add(taskCompletion)
        }
    }

    @Suppress("EmptyFunctionBlock")
    private class FakeTaskDaoStub : TaskDao {
        override suspend fun insertTag(taskTag: TaskTag): Long = 0L
        override suspend fun updateTag(taskTag: TaskTag) {}
        override suspend fun getTagOrNull(title: String): TaskTag? = null
        override suspend fun updateTaskInfo(taskInfo: TaskInfo) {}
        override suspend fun insertTagCrossRef(taskTagCrossRef: TaskTagCrossRef): Long = 0L
        override suspend fun insertTaskInfo(taskInfo: TaskInfo): Long = 0L
        override suspend fun insertTaskMeta(taskMeta: TaskMeta): Long = 0L
        override suspend fun updateTaskMeta(taskMeta: TaskMeta) {}
        override suspend fun insertTaskCompletion(taskCompletion: TaskCompletion): Long = 0L
        override suspend fun deleteTaskCompletion(taskCompletion: TaskCompletion) {}
        override suspend fun deleteTask(task: TaskInfo) {}
        override suspend fun deleteTag(tag: TaskTag) {}
        override suspend fun getTaskTagCrossRef(tagId: Long): List<TaskTagCrossRef> = emptyList()
        override suspend fun deleteTagsCrossRef(taskId: Long) {}
        override fun getTagCrossRefs(): Flow<List<TaskTagCrossRef>> = MutableStateFlow(emptyList())
        override fun getTags(): Flow<List<TaskTag>> = MutableStateFlow(emptyList())
        override suspend fun getTagsStarting(title: String): List<TaskTag> = emptyList()
        override suspend fun getTag(id: Long): TaskTag = error("stub")
        override suspend fun getTask(id: Long): Task = error("stub")
        override suspend fun getTaskOrNull(id: Long): Task? = null
        override suspend fun getCompletion(id: Long): TaskCompletion = error("stub")
        override suspend fun getAllTaskIds(): List<Long> = error("stub")
        override fun getTasks(
            from: Long,
            to: Long?,
            taskId: Long?,
            tagId: Long?,
            includeNoTimeTasks: Boolean
        ): Flow<List<TaskSingle>> = MutableStateFlow(emptyList())

        override fun getOverdueTasks(before: Long): Flow<List<TaskSingle>> = MutableStateFlow(emptyList())
    }
}
