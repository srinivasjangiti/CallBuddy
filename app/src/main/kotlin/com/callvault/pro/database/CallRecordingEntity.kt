package com.callvault.pro.database

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.callvault.pro.domain.model.CallDirection
import com.callvault.pro.domain.model.CallRecording
import com.callvault.pro.domain.model.RecordingQuality

@Entity(tableName = "call_recordings")
data class CallRecordingEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val contactName: String?,
    val phoneNumber: String,
    val callType: String,
    val timestamp: Long,
    val duration: Long,
    val filePath: String,
    val fileSize: Long,
    val recordingSuccessful: Boolean,
    val contactPhotoUri: String? = null,
    val engineUsed: String? = null,
    val isStereo: Boolean = false,
    val quality: String = RecordingQuality.FAILED.name,
    val qualityReason: String = "",
    val peakRms: Double = 0.0,
    val averageRms: Double = 0.0
)

fun CallRecordingEntity.toDomain() = CallRecording(
    id = id,
    contactName = contactName,
    phoneNumber = phoneNumber,
    callType = runCatching { CallDirection.valueOf(callType) }.getOrDefault(CallDirection.UNKNOWN),
    timestamp = timestamp,
    duration = duration,
    filePath = filePath,
    fileSize = fileSize,
    recordingSuccessful = recordingSuccessful,
    contactPhotoUri = contactPhotoUri,
    engineUsed = engineUsed,
    isStereo = isStereo,
    quality = runCatching { RecordingQuality.valueOf(quality) }.getOrDefault(RecordingQuality.FAILED),
    qualityReason = qualityReason,
    peakRms = peakRms,
    averageRms = averageRms
)

fun CallRecording.toEntity() = CallRecordingEntity(
    id = id,
    contactName = contactName,
    phoneNumber = phoneNumber,
    callType = callType.name,
    timestamp = timestamp,
    duration = duration,
    filePath = filePath,
    fileSize = fileSize,
    recordingSuccessful = recordingSuccessful,
    contactPhotoUri = contactPhotoUri,
    engineUsed = engineUsed,
    isStereo = isStereo,
    quality = quality.name,
    qualityReason = qualityReason,
    peakRms = peakRms,
    averageRms = averageRms
)
