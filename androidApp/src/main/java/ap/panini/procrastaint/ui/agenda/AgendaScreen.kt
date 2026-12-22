package ap.panini.procrastaint.ui.agenda

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ap.panini.procrastaint.ui.MainActivityViewModel
import ap.panini.procrastaint.ui.agenda.components.AgendaFeed
import ap.panini.procrastaint.ui.agenda.components.CollapsibleCalendarHeader
import ap.panini.procrastaint.ui.agenda.components.TagChipRow
import ap.panini.procrastaint.ui.agenda.util.CalendarIntentUtils
import ap.panini.procrastaint.ui.components.ScreenScaffold
import ap.panini.procrastaint.ui.components.TagBottomSheet
import ap.panini.procrastaint.ui.components.rememberBottomSheetTagState
import ap.panini.procrastaint.ui.navigation.Route
import org.koin.androidx.compose.koinViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SearchTextFieldCornerRadius = 16.dp
private val SearchHorizontalPadding = 16.dp
private val SearchVerticalPadding = 8.dp
private val TodayPillTopPadding = 56.dp
private val TodayPillElevation = 3.dp
private const val PillHiddenScale = 0.6f

private fun tasksRemainingText(remaining: Int): String = when (remaining) {
    0 -> "All caught up today"
    1 -> "1 task remaining"
    else -> "$remaining tasks remaining"
}

@Suppress("UnusedParameter")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AgendaScreen(
    onNavigateToSettings: () -> Unit,
    onNavigateToTag: (Route.Tag) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AgendaViewModel = koinViewModel()
) {
    val activityViewModel = koinViewModel<MainActivityViewModel>(
        viewModelStoreOwner = LocalActivity.current as ComponentActivity
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val recentlyCompleted by viewModel.recentlyCompleted.collectAsStateWithLifecycle()

    var isSearchActive by remember { mutableStateOf(false) }
    var showTagBottomSheet by remember { mutableStateOf(false) }
    val bottomSheetState = rememberBottomSheetTagState()

    val todayMillis = remember { ap.panini.procrastaint.util.Date.getTodayStart() }
    val todayFormatted = remember(todayMillis) {
        val formatter = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault())
        formatter.format(Date(todayMillis))
    }

    val todayTasksRemaining = remember(
        state.scheduledTasksByDate,
        state.overdueTasks,
        todayMillis,
        recentlyCompleted
    ) {
        val scheduledRemaining = state.scheduledTasksByDate[todayMillis].orEmpty().count { task ->
            task.completed == null && Pair(task.taskId, task.currentEventTime) !in recentlyCompleted
        }
        val overdueRemaining = state.overdueTasks.count { task ->
            task.completed == null && Pair(task.taskId, task.currentEventTime) !in recentlyCompleted
        }
        scheduledRemaining + overdueRemaining
    }

    val countSlideSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
    val countFadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    if (showTagBottomSheet) {
        TagBottomSheet(
            state = bottomSheetState,
            onDismissRequest = {
                bottomSheetState.randomReset()
                showTagBottomSheet = false
            },
            isValidTag = viewModel::isValidTag,
            onSave = { tag ->
                showTagBottomSheet = false
                bottomSheetState.randomReset()
                viewModel.saveTag(tag)
            }
        )
    }

    ScreenScaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    title = {
                        Text(
                            text = todayFormatted,
                            style = MaterialTheme.typography.titleLargeEmphasized,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable(
                                interactionSource = null,
                                indication = null,
                                onClick = viewModel::scrollToToday
                            )
                        )
                    },
                    subtitle = {
                        // The count slides as it changes so checking a task off visibly ticks it.
                        AnimatedContent(
                            targetState = todayTasksRemaining,
                            transitionSpec = {
                                val direction = if (targetState < initialState) -1 else 1
                                (
                                    slideInVertically(countSlideSpec) { direction * it } +
                                        fadeIn(countFadeSpec)
                                    ) togetherWith (
                                    slideOutVertically(countSlideSpec) { -direction * it } +
                                        fadeOut(countFadeSpec)
                                    )
                            },
                            label = "TasksRemaining"
                        ) { remaining ->
                            Text(
                                text = tasksRemainingText(remaining),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        IconToggleButton(
                            checked = isSearchActive,
                            onCheckedChange = { active ->
                                isSearchActive = active
                                if (!active) {
                                    viewModel.setSearchQuery("")
                                }
                            },
                            shapes = IconButtonDefaults.toggleableShapes()
                        ) {
                            Icon(
                                imageVector = if (isSearchActive) {
                                    Icons.Outlined.Close
                                } else {
                                    Icons.Outlined.Search
                                },
                                contentDescription = if (isSearchActive) {
                                    "Close search"
                                } else {
                                    "Search tasks"
                                }
                            )
                        }
                        IconButton(onClick = onNavigateToSettings, shapes = IconButtonDefaults.shapes()) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = "Settings"
                            )
                        }
                    }
                )

                AnimatedVisibility(
                    visible = isSearchActive,
                    enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
                        expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()),
                    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                        shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec())
                ) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = viewModel::setSearchQuery,
                        placeholder = { Text("Search tasks...") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null
                            )
                        },
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { viewModel.setSearchQuery("") },
                                    shapes = IconButtonDefaults.shapes()
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "Clear search"
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(SearchTextFieldCornerRadius),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = SearchHorizontalPadding,
                                vertical = SearchVerticalPadding
                            )
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            CollapsibleCalendarHeader(
                focusedDate = state.focusedDate,
                isMonthExpanded = state.isMonthExpanded,
                monthTasksByDate = state.monthTasksByDate,
                onSelectDate = viewModel::selectDate,
                onToggleMonthExpansion = viewModel::toggleMonthExpansion,
                onBrowseMonth = viewModel::setFocusedDate
            )

            TagChipRow(
                tags = state.tags,
                selectedTagId = state.selectedTagId,
                onSelectTag = viewModel::selectTag,
                onEditTag = { tag ->
                    bottomSheetState.setTag(tag)
                    showTagBottomSheet = true
                },
                onAddTag = {
                    bottomSheetState.randomReset()
                    showTagBottomSheet = true
                }
            )

            val context = LocalContext.current

            // A "Today" pill floats over the feed whenever the focused day isn't today, e.g. after
            // opening past days or scrolling ahead.
            val isAwayFromToday = getStartOfDay(state.focusedDate) != todayMillis
            Box(modifier = Modifier.weight(1f)) {
                AgendaFeed(
                    scheduledTasksByDate = state.scheduledTasksByDate,
                    externalEventsByDate = state.externalEventsByDate,
                    recentlyCompleted = recentlyCompleted,
                    focusedDate = state.focusedDate,
                    onCheckTask = viewModel::checkTask,
                    onEditTask = activityViewModel::editCreatedTask,
                    onEventClick = { event ->
                        CalendarIntentUtils.launchCalendarEvent(context, event)
                    },
                    overdueTasks = state.overdueTasks,
                    onMoveAllOverdueToToday = viewModel::moveAllOverdueToToday,
                    isFilterActive = state.selectedTagId != null || state.searchQuery.isNotBlank(),
                    onFocusedDateChange = viewModel::setFocusedDate,
                    scrollToTodayEvent = viewModel.scrollToTodayEvent,
                    earliestDate = state.earliestDate,
                    onShowEarlier = viewModel::showEarlierDays,
                    modifier = Modifier.fillMaxSize()
                )

                androidx.compose.animation.AnimatedVisibility(
                    visible = isAwayFromToday,
                    enter = scaleIn(MaterialTheme.motionScheme.fastSpatialSpec(), initialScale = PillHiddenScale) +
                        fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = scaleOut(MaterialTheme.motionScheme.fastSpatialSpec(), targetScale = PillHiddenScale) +
                        fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = TodayPillTopPadding)
                ) {
                    FilledTonalButton(
                        onClick = viewModel::scrollToToday,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.heightIn(min = ButtonDefaults.ExtraSmallContainerHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.ExtraSmallContainerHeight),
                        elevation = ButtonDefaults.filledTonalButtonElevation(defaultElevation = TodayPillElevation)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Today,
                            contentDescription = null,
                            modifier = Modifier.size(
                                ButtonDefaults.iconSizeFor(ButtonDefaults.ExtraSmallContainerHeight)
                            )
                        )
                        Spacer(
                            modifier = Modifier.width(
                                ButtonDefaults.iconSpacingFor(ButtonDefaults.ExtraSmallContainerHeight)
                            )
                        )
                        Text(
                            text = "Today",
                            style = ButtonDefaults.textStyleFor(ButtonDefaults.ExtraSmallContainerHeight)
                        )
                    }
                }
            }
        }
    }
}
