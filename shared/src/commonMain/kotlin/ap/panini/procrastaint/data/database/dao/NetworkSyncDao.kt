package ap.panini.procrastaint.data.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import ap.panini.procrastaint.data.entities.NetworkSyncItem
import kotlinx.coroutines.flow.Flow

@Dao
interface NetworkSyncDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE) // as you want the first event
    suspend fun insertNetworkSyncItem(item: NetworkSyncItem): Long

    @Delete
    suspend fun deleteSyncItem(item: NetworkSyncItem)

    @Update
    suspend fun updateSyncItem(item: NetworkSyncItem)

    /**
     * Drops a queued check of one occurrence, as it was unchecked again before it reached the calendar.
     */
    @Query(
        """
        DELETE FROM networkSyncItem
        WHERE taskId = :taskId
        AND metaId = :metaId
        AND forTime = :forTime
        AND `action` = 'CHECK'
    """
    )
    suspend fun deleteChecked(taskId: Long, metaId: Long, forTime: Long)

    /**
     * Drops a queued uncheck of one occurrence, as it was checked again before it reached the calendar.
     */
    @Query(
        """
        DELETE FROM networkSyncItem
        WHERE taskId = :taskId
        AND metaId = :metaId
        AND forTime = :forTime
        AND `action` = 'UNCHECK'
    """
    )
    suspend fun deleteUnchecked(taskId: Long, metaId: Long, forTime: Long)

    @Query(
        """
            DELETE FROM networkSyncItem
            WHERE taskId = :taskId
        """
    )
    suspend fun deleteTask(taskId: Long)

    /**
     * @param location a [NetworkSyncItem.SyncData] name
     */
    @Query(
        """
            DELETE FROM networkSyncItem
            WHERE location = :location
        """
    )
    suspend fun deleteByLocation(location: String)

    /**
     * How many items of a task are still waiting for one calendar.
     *
     * @param location a [NetworkSyncItem.SyncData] name
     */
    @Query(
        """
            SELECT COUNT(*) FROM networkSyncItem
            WHERE taskId = :taskId
            AND location = :location
        """
    )
    suspend fun countForTask(taskId: Long, location: String): Int

    @Query(
        """
            SELECT * FROM
            networkSyncItem
            ORDER BY time, id
        """
    )
    fun getSyncItems(): Flow<List<NetworkSyncItem>>
}
