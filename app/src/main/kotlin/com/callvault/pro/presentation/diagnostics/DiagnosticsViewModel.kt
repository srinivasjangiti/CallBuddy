package com.callvault.pro.presentation.diagnostics

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.callvault.pro.database.EngineStatsEntity
import com.callvault.pro.database.RecordingValidationDao
import com.callvault.pro.database.RecordingValidationEntity
import com.callvault.pro.domain.model.CapabilityTestResult
import com.callvault.pro.domain.model.EngineDescriptor
import com.callvault.pro.domain.model.VendorProfile
import com.callvault.pro.recording.capability.DeviceCapabilityDetector
import com.callvault.pro.recording.capability.OemKnowledgeBase
import com.callvault.pro.recording.capability.VendorDetector
import com.callvault.pro.recording.strategy.EngineConfidenceCalculator
import com.callvault.pro.recording.strategy.RecordingStrategyManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One row in the "Learned Engine Performance" section — descriptor + its runtime stats + blended confidence. */
data class EngineLearningRow(
    val descriptor: EngineDescriptor,
    val stats: EngineStatsEntity?,
    val adaptiveConfidence: Float
)

data class DiagnosticsUiState(
    val vendor: VendorProfile? = null,
    val permissionStatus: Map<String, Boolean> = emptyMap(),
    val capabilityResults: List<CapabilityTestResult> = emptyList(),
    val rankedDescriptors: List<EngineDescriptor> = emptyList(),
    val isProbing: Boolean = false,
    val selectedEngineId: String? = null,
    val selectedEngineConfidence: Float = 0f,
    val audioSourcesSummary: String = "",
    val oemRecommendation: String = "",
    val learningRows: List<EngineLearningRow> = emptyList(),
    val latestValidation: RecordingValidationEntity? = null
)

@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val capabilityDetector: DeviceCapabilityDetector,
    private val strategyManager: RecordingStrategyManager,
    private val recordingValidationDao: RecordingValidationDao
) : ViewModel() {

    private val _uiState = MutableStateFlow(DiagnosticsUiState())
    val uiState: StateFlow<DiagnosticsUiState> = _uiState

    private val trackedPermissions = listOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_CONTACTS
    )

    init { refreshStaticInfo() }

    fun refreshStaticInfo() {
        val vendor = VendorDetector.detect()
        val perms = trackedPermissions.associateWith {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        val audioSources = buildAudioSourcesSummary()
        val oemProfile = OemKnowledgeBase.profileFor(vendor)
        _uiState.value = _uiState.value.copy(
            vendor = vendor,
            permissionStatus = perms,
            audioSourcesSummary = audioSources,
            oemRecommendation = "${oemProfile.displayName}: ${oemProfile.expectedLimitations}"
        )
        viewModelScope.launch { refreshLearningAndValidation() }
    }

    fun runFullCapabilityProbe() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isProbing = true)
            try {
                val results = capabilityDetector.runFullProbe()
                val descriptors = strategyManager.buildRankedChain(forceRevalidate = true)
                    .map { it.descriptor() }
                val best = descriptors.firstOrNull()
                val bestConfidence = best?.let { desc ->
                    val stats = strategyManager.engineConfidenceReport()
                        .firstOrNull { it.first.engineId == desc.engineId }?.second
                    EngineConfidenceCalculator.adaptiveConfidence(desc, stats)
                } ?: 0f
                _uiState.value = _uiState.value.copy(
                    capabilityResults = results,
                    rankedDescriptors = descriptors,
                    selectedEngineId = best?.engineId,
                    selectedEngineConfidence = bestConfidence,
                    isProbing = false
                )
                refreshLearningAndValidation()
            } catch (t: Throwable) {
                _uiState.value = _uiState.value.copy(isProbing = false)
            }
        }
    }

    /** Reset all self-learned runtime stats (e.g. after a ROM update changes device behavior). */
    fun resetLearning() {
        viewModelScope.launch {
            strategyManager.resetLearning()
            refreshLearningAndValidation()
        }
    }

    private suspend fun refreshLearningAndValidation() {
        val report = strategyManager.engineConfidenceReport()
        val rows = report.map { (descriptor, stats) ->
            EngineLearningRow(
                descriptor = descriptor,
                stats = stats,
                adaptiveConfidence = EngineConfidenceCalculator.adaptiveConfidence(descriptor, stats)
            )
        }.sortedByDescending { it.adaptiveConfidence }
        val latest = runCatching { recordingValidationDao.getLatest() }.getOrNull()
        _uiState.value = _uiState.value.copy(learningRows = rows, latestValidation = latest)
    }

    fun deviceModel(): String = Build.MODEL
    fun androidVersion(): String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"

    private fun buildAudioSourcesSummary(): String {
        val sources = mutableListOf<String>()
        sources.add("MIC — always available")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            sources.add("VOICE_CALL — availability depends on OEM audio policy")
            sources.add("VOICE_COMMUNICATION — availability depends on OEM audio policy")
            sources.add("VOICE_RECOGNITION — typically available (assistant routing path)")
        }
        return sources.joinToString("\n• ", prefix = "• ")
    }
}
