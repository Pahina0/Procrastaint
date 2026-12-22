package ap.panini.procrastaint.ui.widget

import ap.panini.procrastaint.data.entities.TaskSingle
import ap.panini.procrastaint.data.entities.TaskTag
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

private const val HealthTagRed = 0x2E
private const val HealthTagGreen = 0x9D
private const val HealthTagBlue = 0x6A
private const val TaskDurationMillis = 3_600_000L

private val MissedAt = LocalTime(hour = 18, minute = 0)
private val GymAt = LocalTime(hour = 17, minute = 0)
private val LaundryAt = LocalTime(hour = 19, minute = 30)
private val DoctorAt = LocalTime(hour = 10, minute = 0)

/**
 * Sample content for the widget picker. Runs through the same [buildUpcomingWidgetState] as the
 * live widget, so labels and times follow the user's locale and 12/24-hour setting.
 */
@OptIn(ExperimentalTime::class)
fun previewState(
    clock: Clock = Clock.System,
    zone: TimeZone = TimeZone.currentSystemDefault()
): UpcomingWidgetUiState {
    val today = clock.todayIn(zone)
    val tomorrow = today.plus(1, DateTimeUnit.DAY)
    val yesterday = today.minus(1, DateTimeUnit.DAY)

    val health = TaskTag(
        displayTitle = "health",
        title = "health",
        info = "",
        color = TaskTag.rgbToHex(HealthTagRed, HealthTagGreen, HealthTagBlue)
    )

    val overdue = listOf(
        sampleTask(id = 1L, title = "Reply to landlord", at = yesterday.at(MissedAt, zone))
    )
    val upcoming = listOf(
        sampleTask(id = 2L, title = "Gym", at = today.at(GymAt, zone), tags = listOf(health)),
        sampleTask(id = 3L, title = "Do laundry", at = today.at(LaundryAt, zone)),
        sampleTask(id = 4L, title = "Doctor visit", at = tomorrow.at(DoctorAt, zone))
    )

    return buildUpcomingWidgetState(
        todayStart = today.atStartOfDayIn(zone).toEpochMilliseconds(),
        overdue = overdue,
        upcoming = upcoming,
        recentlyCompleted = emptySet(),
        zone = zone
    )
}

@OptIn(ExperimentalTime::class)
private fun LocalDate.at(time: LocalTime, zone: TimeZone): Long =
    atTime(time).toInstant(zone).toEpochMilliseconds()

private fun sampleTask(
    id: Long,
    title: String,
    at: Long,
    tags: List<TaskTag> = emptyList()
) = TaskSingle(
    taskId = id,
    metaId = id,
    completionId = 0L,
    title = title,
    description = "",
    completed = null,
    startTime = at,
    endTime = at + TaskDurationMillis,
    repeatTag = null,
    repeatOften = null,
    currentEventTime = at,
    tags = tags
)
