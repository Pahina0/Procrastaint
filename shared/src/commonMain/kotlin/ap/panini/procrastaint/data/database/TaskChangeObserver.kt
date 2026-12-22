package ap.panini.procrastaint.data.database

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Emits whenever any table that affects what a task looks like is written to, no matter which
 * code path did the write (UI, sync, workers, notification actions). Emits once on collection.
 */
class TaskChangeObserver(private val database: ProcrastaintDatabase) {
    fun changes(): Flow<Unit> =
        database.invalidationTracker.createFlow(
            "TaskInfo",
            "TaskMeta",
            "TaskCompletion",
            "TaskTag",
            "TaskTagCrossRef"
        ).map { }
}
