package com.callvault.pro.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface EngineStatsDao {

    @Query("SELECT * FROM engine_stats WHERE engineId = :engineId")
    suspend fun get(engineId: String): EngineStatsEntity?

    @Query("SELECT * FROM engine_stats")
    suspend fun getAll(): List<EngineStatsEntity>

    @Query("SELECT * FROM engine_stats")
    fun observeAll(): Flow<List<EngineStatsEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: EngineStatsEntity)

    @Query("DELETE FROM engine_stats")
    suspend fun resetAll()

    @Query("DELETE FROM engine_stats WHERE engineId = :engineId")
    suspend fun reset(engineId: String)
}
