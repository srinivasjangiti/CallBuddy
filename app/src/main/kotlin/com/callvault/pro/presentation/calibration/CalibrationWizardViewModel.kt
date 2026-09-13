package com.callvault.pro.presentation.calibration

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.callvault.pro.database.EngineStatsEntity
import com.callvault.pro.domain.model.RecordingSettings
import com.callvault.pro.domain.repository.SettingsRepository
import com.callvault.pro.recording.strategy.RecordingStrategyManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class CalibrationPhase { INTRO, RUNNING, COMPLETE }

data class CalibrationEngineProgress(
    val engineId: String,
    val displayName: String,
    val outcome: String?  // null while still pending, else the last recorded RecordingQuality name
)

data class CalibrationUiState(
    val phase: CalibrationPhase = CalibrationPhase.INTRO,
    val engines: List<CalibrationEngineProgress> = emptyList(),
    val totalEngines: Int = 0,
    val remainingCount: Int = 0,
    val currentEngineName: String? = null,
    val resultEngineId: String? = null,
    val resultConfidencePct: Int = 0
)

/**
 * Drives the "Automatic Test Call Wizard" called for in the production review.
 *
 * Flow: person taps Start → we build the candidate queue for this device and write it to settings
 * → person places one short real call per remaining queue entry, in any order they like, just
 * answering normally → CallRecordingForegroundService notices calibrationActive + a non-empty
 * queue and forces exactly the next queued engine for that one call → after the call, the service
 * pops the queue and records the real outcome into EngineStatsDao → this ViewModel observes
 * settings + stats reactively and updates progress automatically, with no polling needed → once
 * the queue empties, the service already picked the best-performing engine as the permanent
 * override, and this screen just reflects that result.
 */
@HiltViewModel
class CalibrationWizardViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val strategyManager: RecordingStrategyManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(CalibrationUiState())
    val uiState: StateFlow<CalibrationUiState> = _uiState

    init {
        viewModelScope.launch {
            settingsRepository.observeSettings().collectLatest { settings ->
                onSettingsChanged(settings)
            }
        }
    }

    private suspend fun onSettingsChanged(settings: RecordingSettings) {
        if (!settings.calibrationActive && settings.calibrationTotalEngines == 0) {
            // Never started, or already reset — show intro
            if (_uiState.value.phase != CalibrationPhase.RUNNING) {
                _uiState.value = _uiState.value.copy(phase = CalibrationPhase.INTRO)
            }
            return
        }

        val report = strategyManager.engineConfidenceReport().associateBy { it.first.engineId }
        val total = settings.calibrationTotalEngines
        val remaining = settings.calibrationQueue

        // Reconstruct the original test order from the strategy manager's queue builder so we can
        // show already-completed engines even though they're no longer in `remaining`.
        val fullOrder = strategyManager.buildCalibrationQueue()
        val engines = fullOrder.map { id ->
            val descName = report[id]?.first?.displayName ?: id
            val stats: EngineStatsEntity? = report[id]?.second
            val pending = id in remaining
            CalibrationEngineProgress(
                engineId = id,
                displayName = descName,
                outcome = if (pending) null else (stats?.lastOutcome ?: "PENDING")
            )
        }

        val phase = when {
            settings.calibrationActive -> CalibrationPhase.RUNNING
            total > 0 -> CalibrationPhase.COMPLETE
            else -> CalibrationPhase.INTRO
        }

        val resultId = if (phase == CalibrationPhase.COMPLETE) settings.preferredEngineOverride else null
        val resultConfidence = resultId?.let { id ->
            report[id]?.let { (desc, stats) ->
                (com.callvault.pro.recording.strategy.EngineConfidenceCalculator.adaptiveConfidence(desc, stats) * 100).toInt()
            }
        } ?: 0

        _uiState.value = CalibrationUiState(
            phase = phase,
            engines = engines,
            totalEngines = total,
            remainingCount = remaining.size,
            currentEngineName = remaining.firstOrNull()?.let { id -> report[id]?.first?.displayName ?: id },
            resultEngineId = resultId,
            resultConfidencePct = resultConfidence
        )
    }

    fun startCalibration() {
        viewModelScope.launch {
            val queue = strategyManager.buildCalibrationQueue()
            settingsRepository.updateSettings {
                it.copy(
                    calibrationActive = true,
                    calibrationQueue = queue,
                    calibrationTotalEngines = queue.size
                )
            }
        }
    }

    fun cancelCalibration() {
        viewModelScope.launch {
            settingsRepository.updateSettings {
                it.copy(calibrationActive = false, calibrationQueue = emptyList(), calibrationTotalEngines = 0)
            }
        }
    }

    fun restartCalibration() {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(calibrationTotalEngines = 0) }
            startCalibration()
        }
    }
}
