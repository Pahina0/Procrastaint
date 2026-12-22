package ap.panini.procrastaint.ui.widget

import androidx.compose.runtime.Immutable
import androidx.lifecycle.viewModelScope
import ap.panini.procrastaint.data.entities.TaskSingle
import ap.panini.procrastaint.data.repositories.TaskRepository
import ap.panini.procrastaint.ui.agenda.components.formatAgendaHeaderDate
import ap.panini.procrastaint.ui.agenda.components.formatOverdueAge
import ap.panini.procrastaint.ui.viewmodel.CheckableTaskViewModel
import ap.panini.procrastaint.util.Date.formatMilliseconds
import ap.panini.procrastaint.util.Time
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

private const val SubscriptionStopTimeoutMillis = 5000L
private const val UpcomingDaysLimit = 7

/** A task row as the widget draws it; every label is pre-formatted against the state's "today". */
@Immutable
data class WidgetTaskRow(
    val task: TaskSingle,
    val timeLabel: String,
    val isCompleted: Boolean
)

@Immutable
data class WidgetDaySection(
    val dateMillis: Long,
    val label: String,
    val isToday: Boolean,
    val remainingCount: Int,
    val rows: List<WidgetTaskRow>
)

@Immutable
data class UpcomingWidgetUiState(
    /** Start of the day every relative label in this state was computed against. */
    val todayStart: Long = 0L,
    /** Bumped on every refresh so a refresh always yields a new state, even if nothing else changed. */
    val revision: Long = 0L,
    val overdue: List<WidgetTaskRow> = emptyList(),
    val days: List<WidgetDaySection> = emptyList()
) {
    val isEmpty: Boolean get() = overdue.isEmpty() && days.isEmpty()
}

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTime::class)
class UpcomingWidgetViewModel(
    taskRepository: TaskRepository,
    private val clock: Clock = Clock.System,
    private val timeZone: () -> TimeZone = { TimeZone.currentSystemDefault() }
) : CheckableTaskViewModel(taskRepository) {

    val recentlyCompleted: StateFlow<Set<Pair<Long, Long>>> = recentlyCompletedInternal

    private val todayStartFlow = MutableStateFlow(computeTodayStart())
    private val revisionFlow = MutableStateFlow(0L)

    val overdueTasks: StateFlow<List<TaskSingle>> =
        todayStartFlow.flatMapLatest { todayStart ->
            taskRepository.getOverdueTasks(todayStart)
        }
            .combine(recentlyCompletedInternal) { tasks, completed ->
                tasks.filter { task -> task.isVisible(completed) }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(SubscriptionStopTimeoutMillis),
                initialValue = emptyList()
            )

    val upcomingTasks: StateFlow<List<TaskSingle>> =
        todayStartFlow.flatMapLatest { todayStart ->
            taskRepository.getTasks(
                from = todayStart,
                to = endOfWindow(todayStart)
            )
        }
            .combine(recentlyCompletedInternal) { tasks, completed ->
                tasks.filter { task -> task.isVisible(completed) }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(SubscriptionStopTimeoutMillis),
                initialValue = emptyList()
            )

    val uiState: StateFlow<UpcomingWidgetUiState> =
        combine(
            todayStartFlow,
            revisionFlow,
            overdueTasks,
            upcomingTasks,
            recentlyCompletedInternal
        ) { todayStart, revision, overdue, upcoming, completed ->
            buildState(todayStart, revision, overdue, upcoming, completed)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(SubscriptionStopTimeoutMillis),
            initialValue = UpcomingWidgetUiState()
        )

    /**
     * Re-reads the current day (re-querying only if it changed) and forces a new [uiState] so that
     * relative labels and the user's time format are recomputed.
     */
    fun refresh() {
        todayStartFlow.value = computeTodayStart()
        revisionFlow.update { it + 1 }
    }

    fun toggleTaskCompletion(taskId: Long, eventTime: Long? = null) {
        viewModelScope.launch {
            refresh()
            val task = findTask(overdueTasks.value, taskId, eventTime)
                ?: findTask(upcomingTasks.value, taskId, eventTime)
                ?: return@launch
            checkTask(task)
        }
    }

    private fun computeTodayStart(): Long {
        val zone = timeZone()
        return clock.todayIn(zone).atStartOfDayIn(zone).toEpochMilliseconds()
    }

    private fun endOfWindow(todayStart: Long): Long {
        val zone = timeZone()
        return Instant.fromEpochMilliseconds(todayStart).toLocalDateTime(zone).date
            .plus(UpcomingDaysLimit, DateTimeUnit.DAY)
            .atStartOfDayIn(zone)
            .toEpochMilliseconds()
    }

    private fun buildState(
        todayStart: Long,
        revision: Long,
        overdue: List<TaskSingle>,
        upcoming: List<TaskSingle>,
        completed: Set<Pair<Long, Long>>
    ): UpcomingWidgetUiState {
        val zone = timeZone()
        // Labels are relative to the state's own day, never to whenever the widget happens to compose.
        val dayClock = FixedClock(Instant.fromEpochMilliseconds(todayStart))
        val today = dayClock.now().toLocalDateTime(zone).date

        // Right after midnight the upcoming query may briefly still hold yesterday's tasks:
        // treat anything before today as missed so the sections never disagree with the header.
        val (stale, current) = upcoming.partition { it.currentEventTime < todayStart }
        val missed = (overdue + stale.filter { it.completed == null })
            .filter { it.currentEventTime < todayStart }
            .distinctBy { it.key() }
            .sortedBy { it.currentEventTime }
            .map { task ->
                WidgetTaskRow(
                    task = task,
                    timeLabel = "${formatOverdueAge(task.currentEventTime, zone, dayClock)} · " +
                        task.currentEventTime.formatMilliseconds(TimeOnly, smart = false),
                    isCompleted = task.isCompleted(completed)
                )
            }

        val days = current
            .sortedBy { it.currentEventTime }
            .groupBy { Instant.fromEpochMilliseconds(it.currentEventTime).toLocalDateTime(zone).date }
            .map { (date, tasks) ->
                val rows = tasks.map { task ->
                    WidgetTaskRow(
                        task = task,
                        timeLabel = task.currentEventTime.formatMilliseconds(TimeOnly, smart = false),
                        isCompleted = task.isCompleted(completed)
                    )
                }
                val dateMillis = date.atStartOfDayIn(zone).toEpochMilliseconds()
                WidgetDaySection(
                    dateMillis = dateMillis,
                    label = formatAgendaHeaderDate(dateMillis, timeZone = zone, clock = dayClock),
                    isToday = date == today,
                    remainingCount = rows.count { !it.isCompleted },
                    rows = rows
                )
            }

        return UpcomingWidgetUiState(
            todayStart = todayStart,
            revision = revision,
            overdue = missed,
            days = days
        )
    }

    private fun findTask(tasks: List<TaskSingle>, taskId: Long, eventTime: Long?): TaskSingle? {
        return if (eventTime != null) {
            tasks.find { it.taskId == taskId && it.currentEventTime == eventTime }
                ?: tasks.find { it.taskId == taskId }
        } else {
            tasks.find { it.taskId == taskId }
        }
    }

    private class FixedClock(private val instant: Instant) : Clock {
        override fun now(): Instant = instant
    }

    private companion object {
        val TimeOnly = setOf(Time.HOUR, Time.MINUTE)

        fun TaskSingle.key() = Pair(taskId, currentEventTime)

        fun TaskSingle.isCompleted(recentlyCompleted: Set<Pair<Long, Long>>) =
            completed != null || key() in recentlyCompleted

        fun TaskSingle.isVisible(recentlyCompleted: Set<Pair<Long, Long>>) =
            completed == null || key() in recentlyCompleted
    }
}
