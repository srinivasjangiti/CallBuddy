package com.callvault.pro.recording.capability

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.callvault.pro.domain.model.CapabilityTestResult
import com.callvault.pro.domain.model.CapabilityVerdict
import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.recording.engines.AudioRecordPipelineEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs a multi-stage probe across all candidate audio sources before any recording engine is
 * trusted for live call recording.
 *
 * Stages per source:
 * 1. Audio source initialization test  — does AudioRecord reach STATE_INITIALIZED?
 * 2. Ambient audio capture test        — does startRecording() transition to RECORDSTATE_RECORDING?
 * 3. Silence analysis                  — are samples all zero/near-zero?
 * 4. RMS amplitude analysis            — is RMS above a meaningful threshold?
 *
 * Live call validation (whether far-end audio actually comes through) cannot be done without an
 * active call. The Diagnostics screen surfaces this limitation explicitly and offers a "test call"
 * workflow for on-device verification.
 */
@Singleton
class DeviceCapabilityDetector @Inject constructor(
    @ApplicationContext private val context: Context
) {

    data class CandidateSource(
        val source: RecordingSource,
        val androidAudioSource: Int,
        val label: String
    )

    companion object {
        // RMS must exceed this to be considered "non-silent" (not blocked by OEM policy)
        private const val AMBIENT_RMS_THRESHOLD = 30.0
        // How long to sample during the ambient test (ms)
        private const val PROBE_DURATION_MS = 500L
    }

    private val candidates = listOf(
        CandidateSource(RecordingSource.AUDIO_RECORD_VOICE_CALL,          MediaRecorder.AudioSource.VOICE_CALL,          "AudioRecord / VOICE_CALL"),
        CandidateSource(RecordingSource.AUDIO_RECORD_VOICE_COMMUNICATION, MediaRecorder.AudioSource.VOICE_COMMUNICATION, "AudioRecord / VOICE_COMMUNICATION"),
        CandidateSource(RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION,   MediaRecorder.AudioSource.VOICE_RECOGNITION,   "AudioRecord / VOICE_RECOGNITION"),
        CandidateSource(RecordingSource.AUDIO_RECORD_MIC,                 MediaRecorder.AudioSource.MIC,                 "AudioRecord / MIC (fallback)")
    )

    fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /**
     * Full idle-state probe: initialization + ambient capture + silence/RMS analysis.
     * Safe to call any time (no live call needed).
     */
    suspend fun runFullProbe(): List<CapabilityTestResult> {
        if (!hasRecordAudioPermission()) {
            return candidates.map {
                CapabilityTestResult(it.source, CapabilityVerdict.PERMISSION_DENIED, "RECORD_AUDIO permission not granted")
            }
        }

        return candidates.map { candidate -> probeCandidate(candidate) }
    }

    private suspend fun probeCandidate(candidate: CandidateSource): CapabilityTestResult {
        val engine = AudioRecordPipelineEngine(
            sourceId = candidate.source,
            androidAudioSource = candidate.androidAudioSource,
            displayName = candidate.label
        )

        // Stage 1: initialization test
        if (!engine.isPotentiallyAvailable()) {
            return CapabilityTestResult(
                candidate.source,
                CapabilityVerdict.INIT_FAILED,
                "getMinBufferSize() rejected — source not supported by this device"
            )
        }

        // Stage 2+3+4: ambient capture + silence + RMS analysis
        val rms = engine.probeRms(PROBE_DURATION_MS)
        return when {
            rms == -2.0 -> CapabilityTestResult(
                candidate.source,
                CapabilityVerdict.PERMISSION_DENIED,
                "SecurityException during AudioRecord init — OS denied access to source"
            )
            rms < -0.5 -> CapabilityTestResult(
                candidate.source,
                CapabilityVerdict.INIT_FAILED,
                "AudioRecord did not reach STATE_INITIALIZED — source not available on this ROM"
            )
            rms < AMBIENT_RMS_THRESHOLD -> CapabilityTestResult(
                candidate.source,
                CapabilityVerdict.SILENT_OUTPUT,
                "Initialized but returned near-zero samples (RMS=${String.format("%.1f", rms)}) " +
                    "— OEM audio policy is likely muting this source for third-party apps",
                rms
            )
            else -> CapabilityTestResult(
                candidate.source,
                CapabilityVerdict.WORKS,
                "Initialized and captured ambient audio successfully (RMS=${String.format("%.1f", rms)}). " +
                    "Note: far-end (caller) audio can only be confirmed during a live call.",
                rms
            )
        }
    }

    /** Returns working sources ranked by RMS — best first. Used by RecordingStrategyManager. */
    suspend fun rankedWorkingSources(): List<RecordingSource> =
        runFullProbe()
            .filter { it.verdict == CapabilityVerdict.WORKS }
            .sortedByDescending { it.measuredRmsDuringProbe ?: 0.0 }
            .map { it.source }
}
