package ap.panini.procrastaint.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Stable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Corner radius on the outside edges of a grouped list (top of the first item, bottom of the last). */
val GroupedOuterCorner = 20.dp

/** Corner radius between two adjacent items of a grouped list. */
val GroupedInnerCorner = 4.dp

/** Vertical gap between two adjacent items of a grouped list. */
val GroupedItemGap = 2.dp

/**
 * Shape of an item at [index] within a visual group of [count] items, following the Material 3
 * Expressive grouped-list pattern: large outer corners on the group, small inner corners between
 * items.
 */
@Stable
fun groupedItemShape(
    index: Int,
    count: Int,
    outer: Dp = GroupedOuterCorner,
    inner: Dp = GroupedInnerCorner,
): RoundedCornerShape {
    val isFirst = index == 0
    val isLast = index == count - 1
    return RoundedCornerShape(
        topStart = if (isFirst) outer else inner,
        topEnd = if (isFirst) outer else inner,
        bottomStart = if (isLast) outer else inner,
        bottomEnd = if (isLast) outer else inner,
    )
}
