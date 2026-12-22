package ap.panini.procrastaint.data.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity
data class TaskInfo(
    val title: String,
    val description: String = "",

    @ColumnInfo(defaultValue = "")
    val extractedTimePhrase: String = "",

    /**
     * When the task was first saved, in epoch millis. Tasks without a time are synced as all-day events on this day.
     * 0 means not saved yet; [ap.panini.procrastaint.data.database.dao.TaskDao.insertFullTask] fills it in.
     */
    @ColumnInfo(defaultValue = "0")
    val createdAt: Long = 0,

    @PrimaryKey(autoGenerate = true)
    var taskId: Long = 0,
) {

//    fun getTimeRangeString() =
//        startTime?.formatMilliseconds() + (
//                endTime?.let { " to ${it.formatMilliseconds()}" }
//                    ?: ""
//                )
}
