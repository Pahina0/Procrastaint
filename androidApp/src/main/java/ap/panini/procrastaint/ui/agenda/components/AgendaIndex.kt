package ap.panini.procrastaint.ui.agenda.components

/**
 * LazyColumn positions of the feed's sections, shared by scrolling (date -> index) and scroll-sync
 * (index -> date). [overdueStartIndex] is where the overdue section begins, if there is one.
 */
internal data class AgendaIndex(
    val dateToIndex: Map<Long, Int>,
    val indexToDate: Map<Int, Long>,
    val overdueStartIndex: Int?
)

/**
 * Lays out the feed's item indices in emission order: [leadingCount] items first (the "Show
 * earlier days" row), then each date's block, with the overdue section ([overdueItemCount] items)
 * placed directly before the first date on or after [today], or at the end if there is none.
 * [blockSizes] gives each date's item count (see [agendaDayBlockSize]); missing dates count as empty.
 */
internal fun buildAgendaIndex(
    dates: List<Long>,
    blockSizes: Map<Long, Int>,
    today: Long,
    leadingCount: Int,
    overdueItemCount: Int
): AgendaIndex {
    val dateToIndex = mutableMapOf<Long, Int>()
    val indexToDate = mutableMapOf<Int, Long>()
    var overdueStart: Int? = null
    var index = 0

    repeat(leadingCount) { indexToDate[index++] = dates.firstOrNull() ?: today }

    fun placeOverdue() {
        if (overdueItemCount <= 0 || overdueStart != null) return
        overdueStart = index
        repeat(overdueItemCount) { indexToDate[index++] = today }
    }

    for (date in dates) {
        if (date >= today) placeOverdue()
        dateToIndex[date] = index
        repeat(blockSizes[date] ?: agendaDayBlockSize(0, 0)) { indexToDate[index++] = date }
    }
    placeOverdue()

    return AgendaIndex(dateToIndex, indexToDate, overdueStart)
}

/** A day's item count: its header, its events and tasks, and one "empty" row when it has no tasks. */
internal fun agendaDayBlockSize(eventCount: Int, taskCount: Int): Int =
    1 + eventCount + taskCount + if (taskCount == 0) 1 else 0
