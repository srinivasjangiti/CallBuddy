package com.callvault.pro.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Persisted capability probe results, one row per probe run. */
@Entity(tableName = "validation_results")
data class ValidationResultEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val timestampMs: Long,
    val manufacturer: String,
    val brand: String,
    val model: String,
    val romIdentifier: String?,
    val probeResultsJson: String,      // JSON array of CapabilityTestResult
    val selectedEngineId: String?,
    val confidenceScore: Float
)
