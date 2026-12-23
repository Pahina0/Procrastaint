package ap.panini.procrastaint.util

import ap.panini.kwhen.Recurrence
import ap.panini.kwhen.TimeParser
import ap.panini.kwhen.TimeUnit
import ap.panini.kwhen.configs.ENConfig
import ap.panini.procrastaint.data.entities.TaskTag
import ap.panini.procrastaint.data.repositories.PreferenceRepository
import ap.panini.procrastaint.data.repositories.TaskRepository
import ap.panini.procrastaint.util.Time.Companion.toTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.toInstant
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import ap.panini.kwhen.Parsed as KWhenParsed

/** Units that make an end a date rather than just a time of day. */
private val DateUnits = setOf(TimeUnit.DAY, TimeUnit.WEEK, TimeUnit.MONTH, TimeUnit.YEAR)

@OptIn(ExperimentalTime::class)
class Parser(
    private val db: TaskRepository? = null,
    private val preferenceRepository: PreferenceRepository? = null,
    coroutineScope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob()),
    private val clock: Clock = Clock.System
) {
    /** Starts with the app's defaults, which are used until the preferences load or when there are none (iOS). */
    @Volatile
    internal var cachedConfig: ENConfig = ENConfig(
        preferFuture = PreferenceRepository.boolPreference[PreferenceRepository.KWHEN_PREFER_FUTURE]!!
    )
        private set

    /** Kept between calls because KWhen compiles its patterns once per config. */
    @Volatile
    private var cachedTimeParser: TimeParser = TimeParser(cachedConfig)

    /**
     * Tags by title, kept in memory so parsing (which runs on every keystroke) never reads the database.
     * Null until the first load finishes.
     */
    @Volatile
    private var cachedTags: Map<String, TaskTag>? = null

    init {
        preferenceRepository?.let { repo ->
            coroutineScope.launch {
                repo.getKwhenConfig().collect { config ->
                    cachedConfig = config
                }
            }
        }
        db?.let { repository ->
            coroutineScope.launch {
                repository.getTags().collect { tags ->
                    // reversed so the first tag with a title wins, like the SQL lookup
                    cachedTags = tags.asReversed().associateBy { it.title }
                }
            }
        }
    }

    private fun findTag(title: String): TaskTag? {
        val repository = db ?: return null
        val tags = cachedTags
        // only hits the database if parsing happens before the cache has loaded
        return if (tags != null) tags[title] else runBlocking { repository.getTagOrNull(title) }
    }

    /**
     * The parser for the current settings and time zone, rebuilt only when either has changed.
     */
    private fun timeParser(): TimeParser {
        val config = cachedConfig.withTimeZone(TimeZoneContext.System.currentTimeZone())
        val cached = cachedTimeParser
        return if (cached.config == config) cached else TimeParser(config).also { cachedTimeParser = it }
    }

    fun parse(input: String): Parsed {
        val textParser = timeParser()

        val tagRegex = Regex("(\\s*)#(\\S+)")
        val tagMatches = tagRegex.findAll(input)

        val tags = tagMatches.map {
            val tag = it.groupValues[2] // Extract the actual tag without #
            ParsedTag(
                tag =
                findTag(tag) ?: TaskTag(tag),
                extractedRange = it.range
            )
        }.toList()

        val times = textParser.parse(input, now = clock.now()).map {
            it.toParsedTime(textParser.config.timeZone)
        }

        return Parsed(
            text = input,
            times = times,
            tags = tags
        )
    }

    private fun KWhenParsed.toParsedTime(timeZone: TimeZone): ParsedTime {
        val endsEachDay = recurrence?.endsEachDay(specifiedEnd) == true

        return ParsedTime(
            text = text,
            extractedRange = range,
            occurrences = occurrences.map {
                ParsedOccurrence(
                    start = it.start.toMilliseconds(timeZone),
                    end = if (endsEachDay) null else it.end?.toMilliseconds(timeZone)
                )
            },
            tagsTimeStart = specifiedStart.map { it.toTime() }.toSet(),
            tagsTimeEnd = if (endsEachDay) emptySet() else specifiedEnd.map { it.toTime() }.toSet(),
            repeatTag = recurrence?.unit?.toTime(),
            repeatOften = recurrence?.interval ?: 0,
        )
    }

    /**
     * Whether the end is when each repetition finishes ("every tuesday from 9am to 5pm") instead of when the
     * task stops repeating ("every tuesday for 3 months", "every hour until 5pm"). The end of a repeating task is
     * saved as the moment it stops, so keeping this one would leave only the first repetition.
     */
    private fun Recurrence.endsEachDay(specifiedEnd: Set<TimeUnit>) =
        unit in DateUnits && specifiedEnd.none { it in DateUnits }

    private fun LocalDateTime.toMilliseconds(timeZone: TimeZone) =
        toInstant(timeZone, TransitionHandler.USE_OFFSET_BEFORE).toEpochMilliseconds()
}

/**
 * The same settings in [timeZone].
 */
fun ENConfig.withTimeZone(timeZone: TimeZone): ENConfig =
    if (this.timeZone == timeZone) {
        this
    } else {
        ENConfig(
            morning = morning,
            afternoon = afternoon,
            evening = evening,
            night = night,
            use24 = use24,
            useEuropeanDate = useEuropeanDate,
            timeZone = timeZone,
            preferFuture = preferFuture
        )
    }
