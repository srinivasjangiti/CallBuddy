package com.callvault.pro.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Persisted result of the post-recording deep validation pass. One row per recording. */
@Entity(tableName = "recording_validations")
data class RecordingValidationEntity(
    @PrimaryKey
    val recordingId: Long,
    val fileExists: Boolean,
    val durationValid: Boolean,
    val fileSizeValid: Boolean,
    val samplesPresent: Boolean,
    val estimatedBitrateBps: Long,
    val bitrateValid: Boolean,
    val rmsAboveThreshold: Boolean,
    val silencePercentage: Double,
    val micOnlyLikelihood: Float,
    val duplexLikelihood: Float,
    val status: String,
    val notes: String,
    val validatedAtMs: Long
)
