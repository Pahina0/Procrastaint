package ap.panini.procrastaint.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ap.panini.procrastaint.data.entities.TaskSingle
import ap.panini.procrastaint.util.Date.formatMilliseconds
import ap.panini.procrastaint.util.Time
import kotlinx.coroutines.launch

private const val TaskCompletedAlpha = 0.5f
private const val DimmedContentAlpha = 0.6f
private const val CheckPulseScale = 0.97f
private val AccentBarWidth = 4.dp
private val AccentBarHeight = 36.dp
private val AccentBarCornerRadius = 2.dp
private val CheckboxSize = 36.dp
private val TagDotSize = 6.dp
private val RepeatIconSize = 12.dp
private val TaskHorizontalMargin = 16.dp

/**
 * A single task row.
 *
 * Rows are meant to be stacked into grouped lists: pass [shape] from
 * [groupedItemShape] so consecutive rows share large outer corners and small inner corners. The
 * tag color is carried by the accent bar and tag dot, not the container, so a group reads as one
 * surface.
 */
@Composable
fun TaskView(
    task: TaskSingle,
    onCheck: (TaskSingle) -> Unit,
    onEdit: (taskId: TaskSingle) -> Unit,
    modifier: Modifier = Modifier,
    showFullDate: Boolean = false,
    recentlyCompleted: Set<Pair<Long, Long>> = emptySet(),
    shape: Shape = groupedItemShape(0, 1),
    isMissed: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    val isDone = task.completed != null || recentlyCompleted.contains(
        Pair(task.taskId, task.currentEventTime)
    )

    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val pulse = remember { Animatable(1f) }
    val pressSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val releaseSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    // Checking a task is the app's core reward moment: give it a short squash-and-release pulse
    // plus a haptic tick, triggered from the user action (not from state) so rows scrolling into
    // view never pulse on their own.
    val onCheckWithFeedback: () -> Unit = {
        haptics.performHapticFeedback(
            if (isDone) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn
        )
        scope.launch {
            pulse.animateTo(CheckPulseScale, pressSpec)
            pulse.animateTo(1f, releaseSpec)
        }
        onCheck(task)
    }

    val primaryTag = task.tags.firstOrNull()
    val primaryTagColor = primaryTag?.toRgbOrNull()?.let {
        Color(it.first, it.second, it.third)
    } ?: MaterialTheme.colorScheme.primary

    val dimmedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DimmedContentAlpha)

    val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val accentColor by animateColorAsState(
        targetValue = if (isDone) dimmedColor else primaryTagColor,
        animationSpec = effectsSpec,
        label = "TaskAccentColor"
    )
    val containerColor by animateColorAsState(
        targetValue = if (isDone) {
            MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = TaskCompletedAlpha)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = effectsSpec,
        label = "TaskContainerColor"
    )
    val titleColor by animateColorAsState(
        targetValue = if (isDone) dimmedColor else MaterialTheme.colorScheme.onSurface,
        animationSpec = effectsSpec,
        label = "TaskTitleColor"
    )

    val groupName = primaryTag?.displayTitle?.ifBlank { primaryTag.title }

    val timeString = if (task.startTime != null) {
        val timeSet = mutableSetOf(Time.HOUR, Time.MINUTE)
        if (showFullDate) {
            timeSet += Time.DAY
        }
        task.currentEventTime.formatMilliseconds(
            timeSet,
            smart = showFullDate,
            useAbbreviated = true
        )
    } else {
        null
    }

    Card(
        onClick = { onEdit(task) },
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = TaskHorizontalMargin)
            .graphicsLayer {
                scaleX = pulse.value
                scaleY = pulse.value
            },
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp, horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left color bar indicator matching artistic event style
            Box(
                modifier = Modifier
                    .width(AccentBarWidth)
                    .height(AccentBarHeight)
                    .clip(RoundedCornerShape(AccentBarCornerRadius))
                    .background(accentColor)
            )

            Spacer(modifier = Modifier.width(6.dp))

            Checkbox(
                checked = isDone,
                onCheckedChange = { onCheckWithFeedback() },
                modifier = Modifier.size(CheckboxSize),
                colors = CheckboxDefaults.colors(
                    checkedColor = dimmedColor,
                    checkmarkColor = MaterialTheme.colorScheme.surface
                )
            )

            Spacer(modifier = Modifier.width(6.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                // Top Row: Title + Repeat Badge
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            textDecoration = if (isDone) {
                                TextDecoration.LineThrough
                            } else {
                                TextDecoration.None
                            }
                        ),
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    if (task.repeatOften != null && task.repeatTag != null) {
                        val repeatText = if (task.repeatOften == 1) {
                            "Every ${task.repeatTag!!.name.lowercase()}"
                        } else {
                            "Every ${task.repeatOften} ${task.repeatTag!!.name.lowercase()}s"
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Repeat,
                                contentDescription = null,
                                modifier = Modifier.size(RepeatIconSize),
                                tint = if (isDone) dimmedColor else MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = repeatText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isDone) dimmedColor else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Bottom Row: Missed • Time (bottom-left) • Group name • Description
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isMissed) {
                        Text(
                            text = "Missed",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error
                        )
                        if (timeString != null) {
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                    if (timeString != null) {
                        Text(
                            text = timeString,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = if (isDone) {
                                dimmedColor
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    if (!groupName.isNullOrBlank()) {
                        if (timeString != null || isMissed) {
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isDone) dimmedColor else MaterialTheme.colorScheme.outline
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(TagDotSize)
                                .clip(CircleShape)
                                .background(if (isDone) dimmedColor else primaryTagColor)
                        )

                        Text(
                            text = groupName,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isDone) dimmedColor else primaryTagColor,
                            maxLines = 1
                        )
                    }

                    if (task.description.isNotBlank()) {
                        if (timeString != null || !groupName.isNullOrBlank() || isMissed) {
                            Text(
                                text = "•",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isDone) dimmedColor else MaterialTheme.colorScheme.outline
                            )
                        }

                        Text(
                            text = task.description.trim(),
                            modifier = Modifier
                                .clickable { expanded = !expanded }
                                .weight(1f, fill = false),
                            overflow = TextOverflow.Ellipsis,
                            maxLines = if (expanded) Int.MAX_VALUE else 1,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isDone) dimmedColor else MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }
    }
}
