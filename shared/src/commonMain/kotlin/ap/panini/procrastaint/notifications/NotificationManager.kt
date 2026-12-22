package ap.panini.procrastaint.notifications

import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskMeta
import ap.panini.procrastaint.data.entities.TaskSingle
import ap.panini.procrastaint.data.repositories.TaskRepository
import ap.panini.procrastaint.data.repositories.occurrences
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format
import kotlinx.datetime.format.Padding
import kotlinx.datetime.toLocalDateTime
import org.koin.mp.KoinPlatform.getKoin
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class NotificationManager {
    companion object {
        private const val HOURS_AHEAD = 32
    }

    var callback: ((CallbackBundle) -> Unit)? = null

    // prevent circular dependencies via lazy
    private val tasksRepo: TaskRepository by lazy { getKoin().get() }

    /**
     * Create a notification from a single task event
     *
     * @param task
     */
    internal fun create(task: TaskSingle) {
        val uuid = TaskMeta(
            task.startTime,
            task.endTime,
            task.repeatTag,
            task.repeatOften,
            task.taskId,
            task.metaId
        ).generateUuid(task.currentEventTime)
        callback?.invoke(
            CallbackBundle.Create(
                uuid,
                task.taskId,
                task.metaId,
                task.currentEventTime
            )
        )
    }

    internal fun delete(task: TaskSingle) {
        val uuid = TaskMeta(
            task.startTime,
            task.endTime,
            task.repeatTag,
            task.repeatOften,
            task.taskId,
            task.metaId
        ).generateUuid(task.currentEventTime)
        callback?.invoke(
            CallbackBundle.Delete(
                uuid,
                task.taskId,
                task.metaId,
                task.currentEventTime
            )
        )
    }

    /**
     * Create notifications for the upcoming events of a task, calling callback
     *
     * @param task the task to get from
     */
    @OptIn(ExperimentalTime::class)
    internal fun create(task: Task) {
        val now = Clock.System.now().toEpochMilliseconds()
        task.occurrences(now, now + HOURS_AHEAD.hours.inWholeMilliseconds).forEach {
            create(it)
        }
    }

    /**
     * Delete any upcoming notifications of a task.
     * Works from the in-memory task, so it also works after the task was removed from the database.
     *
     * @param task
     * @param after only delete events strictly after this time
     */
    @OptIn(ExperimentalTime::class)
    internal fun delete(task: Task, after: Long = Long.MIN_VALUE) {
        val now = Clock.System.now().toEpochMilliseconds()
        task.occurrences(now, now + HOURS_AHEAD.hours.inWholeMilliseconds)
            .filter { it.currentEventTime > after }
            .forEach { delete(it) }
    }

    @OptIn(ExperimentalTime::class)
    private fun TaskMeta.generateUuid(eventTime: Long): Int {
        val time =
            buildString {
                append(
                    Instant.fromEpochMilliseconds(eventTime).toLocalDateTime(TimeZone.UTC)
                        .format(
                            LocalDateTime.Format {
                                day(padding = Padding.ZERO)
                                hour()
                                minute()
                                second()
                            }
                        )
                )
                append(taskId)
            }

        // ensures its always valid number
        return time.toIntOrNull() ?: -(time.toLong() % Int.MAX_VALUE).toInt()
    }

    /**
     * Get next day notifications and calls callback
     *
     */
    @OptIn(ExperimentalTime::class)
    suspend fun getNextDayNotifications() {
        val now = Clock.System.now().toEpochMilliseconds()
        val tasks = tasksRepo.getTasks(now, now + HOURS_AHEAD.hours.inWholeMilliseconds).first()

        if (callback == null) throw NullPointerException("Make sure you initialize `callback`")

        tasks.forEach {
            if (it.completed == null) {
                val uuid = TaskMeta(
                    it.startTime,
                    it.endTime,
                    it.repeatTag,
                    it.repeatOften,
                    it.taskId,
                    it.metaId
                ).generateUuid(it.currentEventTime)
                callback?.invoke(
                    CallbackBundle.Create(
                        uuid,
                        it.taskId,
                        it.metaId,
                        it.currentEventTime
                    )
                )
            }
        }
    }

    sealed class CallbackBundle(
        open val uuid: Int,
        open val taskId: Long,
        open val metaId: Long,
        open val scheduledTime: Long,
    ) {
        class Create(
            override val uuid: Int,
            override val taskId: Long,
            override val metaId: Long,
            override val scheduledTime: Long,
        ) : CallbackBundle(uuid, taskId, metaId, scheduledTime)

        class Delete(
            override val uuid: Int,
            override val taskId: Long,
            override val metaId: Long,
            override val scheduledTime: Long,
        ) : CallbackBundle(uuid, taskId, metaId, scheduledTime)
    }
}
