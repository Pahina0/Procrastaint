package ap.panini.procrastaint.ui.widget

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.PreviewSizeMode
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.components.CircleIconButton
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import ap.panini.procrastaint.R
import ap.panini.procrastaint.ui.AddTaskActivity
import ap.panini.procrastaint.ui.MainActivity
import ap.panini.procrastaint.util.Emoticons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.text.SimpleDateFormat
import java.util.Locale

val taskSingleKey = ActionParameters.Key<String>("taskSingle")
val taskIdKey = ActionParameters.Key<Long>("taskId")
val eventTimeKey = ActionParameters.Key<Long>("eventTime")

private val CompactSize = DpSize(160.dp, 110.dp)
private val RegularSize = DpSize(250.dp, 180.dp)
private val LargeSize = DpSize(300.dp, 300.dp)

private val WidgetCornerRadius = 20.dp
private val RowCornerRadius = 12.dp
private val BadgeCornerRadius = 8.dp
private val WidgetPadding = 12.dp

class UpcomingWidget(private val viewModel: UpcomingWidgetViewModel) : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(CompactSize, RegularSize))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        viewModel.refresh()
        provideContent {
            GlanceTheme {
                val state by viewModel.uiState.collectAsState()
                WidgetContent(state)
            }
        }
    }

    // The picker's preview box can be much narrower than a placed widget, so offer every layout
    // and let the launcher pick the one that fits instead of clipping a wide one.
    override val previewSizeMode: PreviewSizeMode =
        SizeMode.Responsive(setOf(CompactSize, RegularSize, LargeSize))

    /** Live sample shown in the launcher's widget picker on Android 15+. */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val state = previewState()
        provideContent {
            GlanceTheme {
                WidgetContent(state)
            }
        }
    }

    @Composable
    private fun WidgetContent(state: UpcomingWidgetUiState) {
        val compact = LocalSize.current.width < RegularSize.width

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .appWidgetBackground()
                .cornerRadius(WidgetCornerRadius)
                .background(GlanceTheme.colors.widgetBackground)
                .padding(WidgetPadding)
        ) {
            Header(state, compact)
            Spacer(GlanceModifier.height(8.dp))

            if (state.isEmpty) {
                EmptyState()
            } else {
                TaskList(state, compact)
            }
        }
    }

    @Composable
    private fun Header(state: UpcomingWidgetUiState, compact: Boolean) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(actionStartActivity<MainActivity>())
            ) {
                Text(
                    text = "Upcoming",
                    style = TextStyle(
                        fontSize = if (compact) 16.sp else 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = GlanceTheme.colors.onSurface
                    ),
                    maxLines = 1
                )
                if (!compact && state.todayStart > 0L) {
                    Text(
                        text = formatHeaderDate(state.todayStart),
                        style = TextStyle(
                            fontSize = 12.sp,
                            color = GlanceTheme.colors.onSurfaceVariant
                        ),
                        maxLines = 1
                    )
                }
            }

            CircleIconButton(
                imageProvider = ImageProvider(R.drawable.baseline_add_24),
                contentDescription = "Add task",
                onClick = actionStartActivity<AddTaskActivity>(),
                backgroundColor = GlanceTheme.colors.primary,
                contentColor = GlanceTheme.colors.onPrimary
            )
        }
    }

    @Composable
    private fun TaskList(state: UpcomingWidgetUiState, compact: Boolean) {
        LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
            if (state.overdue.isNotEmpty()) {
                item {
                    SectionHeader(
                        label = "Missed",
                        count = state.overdue.count { !it.isCompleted },
                        labelColor = GlanceTheme.colors.error,
                        badgeColor = GlanceTheme.colors.errorContainer,
                        badgeContentColor = GlanceTheme.colors.onErrorContainer
                    )
                }
                items(state.overdue) { row ->
                    TaskRow(row, compact)
                }
            }

            state.days.forEach { day ->
                item {
                    SectionHeader(
                        label = day.label,
                        count = day.remainingCount,
                        labelColor = if (day.isToday) GlanceTheme.colors.primary else GlanceTheme.colors.onSurface,
                        badgeColor = if (day.isToday) {
                            GlanceTheme.colors.primaryContainer
                        } else {
                            GlanceTheme.colors.surfaceVariant
                        },
                        badgeContentColor = if (day.isToday) {
                            GlanceTheme.colors.onPrimaryContainer
                        } else {
                            GlanceTheme.colors.onSurfaceVariant
                        }
                    )
                }
                items(day.rows) { row ->
                    TaskRow(row, compact)
                }
            }
        }
    }

    @Composable
    private fun SectionHeader(
        label: String,
        count: Int,
        labelColor: ColorProvider,
        badgeColor: ColorProvider,
        badgeContentColor: ColorProvider
    ) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = TextStyle(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = labelColor
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight()
            )
            if (count > 0) {
                Box(
                    modifier = GlanceModifier
                        .cornerRadius(BadgeCornerRadius)
                        .background(badgeColor)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = count.toString(),
                        style = TextStyle(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeContentColor
                        )
                    )
                }
            }
        }
    }

    @SuppressLint("RestrictedApi")
    @Composable
    private fun TaskRow(row: WidgetTaskRow, compact: Boolean) {
        val task = row.task
        // Wrapper supplies the gap between cards; Glance lazy lists have no item spacing.
        Box(modifier = GlanceModifier.fillMaxWidth().padding(bottom = 4.dp)) {
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .cornerRadius(RowCornerRadius)
                    .background(GlanceTheme.colors.surface)
                    .padding(start = 4.dp, end = 10.dp, top = 6.dp, bottom = 6.dp)
                    .clickable(
                        actionStartActivity<AddTaskActivity>(
                            parameters = actionParametersOf(
                                taskSingleKey to Json.encodeToString(task)
                            )
                        )
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CheckBox(
                    checked = row.isCompleted,
                    onCheckedChange = actionRunCallback<ToggleTaskAction>(
                        parameters = actionParametersOf(
                            taskIdKey to task.taskId,
                            eventTimeKey to task.currentEventTime
                        )
                    )
                )
                Column(modifier = GlanceModifier.defaultWeight().padding(start = 2.dp)) {
                    Text(
                        text = task.title,
                        style = TextStyle(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (row.isCompleted) {
                                GlanceTheme.colors.onSurfaceVariant
                            } else {
                                GlanceTheme.colors.onSurface
                            },
                            textDecoration = if (row.isCompleted) TextDecoration.LineThrough else TextDecoration.None
                        ),
                        maxLines = 2
                    )
                    TaskMetaLine(row, showTags = !compact)
                }
            }
        }
    }

    @Composable
    private fun TaskMetaLine(row: WidgetTaskRow, showTags: Boolean) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = row.timeLabel,
                style = TextStyle(
                    fontSize = 12.sp,
                    color = GlanceTheme.colors.onSurfaceVariant
                ),
                maxLines = 1
            )
            if (showTags) {
                row.task.tags.forEach { tag ->
                    Text(
                        text = "  #${tag.displayTitle.ifBlank { tag.title }}",
                        style = TextStyle(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = tag.toRgbOrNull()?.let {
                                ColorProvider(Color(it.first, it.second, it.third))
                            } ?: GlanceTheme.colors.primary
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }

    @Composable
    private fun EmptyState() {
        // Stable per session so the face doesn't change every time the widget recomposes.
        val emoticon = remember { Emoticons.random() }
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(RowCornerRadius)
                .background(GlanceTheme.colors.surface)
                .padding(16.dp)
                .clickable(actionStartActivity<AddTaskActivity>()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = emoticon,
                style = TextStyle(
                    fontSize = 28.sp,
                    color = GlanceTheme.colors.onSurfaceVariant
                ),
                maxLines = 1
            )
            Text(
                text = "Nothing coming up",
                style = TextStyle(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = GlanceTheme.colors.onSurface
                ),
                modifier = GlanceModifier.padding(top = 6.dp),
                maxLines = 1
            )
            Text(
                text = "Tap to add a task",
                style = TextStyle(
                    fontSize = 12.sp,
                    color = GlanceTheme.colors.onSurfaceVariant
                ),
                maxLines = 1
            )
        }
    }

    private companion object {
        fun formatHeaderDate(millis: Long): String =
            SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(java.util.Date(millis))
    }
}

class UpcomingWidgetReceiver : GlanceAppWidgetReceiver(), KoinComponent {
    private val viewModel: UpcomingWidgetViewModel by inject()
    private val refresher: WidgetRefresher by inject()

    override val glanceAppWidget: GlanceAppWidget by lazy { UpcomingWidget(viewModel) }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in ClockActions) {
            val pending = goAsync()
            receiverScope.launch {
                try {
                    refresher.refreshNow()
                } finally {
                    pending.finish()
                }
            }
            return
        }
        super.onReceive(context, intent)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        viewModel.refresh()
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetMidnightScheduler.schedule(context)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetMidnightScheduler.schedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetMidnightScheduler.cancel(context)
    }

    private companion object {
        val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        val ClockActions = setOf(
            WidgetMidnightScheduler.ACTION_DAY_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED
        )
    }
}
