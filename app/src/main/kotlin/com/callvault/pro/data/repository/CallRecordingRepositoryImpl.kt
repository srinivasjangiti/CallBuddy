package com.callvault.pro.data.repository

import com.callvault.pro.database.CallRecordingDao
import com.callvault.pro.database.toDomain
import com.callvault.pro.database.toEntity
import com.callvault.pro.domain.model.CallRecording
import com.callvault.pro.domain.repository.CallRecordingRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CallRecordingRepositoryImpl @Inject constructor(
    private val dao: CallRecordingDao
) : CallRecordingRepository {

    override fun observeAll(): Flow<List<CallRecording>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getById(id: Long): CallRecording? = dao.getById(id)?.toDomain()

    override suspend fun save(recording: CallRecording): Long = dao.insert(recording.toEntity())

    override suspend fun update(recording: CallRecording) = dao.update(recording.toEntity())

    override suspend fun delete(recording: CallRecording) = dao.delete(recording.toEntity())

    override suspend fun deleteAll(recordings: List<CallRecording>) =
        dao.deleteByIds(recordings.map { it.id })
}
