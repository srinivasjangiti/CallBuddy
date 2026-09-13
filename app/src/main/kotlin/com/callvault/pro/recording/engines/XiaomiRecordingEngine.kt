package com.callvault.pro.recording.engines

import android.media.MediaRecorder
import com.callvault.pro.domain.model.EngineDescriptor
import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.recording.RecordingEngine
import java.io.File

/**
 * Xiaomi/Redmi/POCO MIUI recording engine (target: Redmi Note 12 Pro 5G, MIUI 13/14 Android 12/13).
 *
 * MIUI behavior is version/region-dependent:
 * - MIUI 13+ with MIUI Optimization ON: VOICE_CALL and VOICE_COMMUNICATION are silenced for
 *   third-party apps. VOICE_RECOGNITION is not, but may be routed through near-end mic only
 *   depending on dialer app version.
 * - MIUI 13+ with MIUI Optimization OFF (Developer Options): VOICE_COMMUNICATION typically passes
 *   through with real duplex audio, making it the highest-confidence path.
 * - MIUI 14 on some Redmi Note 12 Pro 5G builds: the system call recorder is exclusive; attempting
 *   a parallel AudioRecord fails with RECORDSTATE_STOPPED silently.
 *
 * Strategy: expose an ordered candidate list, let RecordingStrategyManager's live probe select
 * the first candidate that actually produces non-silent audio on this specific device build.
 *
 * Confidence: 0.72 when VOICE_COMMUNICATION works; 0.55 for VOICE_RECOGNITION fallback;
 * 0.30 for MIC-only (speakerphone only). These are empirical estimates, not SDK guarantees.
 */
class XiaomiRecordingEngine private constructor(
    private val delegate: AudioRecordPipelineEngine
) : RecordingEngine {

    override val sourceId: RecordingSource = delegate.sourceId
    override val displayName: String = delegate.displayName
    override val capturesBothLegs: Boolean = delegate.capturesBothLegs

    override fun isPotentiallyAvailable(): Boolean = delegate.isPotentiallyAvailable()
    override fun descriptor(): EngineDescriptor = delegate.descriptor()
    override suspend fun start(outputFile: File): Boolean = delegate.start(outputFile)
    override suspend fun stop(): Long? = delegate.stop()
    override fun abort() = delegate.abort()

    /** Expose the underlying pipeline for health monitoring. */
    fun pipeline(): AudioRecordPipelineEngine = delegate

    companion object {
        /** Ordered from highest expected confidence to lowest on MIUI 13/14. */
        fun candidates(): List<XiaomiRecordingEngine> = listOf(
            XiaomiRecordingEngine(
                AudioRecordPipelineEngine(
                    sourceId = RecordingSource.AUDIO_RECORD_VOICE_COMMUNICATION,
                    androidAudioSource = MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    displayName = "Xiaomi MIUI — VOICE_COMMUNICATION (MIUI Optimization off required)",
                    sampleRate = 16_000,
                    capturesBothLegs = true,
                    engineDescriptor = EngineDescriptor(
                        engineId = "xiaomi_voice_communication",
                        displayName = "Xiaomi MIUI — VOICE_COMMUNICATION",
                        manufacturer = "Xiaomi/Redmi/POCO",
                        supportedSources = listOf(RecordingSource.AUDIO_RECORD_VOICE_COMMUNICATION),
                        confidenceScore = 0.72f,
                        expectedLimitations = "Requires MIUI Optimization disabled in Developer Options",
                        knownFirmwareRestrictions = "MIUI 13/14: silenced when MIUI Optimization ON",
                        capturesBothLegs = true
                    )
                )
            ),
            XiaomiRecordingEngine(
                AudioRecordPipelineEngine(
                    sourceId = RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION,
                    androidAudioSource = MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    displayName = "Xiaomi MIUI — VOICE_RECOGNITION (broader compatibility)",
                    sampleRate = 16_000,
                    capturesBothLegs = true,
                    engineDescriptor = EngineDescriptor(
                        engineId = "xiaomi_voice_recognition",
                        displayName = "Xiaomi MIUI — VOICE_RECOGNITION",
                        manufacturer = "Xiaomi/Redmi/POCO",
                        supportedSources = listOf(RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION),
                        confidenceScore = 0.55f,
                        expectedLimitations = "May capture only near-end audio on some MIUI builds",
                        knownFirmwareRestrictions = "Some Redmi Note 12 Pro 5G builds route this to mic only",
                        capturesBothLegs = true
                    )
                )
            )
        )
    }
}
