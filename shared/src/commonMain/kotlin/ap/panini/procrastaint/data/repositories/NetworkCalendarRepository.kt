package ap.panini.procrastaint.data.repositories

import ap.panini.procrastaint.data.database.dao.NetworkSyncDao
import ap.panini.procrastaint.data.database.dao.TaskDao
import ap.panini.procrastaint.data.entities.NetworkSyncItem
import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskCompletion
import ap.panini.procrastaint.data.entities.TaskInfo
import ap.panini.procrastaint.data.entities.TaskMeta
import ap.panini.procrastaint.data.repositories.calendars.CalendarRepository
import ap.panini.procrastaint.data.repositories.calendars.GoogleCalendarRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Calendar repository used to access network api's of calendars
 * also used for syncing
 *
 * A change is sent right away. When that fails in a way that can pass later, it is queued and [trySync] sends it
 * again. Nothing is queued for a calendar that isn't connected; connecting uploads every task instead.
 *
 * @constructor Create empty Calendar repository
 */
@OptIn(ExperimentalTime::class)
@Suppress("TooManyFunctions")
class NetworkCalendarRepository(
    private val nsDao: NetworkSyncDao,
    private val taskDao: TaskDao,
    private val googleCalendarRepository: GoogleCalendarRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    companion object {
        /**
         * A change the calendar keeps refusing is dropped after this many tries, so it can't stay queued forever.
         * Failures to reach the calendar at all don't count.
         */
        const val MaxSyncFailures = 25
    }

    private val syncMutex = Mutex()

    private val calendars = mapOf(
        googleCalendarRepository to NetworkSyncItem.SyncData.GOOGLE,
        // can have future calendars here
    )

    private fun repo(location: NetworkSyncItem.SyncData): CalendarRepository = when (location) {
        NetworkSyncItem.SyncData.GOOGLE -> googleCalendarRepository
    }

    fun getNetworkSyncItems(): Flow<List<NetworkSyncItem>> = nsDao.getSyncItems()

    /**
     * Sends every queued change. Changes of a task are sent in the order they were made.
     *
     * @return [CalendarRepository.Response.Success] when nothing that can still pass is left in the queue
     */
    suspend fun trySync(): CalendarRepository.Response = syncMutex.withLock {
        reuploadOldEvents()

        // a reset queues every task again, which then goes in a second pass
        var result = syncPass()
        if (result == CalendarRepository.Response.CalendarReset) result = syncPass()
        if (result == CalendarRepository.Response.CalendarReset) {
            CalendarRepository.Response.Error(IllegalStateException("Calendar was reset twice"))
        } else {
            result
        }
    }

    /**
     * Queues every task once for people connected before the sync fixes, so their old events get fixed.
     */
    private suspend fun reuploadOldEvents() {
        if (!googleCalendarRepository.isLoggedIn().first() || !googleCalendarRepository.needsReupload()) return
        queueFullUpload(NetworkSyncItem.SyncData.GOOGLE)
        googleCalendarRepository.markReuploaded()
    }

    /**
     * What one pass over the queue has seen so far.
     */
    private class SyncPass {
        val loggedIn = mutableMapOf<NetworkSyncItem.SyncData, Boolean>()

        // tasks with a change still waiting in this pass; their later changes wait too
        val blocked = mutableSetOf<Pair<NetworkSyncItem.SyncData, Long?>>()
        var pending = false
        var reset = false
    }

    private suspend fun syncPass(): CalendarRepository.Response {
        val pass = SyncPass()
        for (item in nsDao.getSyncItems().first()) {
            syncItem(item, pass)
        }

        return when {
            pass.reset -> CalendarRepository.Response.CalendarReset
            pass.pending -> CalendarRepository.Response.Error(IllegalStateException("Some changes are still queued"))
            else -> CalendarRepository.Response.Success
        }
    }

    private suspend fun syncItem(item: NetworkSyncItem, pass: SyncPass) {
        val repo = repo(item.location)
        if (!pass.loggedIn.getOrPut(item.location) { repo.isLoggedIn().first() }) {
            // left from before it was disconnected; connecting uploads everything again
            nsDao.deleteSyncItem(item)
            return
        }

        if (item.taskId != null && (item.location to item.taskId) in pass.blocked) {
            pass.pending = true
            return
        }

        when (val response = executeNetworkSyncItem(repo, item)) {
            CalendarRepository.Response.Success -> nsDao.deleteSyncItem(item)

            CalendarRepository.Response.CalendarReset -> {
                nsDao.deleteSyncItem(item)
                queueFullUpload(item.location)
                pass.reset = true
            }

            is CalendarRepository.Response.Error -> onSyncFailed(item, response, pass)
        }
    }

    private suspend fun onSyncFailed(
        item: NetworkSyncItem,
        response: CalendarRepository.Response.Error,
        pass: SyncPass,
    ) {
        // the login may have been revoked by this call
        pass.loggedIn.remove(item.location)

        val failCount = item.failCount + if (response.reachedServer) 1 else 0
        if (!response.retryable || failCount >= MaxSyncFailures) {
            nsDao.deleteSyncItem(item)
        } else {
            nsDao.updateSyncItem(item.copy(failCount = failCount))
            pass.blocked += item.location to item.taskId
            pass.pending = true
        }
    }

    private suspend fun executeNetworkSyncItem(
        repo: CalendarRepository,
        item: NetworkSyncItem
    ): CalendarRepository.Response {
        val taskId = item.taskId
        if (item.action == NetworkSyncItem.SyncAction.CREATE_CALENDAR) return repo.createCalendar()
        if (taskId == null) return CalendarRepository.Response.Success

        if (item.action == NetworkSyncItem.SyncAction.DELETE_TASK) {
            // items queued by older versions don't say which event to delete
            val metaId = item.metaId ?: return CalendarRepository.Response.Success
            return repo.deleteTask(
                Task(TaskInfo(title = "", taskId = taskId), listOf(TaskMeta(taskId = taskId, metaId = metaId)))
            )
        }

        // the task as it is now, so a late change never sends an old version
        val task = taskDao.getTaskOrNull(taskId) ?: return CalendarRepository.Response.Success

        return when (item.action) {
            NetworkSyncItem.SyncAction.CREATE_TASK -> repo.createTask(task)
            NetworkSyncItem.SyncAction.UPDATE_TASK -> repo.updateTask(task)
            NetworkSyncItem.SyncAction.CHECK -> repo.addCompletion(
                task,
                item.completion() ?: return CalendarRepository.Response.Success
            )
            NetworkSyncItem.SyncAction.UNCHECK -> repo.removeCompletion(
                task,
                item.completion() ?: return CalendarRepository.Response.Success
            )
            NetworkSyncItem.SyncAction.CREATE_CALENDAR, NetworkSyncItem.SyncAction.DELETE_TASK ->
                CalendarRepository.Response.Success
        }
    }

    private fun NetworkSyncItem.completion(): TaskCompletion? {
        val metaId = metaId ?: return null
        // older items have no occurrence time; that only matters for repeating tasks
        return TaskCompletion(
            completionTime = 0,
            forTime = forTime ?: time,
            taskId = taskId ?: return null,
            metaId = metaId,
            completionId = completionId ?: 0
        )
    }

    suspend fun deleteSyncItem(item: NetworkSyncItem) {
        nsDao.deleteSyncItem(item)
    }

    /**
     * Connects Google: stores the tokens, finds or makes the calendar, then uploads every task.
     */
    suspend fun connectGoogle(accessToken: String?, refreshToken: String?): CalendarRepository.Response {
        val response = googleCalendarRepository.login(accessToken, refreshToken)
        if (response is CalendarRepository.Response.Success) {
            nsDao.deleteByLocation(NetworkSyncItem.SyncData.GOOGLE.name)
            queueFullUpload(NetworkSyncItem.SyncData.GOOGLE)
            // this upload already makes every event the new way
            googleCalendarRepository.markReuploaded()
            scope.launch { trySync() }
        }
        return response
    }

    /**
     * Disconnects Google and forgets what was waiting to be sent to it.
     */
    suspend fun logoutGoogle() {
        googleCalendarRepository.logout()
        nsDao.deleteByLocation(NetworkSyncItem.SyncData.GOOGLE.name)
    }

    /**
     * Queues every task to be sent. Creating is safe to repeat, so tasks already in the calendar are just saved again.
     */
    private suspend fun queueFullUpload(location: NetworkSyncItem.SyncData) {
        val time = now()
        taskDao.getAllTaskIds().forEach { taskId ->
            nsDao.insertNetworkSyncItem(
                NetworkSyncItem(
                    time = time,
                    location = location,
                    action = NetworkSyncItem.SyncAction.CREATE_TASK,
                    taskId = taskId
                )
            )
        }
    }

    /**
     * Sends a change of [taskId] to every connected calendar, queueing it where it can't be sent yet.
     *
     * @param queued the items that redo the change later
     * @param send sends the change now
     */
    private suspend fun push(
        taskId: Long,
        queued: (NetworkSyncItem.SyncData) -> List<NetworkSyncItem>,
        send: suspend (CalendarRepository) -> CalendarRepository.Response,
    ) {
        calendars.forEach { (calendar, loc) ->
            if (!calendar.isLoggedIn().first()) return@forEach

            // an earlier change of this task is still waiting, so this one waits behind it
            val response = if (nsDao.countForTask(taskId, loc.name) > 0) null else send(calendar)

            when (response) {
                CalendarRepository.Response.Success -> Unit

                CalendarRepository.Response.CalendarReset -> {
                    queueFullUpload(loc)
                    scope.launch { trySync() }
                }

                is CalendarRepository.Response.Error, null -> queueIfUseful(calendar, response, queued(loc))
            }
        }
    }

    /**
     * Queues [items] after a change was not sent: [response] is null when it waited behind earlier changes.
     */
    private suspend fun queueIfUseful(
        calendar: CalendarRepository,
        response: CalendarRepository.Response.Error?,
        items: List<NetworkSyncItem>,
    ) {
        if (response != null) {
            if (!response.retryable) return
            // the call can log out (a revoked token), and nothing is queued for a disconnected calendar
            if (!calendar.isLoggedIn().first()) return
        }
        items.forEach { nsDao.insertNetworkSyncItem(it) }
    }

    private fun item(
        loc: NetworkSyncItem.SyncData,
        action: NetworkSyncItem.SyncAction,
        taskId: Long,
        metaId: Long? = null,
        completionId: Long? = null,
        forTime: Long? = null,
    ) = NetworkSyncItem(
        time = now(),
        location = loc,
        action = action,
        taskId = taskId,
        metaId = metaId,
        completionId = completionId,
        forTime = forTime,
    )

    suspend fun createTask(task: Task) {
        val taskId = task.taskInfo.taskId
        push(
            taskId,
            queued = { loc -> listOf(item(loc, NetworkSyncItem.SyncAction.CREATE_TASK, taskId)) },
            send = { it.createTask(task) }
        )
    }

    suspend fun deleteTask(task: Task) {
        val taskId = task.taskInfo.taskId
        // nothing else of a deleted task needs to be sent
        nsDao.deleteTask(taskId)

        push(
            taskId,
            // one per meta, as the task is gone by the time these run
            queued = { loc ->
                task.meta.map { item(loc, NetworkSyncItem.SyncAction.DELETE_TASK, taskId, metaId = it.metaId) }
            },
            send = { it.deleteTask(task) }
        )
    }

    suspend fun addCompletion(task: Task, completion: TaskCompletion) {
        val taskId = task.taskInfo.taskId
        // an uncheck of this occurrence that never got sent is now pointless
        nsDao.deleteUnchecked(taskId, completion.metaId, completion.forTime)

        push(
            taskId,
            queued = { loc ->
                listOf(
                    item(
                        loc,
                        NetworkSyncItem.SyncAction.CHECK,
                        taskId,
                        metaId = completion.metaId,
                        completionId = completion.completionId,
                        forTime = completion.forTime
                    )
                )
            },
            send = { it.addCompletion(task, completion) }
        )
    }

    suspend fun removeCompletion(task: Task, completion: TaskCompletion) {
        val taskId = task.taskInfo.taskId
        // a check of this occurrence that never got sent is now pointless
        nsDao.deleteChecked(taskId, completion.metaId, completion.forTime)

        push(
            taskId,
            queued = { loc ->
                listOf(
                    item(
                        loc,
                        NetworkSyncItem.SyncAction.UNCHECK,
                        taskId,
                        metaId = completion.metaId,
                        forTime = completion.forTime
                    )
                )
            },
            send = { it.removeCompletion(task, completion) }
        )
    }

    suspend fun updateTask(task: Task) {
        val taskId = task.taskInfo.taskId
        push(
            taskId,
            queued = { loc -> listOf(item(loc, NetworkSyncItem.SyncAction.UPDATE_TASK, taskId)) },
            send = { it.updateTask(task) }
        )
    }
}
