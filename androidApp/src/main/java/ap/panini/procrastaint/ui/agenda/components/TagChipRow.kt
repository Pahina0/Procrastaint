package ap.panini.procrastaint.ui.agenda.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ap.panini.procrastaint.data.entities.TaskTag

private const val SelectedContainerAlpha = 0.2f
private const val SelectedBorderAlpha = 0.7f

private val RowHorizontalPadding = 16.dp
private val RowVerticalPadding = 6.dp
private val ChipSpacing = 8.dp
private val ChipCornerRadius = 8.dp
private val ChipSelectedCornerRadius = 20.dp
private val ChipBorderWidth = 1.dp
private val ChipContentHorizontalPadding = 12.dp
private val ChipContentVerticalPadding = 8.dp
private val ChipContentSpacing = 6.dp
private val DotSize = 8.dp
private val AddIconSize = 16.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TagChipRow(
    tags: List<TaskTag>,
    selectedTagId: Long?,
    onSelectTag: (Long?) -> Unit,
    onEditTag: (TaskTag) -> Unit,
    onAddTag: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = RowHorizontalPadding, vertical = RowVerticalPadding),
        horizontalArrangement = Arrangement.spacedBy(ChipSpacing)
    ) {
        item(key = "tag_filter_all") {
            AllFilterChip(
                isSelected = selectedTagId == null,
                onClick = { onSelectTag(null) }
            )
        }

        items(
            items = tags,
            key = { it.tagId }
        ) { tag ->
            val isSelected = selectedTagId == tag.tagId
            TagFilterChip(
                tag = tag,
                isSelected = isSelected,
                onClick = { onSelectTag(if (isSelected) null else tag.tagId) },
                onLongClick = { onEditTag(tag) }
            )
        }

        item(key = "tag_filter_add") {
            AddTagChip(
                onClick = onAddTag
            )
        }
    }
}

@Composable
private fun AllFilterChip(
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ExpressiveChip(
        isSelected = isSelected,
        onClick = onClick,
        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        selectedBorderColor = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier
    ) {
        Text(
            text = "All",
            style = chipLabelStyle(isSelected)
        )
    }
}

@Composable
private fun TagFilterChip(
    tag: TaskTag,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tagColor = remember(tag.color) {
        tag.toRgbOrNull()?.let { Color(it.first, it.second, it.third) }
    } ?: MaterialTheme.colorScheme.primary

    val rawTitle = tag.displayTitle.ifBlank { tag.title }
    val displayLabel = if (rawTitle.startsWith('#')) rawTitle else "#$rawTitle"

    ExpressiveChip(
        isSelected = isSelected,
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = "Edit tag",
        selectedContainerColor = tagColor.copy(alpha = SelectedContainerAlpha),
        selectedContentColor = tagColor,
        selectedBorderColor = tagColor.copy(alpha = SelectedBorderAlpha),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(DotSize)
                .clip(CircleShape)
                .background(tagColor)
        )
        Text(
            text = displayLabel,
            style = chipLabelStyle(isSelected)
        )
    }
}

@Composable
private fun AddTagChip(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ExpressiveChip(
        isSelected = false,
        onClick = onClick,
        role = Role.Button,
        unselectedContentColor = MaterialTheme.colorScheme.primary,
        modifier = modifier
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = null,
            modifier = Modifier.size(AddIconSize)
        )
        Text(
            text = "Tag",
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
private fun chipLabelStyle(isSelected: Boolean) = if (isSelected) {
    MaterialTheme.typography.labelLargeEmphasized
} else {
    MaterialTheme.typography.labelLarge
}

/**
 * Filter chip that keeps long-press support (which the stock FilterChip lacks) while following
 * Material 3 Expressive: selecting morphs the chip from a rounded rectangle to a pill on a spatial
 * spring, and colors cross-fade on an effects spring.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExpressiveChip(
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    role: Role = Role.Checkbox,
    selectedContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    selectedContentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    selectedBorderColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    unselectedContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    content: @Composable RowScope.() -> Unit
) {
    val corner by animateDpAsState(
        targetValue = if (isSelected) ChipSelectedCornerRadius else ChipCornerRadius,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "ChipCorner"
    )
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val containerColor by animateColorAsState(
        if (isSelected) selectedContainerColor else MaterialTheme.colorScheme.surfaceContainerLow,
        effects,
        label = "ChipContainer"
    )
    val contentColor by animateColorAsState(
        if (isSelected) selectedContentColor else unselectedContentColor,
        effects,
        label = "ChipContent"
    )
    val borderColor by animateColorAsState(
        if (isSelected) selectedBorderColor else MaterialTheme.colorScheme.outlineVariant,
        effects,
        label = "ChipBorder"
    )
    val shape = RoundedCornerShape(corner)

    Surface(
        modifier = modifier
            .clip(shape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = onLongClickLabel,
                role = role
            )
            .semantics { if (role == Role.Checkbox) selected = isSelected },
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(width = ChipBorderWidth, color = borderColor)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = ChipContentHorizontalPadding,
                vertical = ChipContentVerticalPadding
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ChipContentSpacing),
            content = content
        )
    }
}
