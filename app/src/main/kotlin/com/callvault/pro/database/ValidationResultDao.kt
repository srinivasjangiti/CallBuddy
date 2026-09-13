package com.callvault.pro.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ValidationResultDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ValidationResultEntity): Long

    @Query("SELECT * FROM validation_results ORDER BY timestampMs DESC LIMIT 1")
    suspend fun getLatest(): ValidationResultEntity?

    @Query("SELECT * FROM validation_results ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<ValidationResultEntity>>

    @Query("DELETE FROM validation_results WHERE timestampMs < :cutoffMs")
    suspend fun deleteOlderThan(cutoffMs: Long)
}
