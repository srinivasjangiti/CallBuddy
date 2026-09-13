package com.callvault.pro.recording.engines

import android.media.MediaRecorder
import com.callvault.pro.domain.model.EngineDescriptor
import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.recording.RecordingEngine
import java.io.File

/**
 * Generic Android recording engine for devices that are neither Xiaomi nor Realme.
 *
 * Tries VOICE_CALL via MediaRecorder first (works on stock AOSP / Pixel / some Samsung ROMs),
 * then falls through to the AudioRecord pipeline. The caller (RecordingStrategyManager) will
 * only use this engine for device brands not handled by a vendor-specific engine.
 *
 * Confidence: 0.45 — highly variable across the Android ecosystem.
 */
class GenericAndroidRecordingEngine(
    sourceId: RecordingSource,
    androidAudioSource: Int,
    displayName: String,
    sampleRate: Int = 16_000,
    capturesBothLegs: Boolean = true
) : RecordingEngine {

    private val delegate = AudioRecordPipelineEngine(
        sourceId = sourceId,
        androidAudioSource = androidAudioSource,
        displayName = displayName,
        sampleRate = sampleRate,
        capturesBothLegs = capturesBothLegs,
        engineDescriptor = EngineDescriptor(
            engineId = "generic_${sourceId.name.lowercase()}",
            displayName = displayName,
            manufacturer = "Generic Android",
            supportedSources = listOf(sourceId),
            confidenceScore = 0.45f,
            expectedLimitations = "OEM audio policy varies; may produce silence on locked-down ROMs",
            knownFirmwareRestrictions = "Most non-AOSP ROMs block VOICE_CALL/VOICE_COMMUNICATION since Android 10",
            capturesBothLegs = capturesBothLegs
        )
    )

    override val sourceId: RecordingSource = delegate.sourceId
    override val displayName: String = delegate.displayName
    override val capturesBothLegs: Boolean = delegate.capturesBothLegs

    override fun isPotentiallyAvailable(): Boolean = delegate.isPotentiallyAvailable()
    override fun descriptor(): EngineDescriptor = delegate.descriptor()
    override suspend fun start(outputFile: File): Boolean = delegate.start(outputFile)
    override suspend fun stop(): Long? = delegate.stop()
    override fun abort() = delegate.abort()

    fun pipeline(): AudioRecordPipelineEngine = delegate

    companion object {
        /** Standard chain for generic/unknown devices. */
        fun candidateChain(): List<GenericAndroidRecordingEngine> = listOf(
            GenericAndroidRecordingEngine(
                RecordingSource.AUDIO_RECORD_VOICE_CALL,
                MediaRecorder.AudioSource.VOICE_CALL,
                "Generic — VOICE_CALL"
            ),
            GenericAndroidRecordingEngine(
                RecordingSource.AUDIO_RECORD_VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                "Generic — VOICE_COMMUNICATION"
            ),
            GenericAndroidRecordingEngine(
                RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                "Generic — VOICE_RECOGNITION"
            )
        )
    }
}
