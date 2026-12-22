package ap.panini.procrastaint.data.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    foreignKeys = [
        ForeignKey(
            entity = TaskInfo::class,
            childColumns = ["taskId"],
            parentColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TaskMeta::class,
            childColumns = ["metaId"],
            parentColumns = ["metaId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["taskId"]),
        // join + completion window used by TaskDao.getTasks
        Index(value = ["metaId", "forTime"])
    ]
)
data class TaskCompletion(
    val completionTime: Long,

    val forTime: Long,

    val taskId: Long = 0,

    val metaId: Long = 0,

    @PrimaryKey(autoGenerate = true)
    val completionId: Long = 0,
)
