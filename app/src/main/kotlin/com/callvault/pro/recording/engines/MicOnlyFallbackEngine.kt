package com.callvault.pro.recording.engines

import android.media.MediaRecorder
import com.callvault.pro.domain.model.EngineDescriptor
import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.recording.RecordingEngine
import java.io.File

/**
 * Last-resort engine. Captures near-end microphone audio only.
 * Always flagged capturesBothLegs=false — sets RecordingQuality.MIC_ONLY in the health report.
 * On speakerphone, both voices may be audible acoustically. On handset, only the local speaker.
 */
class MicOnlyFallbackEngine : RecordingEngine {

    private val delegate = AudioRecordPipelineEngine(
        sourceId = RecordingSource.AUDIO_RECORD_MIC,
        androidAudioSource = MediaRecorder.AudioSource.MIC,
        displayName = "Microphone only — single-leg fallback (remote party not captured)",
        sampleRate = 16_000,
        capturesBothLegs = false,
        engineDescriptor = EngineDescriptor(
            engineId = "mic_only",
            displayName = "Microphone only (single-leg fallback)",
            manufacturer = "Any",
            supportedSources = listOf(RecordingSource.AUDIO_RECORD_MIC),
            confidenceScore = 0.95f,      // extremely reliable; just doesn't capture remote party
            expectedLimitations = "Only captures local microphone. Remote party not recorded unless on speakerphone.",
            knownFirmwareRestrictions = "MIC source is available on all Android devices. No OEM restrictions apply.",
            capturesBothLegs = false
        )
    )

    override val sourceId: RecordingSource = delegate.sourceId
    override val displayName: String = delegate.displayName
    override val capturesBothLegs: Boolean = false

    override fun isPotentiallyAvailable(): Boolean = delegate.isPotentiallyAvailable()
    override fun descriptor(): EngineDescriptor = delegate.descriptor()
    override suspend fun start(outputFile: File): Boolean = delegate.start(outputFile)
    override suspend fun stop(): Long? = delegate.stop()
    override fun abort() = delegate.abort()

    fun pipeline(): AudioRecordPipelineEngine = delegate
}
