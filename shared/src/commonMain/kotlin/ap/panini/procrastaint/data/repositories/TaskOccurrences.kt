package ap.panini.procrastaint.data.repositories

import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskSingle
import ap.panini.procrastaint.data.entities.TaskTag
import ap.panini.procrastaint.util.Date
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * Turns flattened task rows (as returned by TaskDao.getTasks) into every occurrence between [from] and [to].
 *
 * Rows of the same meta must be next to each other, which the DAO's ORDER BY guarantees.
 *
 * @param rows one row per (meta, completion) pair, or one row with no completion
 * @param tagMap tags for each task id
 * @param from start of the window
 * @param to end of the window
 * @param maxRepetition stop after this many incomplete repetitions of a task
 * @return every occurrence sorted by time
 */
internal fun expandTaskRows(
    rows: List<TaskSingle>,
    tagMap: Map<Long, List<TaskTag>>,
    from: Long,
    to: Long = Long.MAX_VALUE,
    maxRepetition: Long = Long.MAX_VALUE,
    timeZone: TimeZone = TimeZoneContext.System.currentTimeZone()
): List<TaskSingle> {
    val uniqueRows = mutableListOf<TaskSingle>()

    // task id to a map of the completed times to the completion id
    val completed = mutableMapOf<Long, MutableMap<Long, Long>>()
    for (row in rows) {
        if (row.completed != null) {
            completed.getOrPut(row.taskId) { mutableMapOf() }[row.currentEventTime] = row.completionId
        }

        // saves all the unique metas with their preloaded tags
        if (uniqueRows.isEmpty() || row.metaId != uniqueRows.last().metaId) {
            uniqueRows += row.copy(tags = tagMap[row.taskId] ?: emptyList())
        }
    }

    val todayStart = Date.getTodayStart()
    return uniqueRows
        .flatMap { it.getAllTasks(from, to, maxRepetition, completed[it.taskId].orEmpty(), todayStart, timeZone) }
        .sortedBy { it.currentEventTime }
}

/**
 * Every occurrence of an in-memory [Task] between [from] and [to], without reading the database.
 * Useful when the task has just been deleted.
 */
internal fun Task.occurrences(
    from: Long,
    to: Long,
    timeZone: TimeZone = TimeZoneContext.System.currentTimeZone()
): List<TaskSingle> {
    val rows = meta.sortedBy { it.metaId }.flatMap { meta ->
        val base = TaskSingle(
            taskId = taskInfo.taskId,
            metaId = meta.metaId,
            completionId = 0,
            title = taskInfo.title,
            description = taskInfo.description,
            completed = null,
            startTime = meta.startTime,
            endTime = meta.endTime,
            repeatTag = meta.repeatTag,
            repeatOften = meta.repeatOften,
            currentEventTime = -1
        )
        val metaCompletions = completions.filter { it.metaId == meta.metaId }
        if (metaCompletions.isEmpty()) {
            listOf(base)
        } else {
            metaCompletions.map {
                base.copy(
                    completionId = it.completionId,
                    completed = it.completionTime,
                    currentEventTime = it.forTime
                )
            }
        }
    }

    return expandTaskRows(rows, mapOf(taskInfo.taskId to tags), from, to, timeZone = timeZone)
        .filter {
            // same window rule TaskDao.getTasks applies in SQL to non-repeating tasks
            val repeats = it.repeatTag != null && it.repeatOften != null
            repeats || (it.startTime != null && it.startTime in from..to)
        }
}

/**
 * Get all repetitions of a task given a single task row
 *
 * @param completed completed event times of this task to their completion id
 * @return the list of all tasks that can be generated from that 1 task
 */
@Suppress("LongParameterList")
@OptIn(ExperimentalTime::class)
private fun TaskSingle.getAllTasks(
    from: Long,
    to: Long,
    maxRepetition: Long,
    completed: Map<Long, Long>,
    todayStart: Long,
    timeZone: TimeZone
): List<TaskSingle> {
    val repeatTag = repeatTag
    val repeatOften = repeatOften
    if (repeatOften == null || repeatTag == null) {
        return listOf(
            copy(
                currentEventTime = startTime ?: 0
            )
        )
    }

    val items = mutableListOf<TaskSingle>()
    val toTime = Instant.fromEpochMilliseconds(min(endTime ?: to, to))
    val fromTime = Instant.fromEpochMilliseconds(from)
    var curTime = Instant.fromEpochMilliseconds(startTime ?: todayStart)
        .skipToward(fromTime, repeatTag.fixedMillis, repeatOften)

    while (curTime < fromTime) {
        curTime = repeatTag.incrementBy(curTime, repeatOften, timeZone)
    }

    var timesDuped = 0L
    while (curTime <= toTime && timesDuped <= maxRepetition) {
        val eventTime = curTime.toEpochMilliseconds()
        val completionId = completed[eventTime]
        items += copy(
            currentEventTime = eventTime,
            completed = if (completionId != null) {
                eventTime
            } else {
                ++timesDuped
                null
            },
            completionId = completionId ?: 0
        )

        curTime = repeatTag.incrementBy(curTime, repeatOften, timeZone)
    }

    return items
}

/**
 * Jumps over whole repetitions that end before [target] when each repetition is a fixed length of time.
 * The result is exactly what stepping one repetition at a time would reach, and never passes [target].
 * Calendar units (days and longer) are returned unchanged because stepping them can drift.
 */
@OptIn(ExperimentalTime::class)
private fun Instant.skipToward(target: Instant, unitMillis: Long?, repeatOften: Int): Instant {
    if (unitMillis == null || repeatOften <= 0) return this
    val step = unitMillis * repeatOften
    val gap = target.toEpochMilliseconds() - toEpochMilliseconds()
    if (gap <= step) return this
    return this + ((gap / step) * step).milliseconds
}
