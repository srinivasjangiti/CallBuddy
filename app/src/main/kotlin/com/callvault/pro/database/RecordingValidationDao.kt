package com.callvault.pro.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RecordingValidationDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RecordingValidationEntity)

    @Query("SELECT * FROM recording_validations WHERE recordingId = :recordingId")
    suspend fun getFor(recordingId: Long): RecordingValidationEntity?

    @Query("SELECT * FROM recording_validations ORDER BY validatedAtMs DESC LIMIT 1")
    suspend fun getLatest(): RecordingValidationEntity?

    @Query("SELECT * FROM recording_validations ORDER BY validatedAtMs DESC")
    fun observeAll(): Flow<List<RecordingValidationEntity>>

    @Query("DELETE FROM recording_validations WHERE recordingId = :recordingId")
    suspend fun delete(recordingId: Long)

    @Query("DELETE FROM recording_validations WHERE validatedAtMs < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long)
}
