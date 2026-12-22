package ap.panini.procrastaint.ui.agenda

import androidx.lifecycle.viewModelScope
import ap.panini.procrastaint.data.entities.ExternalCalendarEvent
import ap.panini.procrastaint.data.entities.TaskSingle
import ap.panini.procrastaint.data.entities.TaskTag
import ap.panini.procrastaint.data.repositories.DeviceCalendarRepository
import ap.panini.procrastaint.data.repositories.PreferenceRepository
import ap.panini.procrastaint.data.repositories.TaskRepository
import ap.panini.procrastaint.data.repositories.calendars.GoogleCalendarRepository
import ap.panini.procrastaint.ui.viewmodel.CheckableTaskViewModel
import ap.panini.procrastaint.util.Date
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration.Companion.days
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

private const val ExtendedWindowDays = 60L

/** How many days "Show earlier days" reveals per tap. */
private const val EarlierStepDays = 7

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTime::class)
class AgendaViewModel(
    taskRepository: TaskRepository,
    private val preferenceRepository: PreferenceRepository,
    private val deviceCalendarRepository: DeviceCalendarRepository? = null,
    private val googleCalendarRepository: GoogleCalendarRepository? = null,
    private val todayStartProvider: () -> Long = { Date.getTodayStart() }
) : CheckableTaskViewModel(taskRepository) {

    private val todayStartFlow = MutableStateFlow(todayStartProvider())
    private val focusedDateFlow = MutableStateFlow(todayStartProvider())

    /**
     * First day the agenda shows. Starts at today, so the default view is unchanged, and only moves
     * back when the user asks for past days (selecting one, or "Show earlier days").
     */
    private val earliestDateFlow = MutableStateFlow(todayStartProvider())
    private val selectedTagIdFlow = MutableStateFlow<Long?>(null)
    private val searchQueryFlow = MutableStateFlow("")
    private val rawScheduledTasks = MutableStateFlow<List<TaskSingle>>(emptyList())
    private val rawExternalEventsByDate = MutableStateFlow<Map<Long, List<ExternalCalendarEvent>>>(emptyMap())
    private val externalEventsRefresh = MutableStateFlow(0)

    private val _uiState = MutableStateFlow(
        AgendaUiState(
            focusedDate = todayStartProvider(),
            earliestDate = todayStartProvider(),
            hasDeviceCalendarPermission = deviceCalendarRepository?.hasPermission() ?: false,
            isGoogleLoggedIn = false
        )
    )
    val uiState: StateFlow<AgendaUiState> = _uiState.asStateFlow()

    val recentlyCompleted: StateFlow<Set<Pair<Long, Long>>> = recentlyCompletedInternal

    private val _scrollToTodayEvent = MutableSharedFlow<Long>(extraBufferCapacity = 1)
    val scrollToTodayEvent: SharedFlow<Long> = _scrollToTodayEvent.asSharedFlow()

    fun scrollToToday() {
        val today = todayStartProvider()
        // Returning to today also collapses any history that was opened.
        earliestDateFlow.value = today
        _uiState.update { it.copy(earliestDate = today) }
        setFocusedDate(today)
        _scrollToTodayEvent.tryEmit(today)
    }

    /** Reveals the week before the earliest day currently shown. */
    fun showEarlierDays() {
        val earlier = getStartOfDay(
            earliestDateFlow.value - EarlierStepDays.days.inWholeMilliseconds
        )
        earliestDateFlow.value = earlier
        _uiState.update { it.copy(earliestDate = earlier) }
    }

    init {
        viewModelScope.launch {
            todayStartFlow.flatMapLatest { todayStart ->
                taskRepository.getOverdueTasks(todayStart)
                    .combine(recentlyCompletedInternal) { tasks, recentlyCompleted ->
                        tasks.filter { task ->
                            Pair(task.taskId, task.currentEventTime) !in recentlyCompleted
                        }
                    }
            }.collect { overdue ->
                _uiState.update { it.copy(overdueTasks = overdue) }
            }
        }

        // The agenda window and the focused month share one task query when their ranges overlap or touch;
        // otherwise each gets its own query, so a far-away month never pulls in everything in between.
        val windowFlow = combine(
            todayStartFlow,
            focusedDateFlow,
            earliestDateFlow
        ) { todayStart, focusedDate, earliest ->
            val (monthStart, monthEnd) = getMonthRange(focusedDate)
            LoadWindow(
                scheduledFrom = minOf(todayStart, earliest),
                scheduledTo = maxOf(todayStart, focusedDate) + ExtendedWindowDays.days.inWholeMilliseconds - 1,
                monthStart = monthStart,
                monthEnd = monthEnd
            )
        }.distinctUntilChanged()

        viewModelScope.launch {
            // Each result is split by the window it was queried for, so a newer window never filters
            // an older window's tasks while its own query is still loading.
            windowFlow
                .flatMapLatest { window -> loadWindowTasks(window) }
                .collect { (scheduled, month) ->
                    rawScheduledTasks.value = scheduled
                    _uiState.update { it.copy(monthTasksByDate = month) }
                }
        }

        viewModelScope.launch {
            combine(
                rawScheduledTasks,
                selectedTagIdFlow,
                searchQueryFlow
            ) { tasks, tagId, query ->
                filterAndGroupScheduledTasks(tasks, tagId, query)
            }.collect { grouped ->
                _uiState.update { it.copy(scheduledTasksByDate = grouped) }
            }
        }

        viewModelScope.launch {
            taskRepository.getTags().collect { tagsList ->
                _uiState.update { it.copy(tags = tagsList) }
            }
        }

        viewModelScope.launch {
            combine(rawExternalEventsByDate, selectedTagIdFlow) { events, tagId ->
                if (tagId != null) emptyMap() else events
            }.collect { filteredEvents ->
                _uiState.update { it.copy(externalEventsByDate = filteredEvents) }
            }
        }

        googleCalendarRepository?.let { googleRepo ->
            viewModelScope.launch {
                googleRepo.isLoggedIn().collect { loggedIn ->
                    _uiState.update { it.copy(isGoogleLoggedIn = loggedIn) }
                }
            }
        }

        // Single pipeline for device calendar events: reloads only when the setting, the day, the focused week
        // or a manual refresh changes, and cancels a stale load when a newer one starts.
        deviceCalendarRepository?.let { deviceRepo ->
            viewModelScope.launch {
                combine(
                    preferenceRepository.getShowDeviceCalendar().distinctUntilChanged(),
                    todayStartFlow,
                    focusedDateFlow.map { it / 7.days.inWholeMilliseconds }.distinctUntilChanged(),
                    earliestDateFlow,
                    externalEventsRefresh
                ) { showDevice, _, _, _, _ -> showDevice }
                    .mapLatest { showDevice -> loadExternalEvents(deviceRepo, showDevice) }
                    .collect { (hasPermission, grouped) ->
                        rawExternalEventsByDate.value = grouped
                        _uiState.update { it.copy(hasDeviceCalendarPermission = hasPermission) }
                    }
            }
        }
    }

    /**
     * Moves focus without changing which days the feed shows. Used for scroll-sync and for browsing
     * months, so flipping back through months doesn't load everything in between.
     */
    fun setFocusedDate(date: Long) {
        focusedDateFlow.value = date
        _uiState.update { it.copy(focusedDate = date) }
    }

    /**
     * The user picked a specific day (week strip or month grid). A past day pulls the feed's start
     * back to it so the feed can show it.
     */
    fun selectDate(date: Long) {
        val earliest = minOf(earliestDateFlow.value, getStartOfDay(date))
        earliestDateFlow.value = earliest
        focusedDateFlow.value = date
        _uiState.update { it.copy(focusedDate = date, earliestDate = earliest) }
    }

    fun toggleMonthExpansion() {
        _uiState.update { it.copy(isMonthExpanded = !it.isMonthExpanded) }
    }

    fun selectTag(tagId: Long?) {
        val newTagId = if (selectedTagIdFlow.value == tagId) null else tagId
        selectedTagIdFlow.value = newTagId
        _uiState.update { it.copy(selectedTagId = newTagId) }
    }

    fun setSearchQuery(query: String) {
        searchQueryFlow.value = query
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun moveAllOverdueToToday() {
        viewModelScope.launch {
            taskRepository.moveOverdueTasksToDate(_uiState.value.overdueTasks, todayStartFlow.value)
        }
    }

    override fun checkTask(task: TaskSingle) {
        super.checkTask(task)
    }

    fun refresh() {
        val previousToday = todayStartFlow.value
        val newToday = todayStartProvider()
        // If no history was opened, keep the agenda starting at today when the day rolls over.
        if (earliestDateFlow.value >= previousToday) {
            earliestDateFlow.value = newToday
            _uiState.update { it.copy(earliestDate = newToday) }
        }
        todayStartFlow.value = newToday
        _uiState.update {
            it.copy(hasDeviceCalendarPermission = deviceCalendarRepository?.hasPermission() ?: false)
        }
        loadExternalEvents()
    }

    fun isValidTag(tag: TaskTag): Boolean {
        // tags are already loaded into the UI state, so no database read is needed
        val found = _uiState.value.tags.firstOrNull { it.title == tag.title } ?: return true
        return found.tagId == tag.tagId
    }

    fun saveTag(tag: TaskTag) {
        viewModelScope.launch {
            taskRepository.upsertTaskTag(tag)
        }
    }

    fun loadExternalEvents() {
        externalEventsRefresh.value++
    }

    private suspend fun loadExternalEvents(
        deviceRepo: DeviceCalendarRepository,
        showDevice: Boolean
    ): Pair<Boolean, Map<Long, List<ExternalCalendarEvent>>> {
        val hasPermission = deviceRepo.hasPermission()
        val today = todayStartProvider()
        val focused = focusedDateFlow.value
        val from = minOf(today, earliestDateFlow.value)
        val to = maxOf(today, focused) + ExtendedWindowDays.days.inWholeMilliseconds - 1

        val deviceEvents = if (hasPermission && showDevice) {
            deviceRepo.getEvents(from, to)
        } else {
            emptyList()
        }

        val uniqueEvents = deviceEvents.distinctBy {
            "${it.title.trim().lowercase()}_${it.startTime}_${it.endTime}"
        }

        return Pair(hasPermission, uniqueEvents.groupBy { getStartOfDay(it.startTime) })
    }

    /**
     * Tasks for [window]: the agenda window's tasks and the focused month's tasks grouped by day.
     */
    private fun loadWindowTasks(window: LoadWindow): Flow<Pair<List<TaskSingle>, Map<Long, List<TaskSingle>>>> {
        fun query(from: Long, to: Long) = taskRepository.getTasks(from = from, to = to, includeNoTimeTasks = true)

        val tasks = if (window.rangesTouch) {
            query(window.queryFrom, window.queryTo).map { Pair(it, it) }
        } else {
            combine(
                query(window.scheduledFrom, window.scheduledTo),
                query(window.monthStart, window.monthEnd)
            ) { scheduled, month -> Pair(scheduled, month) }
        }

        return tasks.map { (scheduled, month) ->
            Pair(
                scheduled.filter { it.isWithin(window.scheduledFrom, window.scheduledTo) },
                month
                    .filter { it.isWithin(window.monthStart, window.monthEnd) }
                    .groupBy { getStartOfDay(it.currentEventTime) }
            )
        }
    }

    private fun filterAndGroupScheduledTasks(
        tasks: List<TaskSingle>,
        selectedTagId: Long?,
        searchQuery: String
    ): Map<Long, List<TaskSingle>> {
        var filtered = tasks
        if (selectedTagId != null) {
            filtered = filtered.filter { task ->
                task.tags.any { it.tagId == selectedTagId }
            }
        }
        if (searchQuery.isNotBlank()) {
            val q = searchQuery.trim().lowercase()
            filtered = filtered.filter { task ->
                task.title.lowercase().contains(q) ||
                    task.description.lowercase().contains(q) ||
                    task.tags.any { it.title.lowercase().contains(q) }
            }
        }
        return filtered.groupBy { task ->
            if (task.currentEventTime > 0) {
                getStartOfDay(task.currentEventTime)
            } else {
                todayStartFlow.value
            }
        }
    }
}

/**
 * Time ranges the agenda needs: the scrolling agenda window and the focused month.
 * [queryFrom]..[queryTo] covers both and is only queried when [rangesTouch].
 */
private data class LoadWindow(
    val scheduledFrom: Long,
    val scheduledTo: Long,
    val monthStart: Long,
    val monthEnd: Long
) {
    /** Whether the two ranges overlap or sit next to each other, so one query can cover both. */
    val rangesTouch: Boolean get() = scheduledFrom <= monthEnd + 1 && monthStart <= scheduledTo + 1

    val queryFrom: Long get() = minOf(scheduledFrom, monthStart)
    val queryTo: Long get() = maxOf(scheduledTo, monthEnd)
}

/**
 * Whether a task belongs to [from]..[to]. Tasks without a time have no event time and always belong,
 * matching what a query with includeNoTimeTasks returns for any window.
 */
private fun TaskSingle.isWithin(from: Long, to: Long): Boolean =
    currentEventTime <= 0 || currentEventTime in from..to

@OptIn(ExperimentalTime::class)
internal fun getStartOfDay(timestamp: Long): Long {
    if (timestamp <= 0L) return Date.getTodayStart()
    val localDateTime = Instant.fromEpochMilliseconds(timestamp)
        .toLocalDateTime(TimeZoneContext.System.currentTimeZone())
    return LocalDateTime(
        year = localDateTime.year,
        month = localDateTime.month,
        day = localDateTime.day,
        hour = 0,
        minute = 0,
        second = 0,
        nanosecond = 0
    ).toInstant(TimeZoneContext.System.currentTimeZone(), TransitionHandler.USE_OFFSET_BEFORE).toEpochMilliseconds()
}

@OptIn(ExperimentalTime::class)
internal fun getMonthRange(timestamp: Long): Pair<Long, Long> {
    val date = Instant.fromEpochMilliseconds(timestamp)
        .toLocalDateTime(TimeZoneContext.System.currentTimeZone()).date
    val startOfMonth = LocalDate(date.year, date.month, 1)
    val startOfMonthMillis = LocalDateTime(startOfMonth.year, startOfMonth.month, 1, 0, 0, 0, 0)
        .toInstant(TimeZoneContext.System.currentTimeZone(), TransitionHandler.USE_OFFSET_BEFORE).toEpochMilliseconds()
    val nextMonth = startOfMonth.plus(1, DateTimeUnit.MONTH)
    val startOfNextMonthMillis = LocalDateTime(nextMonth.year, nextMonth.month, 1, 0, 0, 0, 0)
        .toInstant(TimeZoneContext.System.currentTimeZone(), TransitionHandler.USE_OFFSET_BEFORE).toEpochMilliseconds()
    return Pair(startOfMonthMillis, startOfNextMonthMillis - 1)
}
