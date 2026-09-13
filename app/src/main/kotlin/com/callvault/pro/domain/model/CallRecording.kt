package com.callvault.pro.domain.model

/**
 * Domain model for a single recorded call entry.
 * Free of Room annotations — all persistence details live in database/.
 */
data class CallRecording(
    val id: Long = 0L,
    val contactName: String?,
    val phoneNumber: String,
    val callType: CallDirection,
    val timestamp: Long,
    val duration: Long,
    val filePath: String,
    val fileSize: Long,
    val recordingSuccessful: Boolean,
    val contactPhotoUri: String? = null,
    val engineUsed: String? = null,
    val isStereo: Boolean = false,
    val quality: RecordingQuality = RecordingQuality.FAILED,
    val qualityReason: String = "",
    val peakRms: Double = 0.0,
    val averageRms: Double = 0.0
)
