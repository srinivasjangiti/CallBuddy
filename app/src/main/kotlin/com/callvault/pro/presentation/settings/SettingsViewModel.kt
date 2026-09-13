package com.callvault.pro.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.callvault.pro.domain.model.AppThemeMode
import com.callvault.pro.domain.model.AudioFormat
import com.callvault.pro.domain.model.RecordingFilterMode
import com.callvault.pro.domain.model.RecordingSettings
import com.callvault.pro.domain.model.StorageLocation
import com.callvault.pro.domain.repository.SettingsRepository
import com.callvault.pro.recording.strategy.RecordingStrategyManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val strategyManager: RecordingStrategyManager
) : ViewModel() {

    val settings: StateFlow<RecordingSettings> = settingsRepository.observeSettings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecordingSettings())

    fun setAutoRecord(enabled: Boolean) = update { it.copy(autoRecordEnabled = enabled) }
    fun setFilterMode(mode: RecordingFilterMode) = update { it.copy(filterMode = mode) }
    fun setAudioFormat(format: AudioFormat) = update { it.copy(audioFormat = format) }
    fun setStorageLocation(loc: StorageLocation) = update { it.copy(storageLocation = loc) }
    fun setSafUri(uri: String?) = update { it.copy(safDirectoryUri = uri) }
    fun setThemeMode(mode: AppThemeMode) = update { it.copy(themeMode = mode) }
    fun setEngineOverride(id: String?) {
        update { it.copy(preferredEngineOverride = id) }
        strategyManager.invalidateCache()
    }

    private fun update(transform: (RecordingSettings) -> RecordingSettings) {
        viewModelScope.launch { settingsRepository.updateSettings(transform) }
    }
}
