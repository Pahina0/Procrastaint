package ap.panini.procrastaint.data.repositories

import ap.panini.procrastaint.data.database.dao.TaskDao
import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskCompletion
import ap.panini.procrastaint.data.entities.TaskInfo
import ap.panini.procrastaint.data.entities.TaskMeta
import ap.panini.procrastaint.data.entities.TaskSingle
import ap.panini.procrastaint.data.entities.TaskTag
import ap.panini.procrastaint.data.entities.TaskTagCrossRef
import ap.panini.procrastaint.notifications.NotificationManager
import ap.panini.procrastaint.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch

private const val SharedFlowStopTimeoutMillis = 5_000L

@Suppress("TooManyFunctions")
open class TaskRepository(
    private val taskDao: TaskDao,
    private val calendar: NetworkCalendarRepository? = null,
    private val notificationManager: NotificationManager? = null,
    private val callbacks: List<RepositoryCallback> = emptyList(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {

    // One upstream query per table no matter how many screens observe tags.
    // replayExpirationMillis = 0 drops the cached value once nobody listens, so a new subscriber never sees stale tags.
    private val sharing = SharingStarted.WhileSubscribed(
        stopTimeoutMillis = SharedFlowStopTimeoutMillis,
        replayExpirationMillis = 0
    )

    private val sharedTags: Flow<List<TaskTag>> = taskDao.getTags().shareIn(scope, sharing, replay = 1)

    private val sharedTaskTagsMap: Flow<Map<Long, List<TaskTag>>> =
        combine(sharedTags, taskDao.getTagCrossRefs()) { tags, refs ->
            val tagById = tags.associateBy { it.tagId }
            refs.groupBy({ it.taskId }, { tagById[it.tagId] })
                .mapValues { (_, tagList) -> tagList.filterNotNull() }
        }.shareIn(scope, sharing, replay = 1)

    private fun notifyDataChanged() {
        if (callbacks.isEmpty()) return
        scope.launch { callbacks.forEach { it.onDataChanged() } }
    }

    /**
     * Fixes invalid tag colors before they are written.
     */
    private fun TaskTag.validated(): TaskTag =
        if (toRgbOrNull() == null) copy(color = TaskTag.generateRandomColor()) else this

    private fun Task.withValidatedTags(): Task = copy(tags = tags.map { it.validated() })

    /**
     * Notification and calendar updates after a task is inserted
     */
    private suspend fun afterInsert(id: Long) {
        val updatedTask = getTaskOrNull(id) ?: return
        notificationManager?.create(updatedTask)
        calendar?.createTask(updatedTask)
    }

    /**
     * Notification and calendar updates after a task is deleted.
     * Uses the in-memory [task] because its rows are already gone.
     */
    private suspend fun afterDelete(task: Task) {
        notificationManager?.delete(task)
        calendar?.deleteTask(task)
    }

    open suspend fun insertTask(tasks: Task): Boolean {
        val id = taskDao.insertFullTask(tasks.withValidatedTags())

        scope.launch { afterInsert(id) }
        notifyDataChanged()

        return true
    }

    suspend fun getTask(id: Long): Task = taskDao.getTask(id)
    suspend fun getTaskOrNull(id: Long): Task? = taskDao.getTaskOrNull(id)

    open fun getTags(): Flow<List<TaskTag>> = sharedTags
    suspend fun getTagOrNull(title: String): TaskTag? = taskDao.getTagOrNull(title)
    suspend fun getTag(id: Long): TaskTag = taskDao.getTag(id)

    suspend fun upsertTaskTagCrossRef(taskTagCrossRef: TaskTagCrossRef) =
        taskDao.insertTagCrossRef(taskTagCrossRef)

    suspend fun upsertTaskTag(tag: TaskTag): Long {
        // check if valid color
        val tag = tag.validated()

        if (tag.tagId != 0L) {
            taskDao.updateTag(tag)
            return tag.tagId
        }

        return taskDao.insertTag(tag)
    }

    suspend fun deleteTag(tag: TaskTag) {
        taskDao.deleteTag(tag)
        notifyDataChanged()
    }

    open suspend fun deleteTagWithTasks(tag: TaskTag) {
        val tasks = taskDao.getTaskTagCrossRef(tag.tagId)
        taskDao.deleteTag(tag)

        for (task in tasks) {
            val fullTask = getTaskOrNull(task.taskId) ?: continue
            taskDao.deleteFullTask(fullTask.taskInfo)
            scope.launch { afterDelete(fullTask) }
        }
        notifyDataChanged()
    }

    open suspend fun editTask(newTask: Task) {
        val oldTask = getTask(newTask.taskInfo.taskId)
        editTask(oldTask, newTask)
    }

    open suspend fun editTask(oldTask: Task, editedTask: Task) {
        // an edit never changes when the task was made
        val newTask = editedTask.copy(taskInfo = editedTask.taskInfo.copy(createdAt = oldTask.taskInfo.createdAt))

        if (oldTask.meta.size != newTask.meta.size || oldTask.meta.zip(newTask.meta).any { (o, n) ->
                o.repeatOften != n.repeatOften || o.repeatTag != n.repeatTag || o.startTime != n.startTime
            }
        ) {
            // the schedule changed, so the task is rebuilt in one transaction
            val id = taskDao.replaceFullTask(oldTask.taskInfo, newTask.withValidatedTags())
            scope.launch {
                afterDelete(oldTask)
                afterInsert(id)
            }
            notifyDataChanged()
            return
        }

        if (oldTask.taskInfo != newTask.taskInfo) {
            taskDao.updateTaskInfo(newTask.taskInfo)
        }

        oldTask.meta.zip(newTask.meta).forEach { (old, new) ->
            if (old != new) {
                taskDao.updateTaskMeta(new)
            }
        }

        // the stored task, so the calendar also gets its completions
        calendar?.updateTask(getTaskOrNull(newTask.taskInfo.taskId) ?: newTask)

        notifyDataChanged()
    }

    /**
     * Complete forever
     * must be a repeating task
     * @param task
     */
    open suspend fun removeFutureRepeats(task: Task, from: Long = Date.getTime()) {
        // cancel already scheduled notifications for the repeats being removed
        notificationManager?.delete(task, after = from)
        editTask(task, task.copy(meta = task.meta.map { it.copy(endTime = from) }))
    }

    open suspend fun deleteTask(task: Task) {
        taskDao.deleteFullTask(task.taskInfo)

        scope.launch { afterDelete(task) }
        notifyDataChanged()
    }

    suspend fun getTagStartingWith(title: String) = taskDao.getTagsStarting(title)

    open suspend fun deleteTask(taskId: Long) {
        deleteTask(getTask(taskId))
    }

    open suspend fun completeTask(task: TaskSingle, completionTime: Long = Date.getTime()) {
        addCompletion(
            TaskCompletion(
                completionTime = completionTime,
                forTime = task.currentEventTime,
                taskId = task.taskId,
                metaId = task.metaId
            )
        )
    }

    open suspend fun addCompletion(taskCompletion: TaskCompletion) {
        val id = taskDao.insertTaskCompletion(
            taskCompletion
        )

        scope.launch {
            val task = getTaskOrNull(taskCompletion.taskId) ?: return@launch
            val occurrence = task.occurrences(taskCompletion.forTime, taskCompletion.forTime)
                .firstOrNull { it.metaId == taskCompletion.metaId }
            occurrence?.let { notificationManager?.delete(it) }
            calendar?.addCompletion(task, taskCompletion.copy(completionId = id))
        }
        notifyDataChanged()
    }

    open suspend fun removeCompletion(taskCompletion: TaskCompletion) {
        taskDao.deleteTaskCompletion(
            taskCompletion
        )

        scope.launch {
            val task = getTaskOrNull(taskCompletion.taskId) ?: return@launch
            val occurrence = task.occurrences(taskCompletion.forTime, taskCompletion.forTime)
                .firstOrNull { it.metaId == taskCompletion.metaId }
            occurrence?.let { notificationManager?.create(it) }
            calendar?.removeCompletion(task, taskCompletion)
        }
        notifyDataChanged()
    }

    fun getTaskTagsMap(): Flow<Map<Long, List<TaskTag>>> = sharedTaskTagsMap

    open fun getTasks(
        from: Long = Date.getTodayStart(),
        to: Long? = null,
        taskId: Long? = null,
        tagId: Long? = null,
        maxRepetition: Long = Long.MAX_VALUE,
        includeNoTimeTasks: Boolean = false
    ): Flow<List<TaskSingle>> =
        taskDao.getTasks(from, to, taskId, tagId, includeNoTimeTasks).organize(
            from = from,
            to = to ?: Long.MAX_VALUE,
            maxRepetition = maxRepetition
        )

    open fun getOverdueTasks(before: Long): Flow<List<TaskSingle>> =
        taskDao.getOverdueTasks(before)
            .organize(from = 0, to = before)
            .map { tasks ->
                tasks.filter { it.completed == null && it.currentEventTime < before }
            }

    private suspend fun rescheduleNonRecurringTask(taskSingle: TaskSingle, targetDate: Long) {
        val originalTask = getTaskOrNull(taskSingle.taskId) ?: return
        val updatedMeta = originalTask.meta.map { meta ->
            if (meta.metaId == taskSingle.metaId) {
                meta.copy(startTime = targetDate)
            } else {
                meta
            }
        }
        updatedMeta.filter { it.metaId == taskSingle.metaId }.forEach { meta ->
            taskDao.updateTaskMeta(meta)
        }
        val updatedTask = originalTask.copy(meta = updatedMeta)
        calendar?.updateTask(updatedTask)
        notifyDataChanged()
    }

    private suspend fun rescheduleRecurringTask(taskSingle: TaskSingle, targetDate: Long) {
        completeTask(taskSingle)
        val originalTask = getTaskOrNull(taskSingle.taskId)
        val oneOffTask = Task(
            taskInfo = TaskInfo(
                title = originalTask?.taskInfo?.title ?: taskSingle.title,
                description = originalTask?.taskInfo?.description ?: taskSingle.description,
                extractedTimePhrase = originalTask?.taskInfo?.extractedTimePhrase ?: "",
                taskId = 0
            ),
            meta = listOf(
                TaskMeta(
                    startTime = targetDate,
                    endTime = null,
                    repeatTag = null,
                    repeatOften = null,
                    taskId = 0,
                    metaId = 0
                )
            ),
            completions = emptyList(),
            tags = originalTask?.tags ?: taskSingle.tags
        )
        insertTask(oneOffTask)
    }

    open suspend fun moveOverdueTasksToDate(tasks: List<TaskSingle>, targetDate: Long) {
        for (taskSingle in tasks) {
            val isRecurring = taskSingle.repeatOften != null && taskSingle.repeatTag != null
            if (isRecurring) {
                rescheduleRecurringTask(taskSingle, targetDate)
            } else {
                rescheduleNonRecurringTask(taskSingle, targetDate)
            }
        }
    }

    /**
     * Expands task rows into every occurrence in the window, attaching tags
     *
     * @param from
     * @param to
     * @param maxRepetition
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun Flow<List<TaskSingle>>.organize(
        from: Long,
        to: Long = Long.MAX_VALUE,
        maxRepetition: Long = Long.MAX_VALUE
    ): Flow<List<TaskSingle>> =
        combine(this, sharedTaskTagsMap) { rows, tagMap -> rows to tagMap }
            .mapLatest { (rows, tagMap) -> expandTaskRows(rows, tagMap, from, to, maxRepetition) }
}
