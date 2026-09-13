package com.callvault.pro.domain.repository

import com.callvault.pro.domain.model.RecordingSettings
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    fun observeSettings(): Flow<RecordingSettings>
    suspend fun updateSettings(transform: (RecordingSettings) -> RecordingSettings)
}
