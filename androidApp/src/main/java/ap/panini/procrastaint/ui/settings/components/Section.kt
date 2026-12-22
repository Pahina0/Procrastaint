package ap.panini.procrastaint.ui.settings.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import ap.panini.procrastaint.ui.components.GroupedItemGap
import ap.panini.procrastaint.ui.components.GroupedOuterCorner

private val SectionHorizontalPadding = 16.dp

/**
 * A titled settings group.
 *
 * When [grouped] (the default) the children are laid out as a Material 3 Expressive grouped list:
 * a 2dp gap between items and large rounded corners on the group as a whole. Each child draws its
 * own container with small corners (see [SettingsItem]); clipping the column to the outer shape
 * rounds the first and last items' outside corners, so children don't need to know their position.
 * Pass `grouped = false` for content that brings its own container.
 */
@Composable
fun Section(
    header: String,
    modifier: Modifier = Modifier,
    grouped: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SectionHeader(header)
        Column(
            modifier = if (grouped) {
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SectionHorizontalPadding)
                    .clip(RoundedCornerShape(GroupedOuterCorner))
            } else {
                Modifier.fillMaxWidth()
            },
            verticalArrangement = if (grouped) Arrangement.spacedBy(GroupedItemGap) else Arrangement.Top
        ) {
            content()
        }
    }
}
