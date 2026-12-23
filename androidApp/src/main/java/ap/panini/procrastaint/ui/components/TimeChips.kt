package ap.panini.procrastaint.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import ap.panini.procrastaint.util.Date.formatMilliseconds
import ap.panini.procrastaint.util.ParsedTime

private const val PopInInitialScale = 0.6f
private const val StartContainerAlpha = 0.5f
private const val EndContainerAlpha = 0.6f
private const val RepeatContainerAlpha = 0.5f

/**
 * displays all the times of the auto parsed data
 *
 * Each chip pops in when the parser first recognizes it, so the user sees the parse happen as they
 * type.
 */
@Composable
fun TimeChips(
    currentAutoParsed: ParsedTime?,
    modifier: Modifier = Modifier,
    leadingContent: @Composable FlowRowScope.() -> Unit = {}
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
    ) {
        leadingContent()

        currentAutoParsed?.startTimes?.forEachIndexed { index, time ->
            key("start", index) {
                PopIn {
                    ParsedChip(
                        icon = Icons.Outlined.Schedule,
                        iconTint = MaterialTheme.colorScheme.primary,
                        text = time.formatMilliseconds(currentAutoParsed.tagsTimeStart),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(
                            alpha = StartContainerAlpha
                        ),
                        labelColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        currentAutoParsed?.endTimes?.forEachIndexed { index, time ->
            key("end", index) {
                PopIn {
                    ParsedChip(
                        icon = Icons.Outlined.Event,
                        iconTint = MaterialTheme.colorScheme.tertiary,
                        text = time.formatMilliseconds(currentAutoParsed.tagsTimeEnd),
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(
                            alpha = EndContainerAlpha
                        ),
                        labelColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }

        currentAutoParsed?.let { time ->
            val repeatTag = time.repeatTag
            if (time.repeatOften == 0 || repeatTag == null) return@let

            val repeatLabel = if (time.repeatOften == 1) {
                "Every ${repeatTag.name.lowercase()}"
            } else {
                "Every ${time.repeatOften} ${repeatTag.name.lowercase()}s"
            }

            key("repeat") {
                PopIn {
                    ParsedChip(
                        icon = Icons.Outlined.Repeat,
                        iconTint = MaterialTheme.colorScheme.primary,
                        text = repeatLabel,
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(
                            alpha = RepeatContainerAlpha
                        ),
                        labelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun ParsedChip(
    icon: ImageVector,
    iconTint: Color,
    text: String,
    containerColor: Color,
    labelColor: Color,
    modifier: Modifier = Modifier
) {
    AssistChip(
        onClick = { },
        modifier = modifier,
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint
            )
        },
        label = {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium
            )
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = containerColor,
            labelColor = labelColor
        ),
        border = null
    )
}

/**
 * Pops its content in (scale + fade on the expressive spatial/effects springs) the first time it
 * enters composition.
 */
@Composable
fun PopIn(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val visibleState = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(
        visibleState = visibleState,
        modifier = modifier,
        enter = scaleIn(
            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
            initialScale = PopInInitialScale
        ) + fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
        exit = ExitTransition.None
    ) {
        content()
    }
}
