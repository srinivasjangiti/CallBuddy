package com.callvault.pro.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CallRecordingDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CallRecordingEntity): Long

    @Update
    suspend fun update(entity: CallRecordingEntity)

    @Delete
    suspend fun delete(entity: CallRecordingEntity)

    @Query("DELETE FROM call_recordings WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("SELECT * FROM call_recordings ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<CallRecordingEntity>>

    @Query("SELECT * FROM call_recordings WHERE id = :id")
    suspend fun getById(id: Long): CallRecordingEntity?

    @Query("""
        SELECT * FROM call_recordings
        WHERE (:query = '' OR contactName LIKE '%' || :query || '%' OR phoneNumber LIKE '%' || :query || '%')
        AND (:callType = '' OR callType = :callType)
        ORDER BY
        CASE :sortBy
            WHEN 'DATE_ASC' THEN timestamp
            WHEN 'DURATION_DESC' THEN -duration
            WHEN 'DURATION_ASC' THEN duration
            WHEN 'SIZE_DESC' THEN -fileSize
            ELSE -timestamp
        END
    """)
    fun search(query: String, callType: String, sortBy: String): Flow<List<CallRecordingEntity>>

    @Query("SELECT * FROM call_recordings WHERE filePath = :path LIMIT 1")
    suspend fun findByFilePath(path: String): CallRecordingEntity?

    @Query("SELECT COUNT(*) FROM call_recordings")
    fun observeCount(): Flow<Int>

    @Query("SELECT SUM(fileSize) FROM call_recordings")
    fun observeTotalStorageBytes(): Flow<Long?>

    @Query("SELECT * FROM call_recordings WHERE recordingSuccessful = 0 AND timestamp < :cutoffMs")
    suspend fun findFailedBefore(cutoffMs: Long): List<CallRecordingEntity>

    @Query("UPDATE call_recordings SET quality = :quality, qualityReason = :reason, peakRms = :peakRms, averageRms = :avgRms, fileSize = :fileSize, duration = :duration, recordingSuccessful = :success WHERE id = :id")
    suspend fun updateHealth(id: Long, quality: String, reason: String, peakRms: Double, avgRms: Double, fileSize: Long, duration: Long, success: Boolean)
}
