package ap.panini.procrastaint.util

import ap.panini.procrastaint.data.models.DateFormatMode
import ap.panini.procrastaint.data.models.TimeFormatMode
import ap.panini.procrastaint.data.repositories.PreferenceRepository
import ap.panini.procrastaint.di.createDataStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.toLocalDateTime
import okio.FileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
class ParserConfigTest {

    private fun createTestRepository(): PreferenceRepository {
        val filename = "test_parser_${Uuid.random().toHexString()}.preferences_pb"
        val tempPath = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / filename
        val dataStore = createDataStore { tempPath.toString() }
        val repo = PreferenceRepository(dataStore)
        // Read once so DataStore finishes initializing the new file before a Parser
        // subscribes. Otherwise the first write can race that initial subscription and
        // the Parser's collector never sees it, making waitForCondition time out.
        runBlocking { repo.getKwhenConfig().first() }
        return repo
    }

    private suspend fun waitForCondition(timeoutMs: Long = 3000, condition: () -> Boolean) {
        val start = Clock.System.now().toEpochMilliseconds()
        while (!condition()) {
            if (Clock.System.now().toEpochMilliseconds() - start > timeoutMs) {
                error("Condition not met within $timeoutMs ms")
            }
            delay(20)
        }
    }

    @Test
    fun testDefaultMorningHourIs9() = runBlocking {
        val repo = createTestRepository()
        val parser = Parser(preferenceRepository = repo)

        waitForCondition { parser.cachedConfig.morning == 9 }

        val parsed = parser.parse("tomorrow morning")
        assertTrue(parsed.times.isNotEmpty(), "Expected parsed times for 'tomorrow morning'")
        val startTime = parsed.times.first().startTimes.first()
        val localTime = Instant.fromEpochMilliseconds(startTime)
            .toLocalDateTime(TimeZoneContext.System.currentTimeZone())
        assertEquals(9, localTime.hour)
    }

    @Test
    fun testDefaultParserWithoutRepository() {
        val parser = Parser()
        val parsed = parser.parse("tomorrow morning")
        assertTrue(parsed.times.isNotEmpty(), "Expected parsed times for default parser")
        val startTime = parsed.times.first().startTimes.first()
        val localTime = Instant.fromEpochMilliseconds(startTime)
            .toLocalDateTime(TimeZoneContext.System.currentTimeZone())
        assertEquals(9, localTime.hour)
    }

    @Test
    fun testMorningHourUpdatesTo6() = runBlocking {
        val repo = createTestRepository()
        val parser = Parser(preferenceRepository = repo)

        repo.setMorningHour(6)
        waitForCondition { parser.cachedConfig.morning == 6 }

        val parsed = parser.parse("tomorrow morning")
        assertTrue(parsed.times.isNotEmpty(), "Expected parsed times for 'tomorrow morning'")
        val startTime = parsed.times.first().startTimes.first()
        val localTime = Instant.fromEpochMilliseconds(startTime)
            .toLocalDateTime(TimeZoneContext.System.currentTimeZone())
        assertEquals(6, localTime.hour)
    }

    @Test
    fun testEuropeanDateFormatToggled() = runBlocking {
        val repo = createTestRepository()
        val parser = Parser(preferenceRepository = repo)

        // Default: US MM/DD/YYYY -> 03/04/2026 should be March 4th
        waitForCondition { !parser.cachedConfig.useEuropeanDate }
        val parsedUS = parser.parse("Doctor visit 03/04/2026")
        assertTrue(parsedUS.times.isNotEmpty(), "Expected parsed times for US date")
        val startTimeUS = parsedUS.times.first().startTimes.first()
        val localTimeUS = Instant.fromEpochMilliseconds(startTimeUS)
            .toLocalDateTime(TimeZoneContext.System.currentTimeZone())
        assertEquals(Month.MARCH, localTimeUS.month)
        assertEquals(4, localTimeUS.day)

        // Toggle European: DD/MM/YYYY -> 03/04/2026 should be April 3rd
        repo.setUseEuropeanDate(true)
        waitForCondition { parser.cachedConfig.useEuropeanDate }

        val parsedEU = parser.parse("Doctor visit 03/04/2026")
        assertTrue(parsedEU.times.isNotEmpty(), "Expected parsed times for EU date")
        val startTimeEU = parsedEU.times.first().startTimes.first()
        val localTimeEU = Instant.fromEpochMilliseconds(startTimeEU)
            .toLocalDateTime(TimeZoneContext.System.currentTimeZone())
        assertEquals(Month.APRIL, localTimeEU.month)
        assertEquals(3, localTimeEU.day)
    }

    @Test
    fun testTriStateModePropagatesToParser() = runBlocking {
        val repo = createTestRepository()
        val parser = Parser(preferenceRepository = repo)

        repo.setDateFormatMode(DateFormatMode.DMY)
        waitForCondition { parser.cachedConfig.useEuropeanDate }
        val parsedDMY = parser.parse("Doctor visit 03/04/2026")
        val startTimeDMY = parsedDMY.times.first().startTimes.first()
        val localTimeDMY = Instant.fromEpochMilliseconds(startTimeDMY)
            .toLocalDateTime(TimeZoneContext.System.currentTimeZone())
        assertEquals(Month.APRIL, localTimeDMY.month)
        assertEquals(3, localTimeDMY.day)

        repo.setDateFormatMode(DateFormatMode.MDY)
        waitForCondition { !parser.cachedConfig.useEuropeanDate }
        val parsedMDY = parser.parse("Doctor visit 03/04/2026")
        val startTimeMDY = parsedMDY.times.first().startTimes.first()
        val localTimeMDY = Instant.fromEpochMilliseconds(startTimeMDY)
            .toLocalDateTime(TimeZoneContext.System.currentTimeZone())
        assertEquals(Month.MARCH, localTimeMDY.month)
        assertEquals(4, localTimeMDY.day)
    }

    @Test
    fun testTriStateTimeFormatModePropagatesToParser() = runBlocking {
        val repo = createTestRepository()
        val parser = Parser(preferenceRepository = repo)

        repo.setTimeFormatMode(TimeFormatMode.H24)
        waitForCondition { parser.cachedConfig.use24 }
        assertTrue(parser.cachedConfig.use24)

        val parsed24 = parser.parse("meeting at 20:00")
        assertTrue(parsed24.times.isNotEmpty(), "Expected parsed times for 20:00")
        val startTime24 = parsed24.times.first().startTimes.first()
        val localTime24 = Instant.fromEpochMilliseconds(startTime24)
            .toLocalDateTime(TimeZoneContext.System.currentTimeZone())
        assertEquals(20, localTime24.hour)

        repo.setTimeFormatMode(TimeFormatMode.H12)
        waitForCondition { !parser.cachedConfig.use24 }
        assertFalse(parser.cachedConfig.use24)

        val parsed12 = parser.parse("meeting at 8pm")
        assertTrue(parsed12.times.isNotEmpty(), "Expected parsed times for 8pm")
        val startTime12 = parsed12.times.first().startTimes.first()
        val localTime12 = Instant.fromEpochMilliseconds(startTime12)
            .toLocalDateTime(TimeZoneContext.System.currentTimeZone())
        assertEquals(20, localTime12.hour)
    }

    @Test
    fun testPreferFuturePropagatesToParser() = runBlocking {
        val repo = createTestRepository()
        // 11 June 2025, so 8 June has passed
        val clock = object : Clock {
            override fun now() = Instant.parse("2025-06-11T12:00:00Z")
        }
        val parser = Parser(preferenceRepository = repo, clock = clock)

        fun parsedYear() = Instant.fromEpochMilliseconds(
            parser.parse("Meditate jun 8th 9pm").times.first().startTimes.single()
        ).toLocalDateTime(TimeZoneContext.System.currentTimeZone()).year

        assertTrue(parser.cachedConfig.preferFuture)
        assertEquals(2026, parsedYear())

        repo.setPreferFuture(false)
        waitForCondition { !parser.cachedConfig.preferFuture }
        assertEquals(2025, parsedYear())
    }
}
