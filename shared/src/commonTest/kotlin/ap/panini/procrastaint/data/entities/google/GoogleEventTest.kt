package ap.panini.procrastaint.data.entities.google

import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskCompletion
import ap.panini.procrastaint.data.entities.TaskInfo
import ap.panini.procrastaint.data.entities.TaskMeta
import ap.panini.procrastaint.data.entities.google.GoogleEvent.Companion.buildGoogleEvents
import ap.panini.procrastaint.util.Time
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalTime::class)
class GoogleEventTest {
    private val newYork = TimeZoneContext.System.get("America/New_York")
    private val uuid = "abc"

    private fun at(year: Int, month: Int, day: Int, hour: Int) =
        LocalDateTime(year, month, day, hour, 0)
            .toInstant(newYork, TransitionHandler.USE_OFFSET_BEFORE)
            .toEpochMilliseconds()

    private fun task(
        vararg meta: TaskMeta,
        createdAt: Long = at(2026, 3, 4, 22),
        completions: List<TaskCompletion> = emptyList(),
    ) = Task(
        taskInfo = TaskInfo(title = "Gym", createdAt = createdAt, taskId = 7),
        meta = meta.toList(),
        completions = completions,
    )

    @Test
    fun testRepeatIntervalIsSent() {
        val everyOtherWeek = buildGoogleEvents(
            task(
                TaskMeta(startTime = at(2026, 3, 3, 17), repeatTag = Time.WEEK, repeatOften = 2, taskId = 7, metaId = 1)
            ),
            uuid,
            newYork
        ).single()
        assertEquals(listOf("RRULE:FREQ=WEEKLY;INTERVAL=2"), everyOtherWeek.recurrence)

        val everyWeek = buildGoogleEvents(
            task(
                TaskMeta(startTime = at(2026, 3, 3, 17), repeatTag = Time.WEEK, repeatOften = 1, taskId = 7, metaId = 1)
            ),
            uuid,
            newYork
        ).single()
        assertEquals(listOf("RRULE:FREQ=WEEKLY"), everyWeek.recurrence)
    }

    @Test
    fun testTimedEventUsesTheDeviceTimeZone() {
        val event = buildGoogleEvents(
            task(
                TaskMeta(startTime = at(2026, 3, 3, 17), repeatTag = Time.DAY, repeatOften = 1, taskId = 7, metaId = 1)
            ),
            uuid,
            newYork
        ).single()

        assertEquals("America/New_York", event.start.timeZone)
        assertEquals("2026-03-03T22:00:00Z", event.start.dateTime)
        assertEquals("2026-03-03T22:30:00Z", event.end.dateTime)
        assertNull(event.start.date)
        assertEquals("7${uuid}1", event.id)
    }

    @Test
    fun testUntimedTaskIsAllDayOnTheDayItWasMade() {
        // 10pm in New York is already the next day in UTC, so the local date has to be used
        val event = buildGoogleEvents(
            task(
                TaskMeta(
                    startTime = null,
                    endTime = at(2026, 3, 20, 12),
                    repeatTag = Time.DAY,
                    repeatOften = 1,
                    taskId = 7,
                    metaId = 1
                )
            ),
            uuid,
            newYork
        ).single()

        assertEquals("2026-03-04", event.start.date)
        assertEquals("2026-03-05", event.end.date)
        assertNull(event.start.dateTime)
        assertEquals(listOf("RRULE:FREQ=DAILY;UNTIL=20260320"), event.recurrence)
        assertTrue(event.reminders.overrides.isEmpty())
    }

    @Test
    fun testCheckedOneOffTaskShowsCheckAndNoReminder() {
        val meta = TaskMeta(startTime = at(2026, 3, 3, 17), taskId = 7, metaId = 1)

        val unchecked = buildGoogleEvents(task(meta), uuid, newYork).single()
        assertEquals("Gym", unchecked.summary)
        assertEquals(GoogleEvent.Reminder(), unchecked.reminders)

        val checked = buildGoogleEvents(
            task(meta, completions = listOf(TaskCompletion(1, 0, taskId = 7, metaId = 1))),
            uuid,
            newYork
        ).single()
        assertEquals("✓ Gym", checked.summary)
        assertTrue(checked.reminders.overrides.isEmpty())
    }

    @Test
    fun testRepeatsGoogleCantShowAreLeftOut() {
        val events = buildGoogleEvents(
            task(
                TaskMeta(startTime = at(2026, 3, 3, 17), repeatTag = Time.HOUR, repeatOften = 1, taskId = 7, metaId = 1)
            ),
            uuid,
            newYork
        )
        assertTrue(events.isEmpty())
    }

    @Test
    fun testOccurrenceMatchesWhateverOffsetGoogleUses() {
        val event = GoogleEvent(
            id = "x",
            start = GoogleEvent.Time(dateTime = "2026-03-03T17:00:00-05:00"),
            end = GoogleEvent.Time(dateTime = "2026-03-03T17:30:00-05:00"),
        )
        assertTrue(event.startsAt(at(2026, 3, 3, 17), newYork))
        assertTrue(!event.startsAt(at(2026, 3, 3, 18), newYork))

        val allDay = GoogleEvent(
            id = "y",
            start = GoogleEvent.Time(date = "2026-03-03"),
            end = GoogleEvent.Time(date = "2026-03-04"),
        )
        assertTrue(allDay.startsAt(at(2026, 3, 3, 0), newYork))
        assertTrue(!allDay.startsAt(at(2026, 3, 4, 0), newYork))
    }
}
