package ap.panini.procrastaint.util

import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskInfo
import ap.panini.procrastaint.data.entities.TaskMeta
import ap.panini.procrastaint.data.entities.TaskTag

data class Parsed(
    val text: String,
    val times: List<ParsedTime>,
    val tags: List<ParsedTag>
) {
    /**
     * Text extracted returns the task after all the tags and times are removed from the string
     * it is what wolud get saved as a task
     *
     * @param timeIndex
     * @return
     */
    fun textExtracted(timeIndex: Int): String = removeRangesFromString(
        text,
        (
            times.getOrNull(timeIndex)?.extractedRange?.let { listOf(it) }
                ?: emptyList()
            ) + tags.map { it.extractedRange }
    )

    /**
     * @return null if invalid task, else the tasks separated
     */
    fun toTask(
        timeIndex: Int = -1,
        description: String
    ): Task? {
        val time = times.getOrNull(timeIndex)

        val occurrences = time?.occurrences ?: emptyList()
        val repeatTag = time?.repeatTag
        val repeatOften = time?.repeatOften
        val extractedTimePhrase = time?.text ?: ""

        if (occurrences.any { it.end != null && it.start > it.end }) return null

        val meta = if (occurrences.isEmpty()) {
            listOf(
                TaskMeta(
                    startTime = null,
                    endTime = null,
                    repeatTag = repeatTag,
                    repeatOften = repeatOften.let { rep -> if (rep == 0) null else repeatOften },
                )
            )
        } else {
            occurrences.map {
                TaskMeta(
                    startTime = it.start,
                    endTime = it.end,
                    repeatTag = repeatTag,
                    repeatOften = repeatOften.let { rep -> if (rep == 0) null else repeatOften }
                )
            }
        }

        // no start time
        return Task(
            taskInfo = TaskInfo(
                title = textExtracted(timeIndex),
                description = description,
                extractedTimePhrase = extractedTimePhrase
            ),
            meta = meta,
            tags = tags.map { it.tag }
        )
    }

    private fun removeRangesFromString(input: String, ranges: List<IntRange>): String {
        // Sort ranges by start index in descending order to avoid index shifting
        val sortedRanges = ranges.sortedByDescending { it.first }

        var result = input
        for (range in sortedRanges) {
            // Ensure the range is within the bounds of the string
            val safeStart = range.first.coerceIn(0, result.length)
            val safeEnd = range.last.coerceIn(0, result.length - 1)
            if (safeStart <= safeEnd) {
                result = result.removeRange(safeStart..safeEnd)

                // the words on either side each had their own space, so only keep one
                if (safeStart in 1..result.lastIndex &&
                    result[safeStart - 1].isWhitespace() &&
                    result[safeStart].isWhitespace()
                ) {
                    result = result.removeRange(safeStart..safeStart)
                }
            }
        }

        return result.trim()
    }
}

data class ParsedTag(
    val extractedRange: IntRange,
    val tag: TaskTag,
)

/**
 * One start of a [ParsedTime] with its own end.
 *
 * @property end when it ends, or when it stops repeating if the [ParsedTime] repeats
 */
data class ParsedOccurrence(
    val start: Long,
    val end: Long?,
)

data class ParsedTime(
    val text: String,
    val extractedRange: IntRange,
    val occurrences: List<ParsedOccurrence>,
    val tagsTimeStart: Set<Time>,
    val tagsTimeEnd: Set<Time>,
    val repeatTag: Time?,
    val repeatOften: Int,
) {
    val startTimes: Set<Long> get() = occurrences.map { it.start }.toSet()
    val endTimes: Set<Long> get() = occurrences.mapNotNull { it.end }.toSet()
}
