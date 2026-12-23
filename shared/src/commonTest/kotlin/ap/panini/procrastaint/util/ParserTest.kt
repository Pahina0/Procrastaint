package ap.panini.procrastaint.util

import ap.panini.kwhen.configs.ENConfig
import ap.panini.procrastaint.data.repositories.occurrences
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

class ParserTest {
    private val timeZone = TimeZoneContext.System.currentTimeZone()

    private class FakeClock(var time: Instant) : Clock {
        override fun now() = time
    }

    // a Wednesday
    private val clock = FakeClock(at(2025, 6, 11, 8).toInstant(timeZone, TransitionHandler.USE_OFFSET_BEFORE))
    private val parser = Parser(clock = clock)

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0) =
        LocalDateTime(year, month, day, hour, minute)

    private fun Long.local() = Instant.fromEpochMilliseconds(this).toLocalDateTime(timeZone)

    private fun parseTime(input: String) = parser.parse(input).times.first()

    private fun task(input: String) = assertNotNull(parser.parse(input).toTask(timeIndex = 0, description = ""))

    private fun title(input: String) = task(input).taskInfo.title

    @Test
    fun relativeDatesFollowTheClock() {
        assertEquals(at(2025, 6, 12, 17), parseTime("Gym tomorrow at 5pm").startTimes.single().local())

        clock.time += 3.days

        assertEquals(at(2025, 6, 15, 17), parseTime("Gym tomorrow at 5pm").startTimes.single().local())
    }

    @Test
    fun passedDatesMoveToTheNextOccurrence() {
        assertEquals(at(2025, 7, 3, 9), parseTime("Rent on the 3rd at 9am").startTimes.single().local())
        assertEquals(at(2025, 6, 12, 7), parseTime("Run at 7am").startTimes.single().local())
        // said relative to now, so it stays
        assertEquals(at(2025, 6, 10, 9), parseTime("Run yesterday at 9am").startTimes.single().local())
    }

    @Test
    fun changingTimeZoneKeepsTheOtherSettings() {
        val config = ENConfig(
            morning = 5,
            afternoon = 13,
            evening = 17,
            night = 22,
            use24 = true,
            useEuropeanDate = true,
            timeZone = TimeZone.UTC,
            preferFuture = true
        )
        val moved = config.withTimeZone(TimeZoneContext.System.get("Asia/Tokyo"))

        assertEquals(TimeZoneContext.System.get("Asia/Tokyo"), moved.timeZone)
        assertEquals(config, moved.withTimeZone(TimeZone.UTC))
    }

    @Test
    fun eachStartHasItsOwnEnd() {
        val meta = task("Work monday and wednesday from 9am to 5pm").meta

        assertEquals(2, meta.size)
        meta.forEach {
            val start = assertNotNull(it.startTime).local()
            val end = assertNotNull(it.endTime).local()
            assertEquals(9, start.hour)
            assertEquals(17, end.hour)
            assertEquals(start.date, end.date)
        }
        assertEquals(2, meta.map { it.startTime }.toSet().size)
    }

    @Test
    fun repeatingClockRangeKeepsRepeating() {
        val time = parseTime("Gym every tuesday from 9am to 5pm")
        assertTrue(time.endTimes.isEmpty())
        assertTrue(time.tagsTimeEnd.isEmpty())

        val task = task("Gym every tuesday from 9am to 5pm")
        assertEquals("Gym", task.taskInfo.title)

        val from = clock.now()
        val starts = task.occurrences(from.toEpochMilliseconds(), (from + 28.days).toEpochMilliseconds(), timeZone)
            .map { it.currentEventTime.local() }
        assertEquals(listOf(at(2025, 6, 17, 9), at(2025, 6, 24, 9), at(2025, 7, 1, 9), at(2025, 7, 8, 9)), starts)
    }

    @Test
    fun repeatingUntilADateStops() {
        val time = parseTime("Stretch every day for 3 months")
        assertEquals(Time.DAY, time.repeatTag)
        assertEquals(at(2025, 9, 11, 8).date, time.endTimes.single().local().date)
    }

    @Test
    fun repeatingWithinADayStopsAtTheClockTime() {
        val time = parseTime("Drink water every hour until 5pm")
        assertEquals(Time.HOUR, time.repeatTag)
        assertEquals(at(2025, 6, 11, 17), time.endTimes.single().local())
    }

    @Test
    fun singleRangeKeepsItsEnd() {
        val meta = task("Meeting tomorrow from 3pm to 5pm").meta.single()
        assertEquals(at(2025, 6, 12, 15), meta.startTime?.local())
        assertEquals(at(2025, 6, 12, 17), meta.endTime?.local())
    }

    @Test
    fun titleHasNoLeftoverSpaces() {
        assertEquals("Meeting with Sam", title("Meeting tomorrow with Sam"))
        assertEquals("call mom", title("tomorrow call mom"))
        assertEquals("Call mom", title("Call mom tomorrow"))
        assertEquals("Run home", title("Run #health tomorrow home"))
        assertEquals("Run home", title("Run tomorrow #health home"))
        assertEquals("Run", title("#health Run tomorrow"))
    }

    @Test
    fun originalTextParsesBackTheSame() {
        val task = task("Meeting tomorrow at 5pm with Sam #work")
        val again = task(task.generateOriginalText())

        assertEquals(task.taskInfo.title, again.taskInfo.title)
        assertEquals(task.taskInfo.extractedTimePhrase, again.taskInfo.extractedTimePhrase)
        assertEquals(task.meta.map { it.startTime }, again.meta.map { it.startTime })
        assertEquals(listOf("work"), again.tags.map { it.title })
    }

    @Test
    fun onboardingExamples() {
        // what TryPage checks before showing success
        listOf("Brush teeth at 9pm every day", "Brush teeth at 9pm everyday").forEach {
            val time = parseTime(it)
            assertEquals(1, time.repeatOften, it)
            assertEquals(Time.DAY, time.repeatTag, it)
            assertEquals(21, time.startTimes.single().local().hour, it)
            assertEquals("Brush teeth", title(it))
        }

        assertEquals("Write a task", title("Write a task at 8 everyday starting on friday for 3 months"))
        assertEquals("Start cooking", title("Start cooking at 11am for 5 weeks every tuesday"))
        assertEquals("Prepare for a party", title("Prepare for a party in a week"))
        // 8 June has passed, so it is next year's
        assertEquals(at(2026, 6, 8, 21), parseTime("Meditate jun 8th 9pm").startTimes.single().local())

        val jog = parseTime("Go on a jog every mon, thurs, sun at 6am")
        assertEquals(Time.WEEK, jog.repeatTag)
        assertEquals(listOf(12, 15, 16), jog.startTimes.map { it.local().day })
    }
}
