package ap.panini.procrastaint.ui.agenda.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ap.panini.procrastaint.data.entities.TaskSingle
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

private const val ChevronExpandedRotation = 180f
private const val ChevronCollapsedRotation = 0f
private const val HeaderDividerAlpha = 0.5f

private val HeaderHorizontalPadding = 16.dp
private val HeaderVerticalPadding = 6.dp
private val TitleSpacing = 4.dp
private val TitlePaddingHorizontal = 8.dp
private val TitlePaddingVertical = 4.dp
private val NavButtonSize = 36.dp
private val NavButtonWidth = 44.dp
private val HeaderBottomSpacing = 4.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalTime::class)
@Composable
fun CollapsibleCalendarHeader(
    focusedDate: Long,
    isMonthExpanded: Boolean,
    monthTasksByDate: Map<Long, List<TaskSingle>>,
    onSelectDate: (Long) -> Unit,
    onToggleMonthExpansion: () -> Unit,
    modifier: Modifier = Modifier,
    onBrowseMonth: (Long) -> Unit = onSelectDate
) {
    val timeZone = TimeZoneContext.System.currentTimeZone()
    val focusedDateTime = remember(focusedDate, timeZone) {
        Instant.fromEpochMilliseconds(focusedDate).toLocalDateTime(timeZone)
    }

    val monthYearText = remember(focusedDateTime) {
        val monthName = focusedDateTime.month.name.lowercase().replaceFirstChar { it.titlecase() }
        "$monthName ${focusedDateTime.year}"
    }

    val firstDayOfMonth = remember(focusedDateTime.year, focusedDateTime.month) {
        LocalDate(focusedDateTime.year, focusedDateTime.month, 1)
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (isMonthExpanded) ChevronExpandedRotation else ChevronCollapsedRotation,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "ChevronRotation"
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = HeaderHorizontalPadding, vertical = HeaderVerticalPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Month title toggles the month grid. ToggleButton gives it a checked state that
                // morphs shape and fills tonal while the grid is open.
                ToggleButton(
                    checked = isMonthExpanded,
                    onCheckedChange = { onToggleMonthExpansion() },
                    colors = ToggleButtonDefaults.colors(
                        containerColor = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ),
                    contentPadding = PaddingValues(
                        start = TitlePaddingHorizontal + TitleSpacing,
                        end = TitlePaddingHorizontal,
                        top = TitlePaddingVertical,
                        bottom = TitlePaddingVertical
                    )
                ) {
                    Text(
                        text = monthYearText,
                        style = MaterialTheme.typography.titleMediumEmphasized
                    )
                    Spacer(modifier = Modifier.width(TitleSpacing))
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = if (isMonthExpanded) "Collapse calendar" else "Expand calendar",
                        modifier = Modifier.rotate(chevronRotation)
                    )
                }

                // Month navigation controls when expanded
                if (isMonthExpanded) {
                    // Previous / next month as a connected pair: outer corners round, inner corners
                    // tight, each morphing on press.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
                    ) {
                        FilledTonalIconButton(
                            shapes = IconButtonDefaults.shapes(
                                shape = ButtonGroupDefaults.connectedLeadingButtonShape,
                                pressedShape = ButtonGroupDefaults.connectedLeadingButtonPressShape
                            ),
                            onClick = {
                                val prevMonth = firstDayOfMonth.minus(1, DateTimeUnit.MONTH)
                                val prevTimestamp = LocalDateTime(
                                    year = prevMonth.year,
                                    month = prevMonth.month,
                                    day = 1,
                                    hour = 0,
                                    minute = 0,
                                    second = 0,
                                    nanosecond = 0
                                ).toInstant(timeZone, TransitionHandler.USE_OFFSET_BEFORE).toEpochMilliseconds()
                                onBrowseMonth(prevTimestamp)
                            },
                            modifier = Modifier.size(width = NavButtonWidth, height = NavButtonSize)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = "Previous month"
                            )
                        }
                        FilledTonalIconButton(
                            shapes = IconButtonDefaults.shapes(
                                shape = ButtonGroupDefaults.connectedTrailingButtonShape,
                                pressedShape = ButtonGroupDefaults.connectedTrailingButtonPressShape
                            ),
                            onClick = {
                                val nextMonth = firstDayOfMonth.plus(1, DateTimeUnit.MONTH)
                                val nextTimestamp = LocalDateTime(
                                    year = nextMonth.year,
                                    month = nextMonth.month,
                                    day = 1,
                                    hour = 0,
                                    minute = 0,
                                    second = 0,
                                    nanosecond = 0
                                ).toInstant(timeZone, TransitionHandler.USE_OFFSET_BEFORE).toEpochMilliseconds()
                                onBrowseMonth(nextTimestamp)
                            },
                            modifier = Modifier.size(width = NavButtonWidth, height = NavButtonSize)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Next month"
                            )
                        }
                    }
                }
            }

            val enterTransition = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
                expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec())
            val exitTransition = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec())

            AnimatedContent(
                targetState = isMonthExpanded,
                transitionSpec = { enterTransition togetherWith exitTransition },
                label = "CollapsibleCalendarAccordion"
            ) { expanded ->
                if (expanded) {
                    MonthCalendarGrid(
                        focusedDate = focusedDate,
                        monthTasksByDate = monthTasksByDate,
                        onSelectDate = { selectedTimestamp ->
                            onSelectDate(selectedTimestamp)
                            onToggleMonthExpansion()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    WeekStrip(
                        focusedDate = focusedDate,
                        onSelectDate = onSelectDate,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(modifier = Modifier.height(HeaderBottomSpacing))

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = HeaderDividerAlpha)
            )
        }
    }
}
