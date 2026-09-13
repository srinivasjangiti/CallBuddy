package com.callvault.pro.recording.engines

import android.media.MediaRecorder
import com.callvault.pro.domain.model.EngineDescriptor
import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.recording.RecordingEngine
import java.io.File

/**
 * Realme/Oppo ColorOS recording engine (target: Realme Narzo 30 5G, ColorOS 11/12 on Android 10/11).
 *
 * ColorOS audio policy HAL explicitly mutes VOICE_CALL and VOICE_COMMUNICATION for third-party apps.
 * Both sources return all-zero PCM when probed (SILENT_OUTPUT verdict in the capability detector).
 * VOICE_RECOGNITION is not subject to the same restriction because it is shared with assistant
 * frameworks that ColorOS does not want to break. Routing through VOICE_RECOGNITION via a raw
 * AudioRecord → MediaCodec pipeline (not MediaRecorder) bypasses the call-privacy lockdown.
 *
 * Confidence: 0.78 — ColorOS behavior here is more predictable than MIUI because the restriction
 * is uniform across ColorOS builds (not version/region/optimization-toggle-dependent).
 */
class RealmeRecordingEngine : RecordingEngine {

    private val delegate = AudioRecordPipelineEngine(
        sourceId = RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION,
        androidAudioSource = MediaRecorder.AudioSource.VOICE_RECOGNITION,
        displayName = "Realme/Oppo ColorOS — VOICE_RECOGNITION bypass",
        sampleRate = 16_000,
        capturesBothLegs = true,
        engineDescriptor = EngineDescriptor(
            engineId = "realme_voice_recognition",
            displayName = "Realme ColorOS — VOICE_RECOGNITION bypass",
            manufacturer = "Realme/Oppo",
            supportedSources = listOf(RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION),
            confidenceScore = 0.78f,
            expectedLimitations = "Cannot guarantee far-end audio; depends on ColorOS audio HAL routing",
            knownFirmwareRestrictions = "VOICE_CALL and VOICE_COMMUNICATION are blocked at HAL level on ColorOS 11/12",
            capturesBothLegs = true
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
}
