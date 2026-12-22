package ap.panini.procrastaint.ui.agenda

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import ap.panini.procrastaint.data.entities.ExternalCalendarEvent
import ap.panini.procrastaint.data.entities.TaskSingle
import ap.panini.procrastaint.ui.agenda.components.AgendaDayItem
import ap.panini.procrastaint.ui.agenda.components.RunPosition
import ap.panini.procrastaint.ui.agenda.components.taskRunPositions
import ap.panini.procrastaint.ui.components.GroupedInnerCorner
import ap.panini.procrastaint.ui.components.GroupedOuterCorner
import ap.panini.procrastaint.ui.components.groupedItemShape
import kotlin.test.Test
import kotlin.test.assertEquals

class AgendaGroupingTest {

    private fun task(id: Long) = AgendaDayItem.Task(
        TaskSingle(
            taskId = id,
            metaId = id,
            completionId = 0L,
            title = "Task $id",
            description = "",
            completed = null,
            startTime = id,
            endTime = id,
            repeatTag = null,
            repeatOften = null,
            currentEventTime = id,
            tags = emptyList()
        )
    )

    private fun event(id: String) = AgendaDayItem.Event(
        ExternalCalendarEvent(id = id, title = id, startTime = 0L, endTime = 0L)
    )

    @Test
    fun emptyDayHasNoPositions() {
        assertEquals(emptyList(), taskRunPositions(emptyList()))
    }

    @Test
    fun singleTaskIsAGroupOfOne() {
        assertEquals(listOf(RunPosition(0, 1)), taskRunPositions(listOf(task(1))))
    }

    @Test
    fun consecutiveTasksFormOneGroup() {
        assertEquals(
            listOf(RunPosition(0, 3), RunPosition(1, 3), RunPosition(2, 3)),
            taskRunPositions(listOf(task(1), task(2), task(3)))
        )
    }

    @Test
    fun eventsSplitTasksIntoSeparateGroups() {
        val items = listOf(task(1), task(2), event("a"), task(3), event("b"), event("c"), task(4), task(5))
        assertEquals(
            listOf(
                RunPosition(0, 2),
                RunPosition(1, 2),
                null,
                RunPosition(0, 1),
                null,
                null,
                RunPosition(0, 2),
                RunPosition(1, 2)
            ),
            taskRunPositions(items)
        )
    }

    @Test
    fun onlyEventsHaveNoTaskPositions() {
        assertEquals(listOf(null, null), taskRunPositions(listOf(event("a"), event("b"))))
    }

    @Test
    fun groupedShapeCornersFollowPosition() {
        val outer = GroupedOuterCorner
        val inner = GroupedInnerCorner
        assertEquals(RoundedCornerShape(outer), groupedItemShape(0, 1))
        assertEquals(
            RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner),
            groupedItemShape(0, 3)
        )
        assertEquals(RoundedCornerShape(inner), groupedItemShape(1, 3))
        assertEquals(
            RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer),
            groupedItemShape(2, 3)
        )
        assertEquals(RoundedCornerShape(8.dp), groupedItemShape(0, 1, outer = 8.dp))
    }
}
