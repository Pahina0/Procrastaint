package ap.panini.procrastaint.data.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import ap.panini.procrastaint.data.entities.Task
import ap.panini.procrastaint.data.entities.TaskCompletion
import ap.panini.procrastaint.data.entities.TaskInfo
import ap.panini.procrastaint.data.entities.TaskMeta
import ap.panini.procrastaint.data.entities.TaskSingle
import ap.panini.procrastaint.data.entities.TaskTag
import ap.panini.procrastaint.data.entities.TaskTagCrossRef
import ap.panini.procrastaint.util.Date
import kotlinx.coroutines.flow.Flow

@Suppress("TooManyFunctions")
@Dao
interface TaskDao {
    @Insert
    suspend fun insertTag(taskTag: TaskTag): Long

    @Update
    suspend fun updateTag(taskTag: TaskTag)

    @Update
    suspend fun updateTaskInfo(taskInfo: TaskInfo)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTagCrossRef(taskTagCrossRef: TaskTagCrossRef): Long

    @Insert
    suspend fun insertTaskInfo(taskInfo: TaskInfo): Long

    @Insert
    suspend fun insertTaskMeta(taskMeta: TaskMeta): Long

    @Update
    suspend fun updateTaskMeta(taskMeta: TaskMeta)

    @Insert
    suspend fun insertTaskCompletion(taskCompletion: TaskCompletion): Long

    @Delete
    suspend fun deleteTaskCompletion(taskCompletion: TaskCompletion)

    @Delete
    suspend fun deleteTask(task: TaskInfo)

    @Delete
    suspend fun deleteTag(tag: TaskTag)

    @Transaction
    @Query("""SELECT * FROM TaskTagCrossRef WHERE tagId = :tagId""")
    suspend fun getTaskTagCrossRef(tagId: Long): List<TaskTagCrossRef>

    @Transaction
    @Query("""DELETE FROM TaskTagCrossRef WHERE taskId = :taskId""")
    suspend fun deleteTagsCrossRef(taskId: Long)

    @Transaction
    @Query("""SELECT * FROM TaskTagCrossRef""")
    fun getTagCrossRefs(): Flow<List<TaskTagCrossRef>>

    @Transaction
    @Query("""SELECT * FROM TaskTag""")
    fun getTags(): Flow<List<TaskTag>>

    @Transaction
    @Query("""SELECT * FROM TaskTag WHERE title LIKE :title || '%'""")
    suspend fun getTagsStarting(title: String): List<TaskTag>

    @Transaction
    @Query("""SELECT * FROM TaskTag WHERE title = :title""")
    suspend fun getTagOrNull(title: String): TaskTag?

    @Transaction
    @Query("""SELECT * FROM TaskTag WHERE tagId = :id""")
    suspend fun getTag(id: Long): TaskTag

    @Transaction
    @Query("""SELECT * FROM TaskInfo WHERE taskId = :id""")
    suspend fun getTask(id: Long): Task

    @Transaction
    @Query("""SELECT * FROM TaskInfo WHERE taskId = :id""")
    suspend fun getTaskOrNull(id: Long): Task?

    @Query("""SELECT * FROM TaskCompletion WHERE completionId = :id""")
    suspend fun getCompletion(id: Long): TaskCompletion

    @Query("""SELECT taskId FROM TaskInfo""")
    suspend fun getAllTaskIds(): List<Long>

    /**
     * Inserts a task with its tags and metas in a single transaction so observers only re-query once.
     * Tags must already be validated (see [ap.panini.procrastaint.data.repositories.TaskRepository.upsertTaskTag]).
     *
     * @return the id of the inserted task
     */
    @Transaction
    suspend fun insertFullTask(task: Task): Long {
        val taskInfo = task.taskInfo.let { if (it.createdAt == 0L) it.copy(createdAt = Date.getTime()) else it }
        val id = insertTaskInfo(taskInfo)

        task.tags.forEach { tag ->
            val tagId = if (tag.tagId != 0L) {
                updateTag(tag)
                tag.tagId
            } else {
                insertTag(tag)
            }
            insertTagCrossRef(TaskTagCrossRef(id, tagId))
        }

        task.meta.forEach {
            insertTaskMeta(it.copy(taskId = id))
        }

        return id
    }

    @Transaction
    suspend fun deleteFullTask(taskInfo: TaskInfo) {
        deleteTask(taskInfo)
        deleteTagsCrossRef(taskInfo.taskId)
    }

    /**
     * Deletes [oldTask] and inserts [newTask] atomically, so observers never see the task missing.
     *
     * @return the id of the inserted task
     */
    @Transaction
    suspend fun replaceFullTask(oldTask: TaskInfo, newTask: Task): Long {
        deleteFullTask(oldTask)
        // the task is the same one to the user, so it keeps when it was created
        return insertFullTask(newTask.copy(taskInfo = newTask.taskInfo.copy(createdAt = oldTask.createdAt)))
    }

    /**
     * Flattened task rows used by [ap.panini.procrastaint.data.repositories.TaskRepository.getTasks].
     *
     * Completions of repeating tasks are only joined when they fall inside [from, to]; the repetitions
     * generated from a row never leave that window, so older completions are never needed.
     * Non-repeating tasks keep all completions (tasks without a time are completed with forTime = 0).
     */
    @Query(
        """
        SELECT ti.taskId,
            tm.metaId,
            tc.completionId,
            ti.title,
            ti.description,
            tc.completionTime AS completed,
            tm.startTime,
            tm.endTime,
            tm.repeatTag,
            tm.repeatOften,
            COALESCE(tc.forTime, - 1) AS currentEventTime
        FROM TaskInfo ti
        LEFT JOIN TaskMeta tm
            ON ti.taskId = tm.taskId
        LEFT JOIN TaskCompletion tc
            ON tm.metaId = tc.metaId
                AND ti.taskId = tc.taskId
                AND (
                    tm.repeatTag IS NULL
                    OR tm.repeatOften IS NULL
                    OR (tc.forTime >= :from AND (:to IS NULL OR tc.forTime <= :to))
                )
        WHERE (
                (
                    tm.startTime IS NOT NULL
                    AND tm.startTime >= :from
                    AND (:to IS NULL OR tm.startTime <= :to)
                )
                OR (
                    tm.repeatTag IS NOT NULL
                    AND tm.repeatOften IS NOT NULL
                    AND (tm.endTime IS NULL OR tm.endTime >= :from)
                    AND (:to IS NULL OR tm.startTime IS NULL OR tm.startTime <= :to)
                )
                OR (
                    :includeNoTimeTasks
                    AND tm.startTime IS NULL
                )
            )
            AND (:taskId IS NULL OR ti.taskId = :taskId)
            AND (
                :tagId IS NULL
                OR EXISTS (
                    SELECT 1 FROM TaskTagCrossRef ttcr
                    WHERE ttcr.taskId = ti.taskId AND ttcr.tagId = :tagId
                )
            )
        ORDER BY tm.startTime, tm.metaId
    """
    )
    fun getTasks(
        from: Long,
        to: Long? = null,
        taskId: Long? = null,
        tagId: Long? = null,
        includeNoTimeTasks: Boolean = false
    ): Flow<List<TaskSingle>>

    /**
     * Same rows as [getTasks] with from = 0 and to = [before], except completed non-repeating tasks are
     * filtered out in SQL since they can never be overdue.
     */
    @Query(
        """
        SELECT ti.taskId,
            tm.metaId,
            tc.completionId,
            ti.title,
            ti.description,
            tc.completionTime AS completed,
            tm.startTime,
            tm.endTime,
            tm.repeatTag,
            tm.repeatOften,
            COALESCE(tc.forTime, - 1) AS currentEventTime
        FROM TaskInfo ti
        LEFT JOIN TaskMeta tm
            ON ti.taskId = tm.taskId
        LEFT JOIN TaskCompletion tc
            ON tm.metaId = tc.metaId
                AND ti.taskId = tc.taskId
                AND (
                    tm.repeatTag IS NULL
                    OR tm.repeatOften IS NULL
                    OR (tc.forTime >= 0 AND tc.forTime <= :before)
                )
        WHERE (
                (
                    tm.startTime IS NOT NULL
                    AND tm.startTime >= 0
                    AND tm.startTime <= :before
                    AND (tm.repeatTag IS NULL OR tm.repeatOften IS NULL)
                    AND tc.completionId IS NULL
                )
                OR (
                    tm.repeatTag IS NOT NULL
                    AND tm.repeatOften IS NOT NULL
                    AND (tm.endTime IS NULL OR tm.endTime >= 0)
                    AND (tm.startTime IS NULL OR tm.startTime <= :before)
                )
            )
        ORDER BY tm.startTime, tm.metaId
    """
    )
    fun getOverdueTasks(before: Long): Flow<List<TaskSingle>>
}
