package com.callvault.pro.domain.repository

import com.callvault.pro.domain.model.CallRecording
import kotlinx.coroutines.flow.Flow

interface CallRecordingRepository {
    fun observeAll(): Flow<List<CallRecording>>
    suspend fun getById(id: Long): CallRecording?
    suspend fun save(recording: CallRecording): Long
    suspend fun update(recording: CallRecording)
    suspend fun delete(recording: CallRecording)
    suspend fun deleteAll(recordings: List<CallRecording>)
}
