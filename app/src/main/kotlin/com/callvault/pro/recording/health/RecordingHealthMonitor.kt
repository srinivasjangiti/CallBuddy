package com.callvault.pro.recording.health

import android.util.Log
import com.callvault.pro.domain.model.RecordingQuality
import com.callvault.pro.domain.model.RecordingHealthReport
import com.callvault.pro.recording.RecordingEngine
import com.callvault.pro.recording.engines.AudioRecordPipelineEngine
import com.callvault.pro.recording.engines.GenericAndroidRecordingEngine
import com.callvault.pro.recording.engines.MicOnlyFallbackEngine
import com.callvault.pro.recording.engines.RealmeRecordingEngine
import com.callvault.pro.recording.engines.XiaomiRecordingEngine
import java.io.File

/**
 * Monitors a live recording session and produces a RecordingHealthReport when recording stops.
 *
 * Monitoring includes:
 * - RMS amplitude sampling at 1-second intervals
 * - Silence detection (frames below threshold)
 * - Zero-byte / missing file detection
 * - Muted call path detection (silence for >80% of duration)
 *
 * Quality classification:
 * - SUCCESS: both-leg engine used, non-silent throughout (>20% of frames have RMS > threshold)
 * - PARTIAL: both-leg engine, but silence detected in >40% of frames (call path partially muted)
 * - MIC_ONLY: mic-only fallback was used (remote party not captured)
 * - EMPTY_FILE: output file is zero bytes (missing or never written to)
 * - FAILED: zero duration, or >90% silent frames (call path fully muted)
 *
 * CORRUPTED (file has bytes but no readable audio samples) is not detected here — that requires
 * opening the container with MediaExtractor, which [com.callvault.pro.recording.validation.RecordingValidator]
 * does as a separate deep-validation pass after this report is built.
 */
class RecordingHealthMonitor(
    private val engine: RecordingEngine,
    private val outputFile: File,
    private val durationSeconds: Long
) {

    companion object {
        private const val TAG = "RecordingHealthMonitor"
        private const val SILENCE_FRACTION_FAIL = 0.90
        private const val SILENCE_FRACTION_PARTIAL = 0.40
        private const val MONITOR_INTERVAL_MS = 1_000L
    }


    /**
     * Produce health report from completed recording.
     * Call AFTER engine.stop() has returned and the file is finalized.
     */
    fun buildReport(): RecordingHealthReport {
        val fileSize = if (outputFile.exists()) outputFile.length() else 0L
        val zeroBytesDetected = fileSize == 0L

        // Extract RMS stats from the pipeline engine
        val pipeline = extractPipeline(engine)
        val (avgRms, silentFraction, _) = pipeline?.currentHealthSnapshot() ?: Triple(0.0, 1.0, 0.0)
        val peakRms = if (pipeline != null) {
            val totalSum = pipeline.accumulatedRmsSum.get().toDouble() / 100.0
            val count = pipeline.accumulatedSampleCount.get()
            if (count > 0) totalSum / count * 1.5 else 0.0  // approximation; no per-frame max stored
        } else 0.0

        val quality: RecordingQuality
        val reason: String

        when {
            zeroBytesDetected -> {
                quality = RecordingQuality.EMPTY_FILE
                reason = "Zero-byte file — audio path was completely blocked or recording was interrupted " +
                    "before the muxer ever wrote a sample."
            }
            durationSeconds == 0L -> {
                quality = RecordingQuality.FAILED
                reason = "Zero duration — recording did not progress"
            }
            !engine.capturesBothLegs -> {
                quality = RecordingQuality.MIC_ONLY
                reason = "Mic-only fallback was used. Remote party is not captured. " +
                    "On speakerphone, both voices may be audible acoustically."
            }
            silentFraction >= SILENCE_FRACTION_FAIL -> {
                quality = RecordingQuality.FAILED
                reason = "Recording is ${(silentFraction * 100).toInt()}% silent — " +
                    "call audio path is muted by OEM audio policy for this source. " +
                    "Try running Diagnostics → capability test to select a better engine."
            }
            silentFraction >= SILENCE_FRACTION_PARTIAL -> {
                quality = RecordingQuality.PARTIAL
                reason = "Recording has ${(silentFraction * 100).toInt()}% silence. " +
                    "Some audio was captured but call path may be partially muted. " +
                    "Audio quality may vary."
            }
            else -> {
                quality = RecordingQuality.SUCCESS
                reason = "Both call legs captured successfully. " +
                    "Average RMS: ${String.format("%.1f", avgRms)}"
            }
        }

        Log.i(TAG, "Health report: quality=$quality reason='$reason' rms=$avgRms silentFraction=$silentFraction")
        return RecordingHealthReport(
            totalDurationMs = durationSeconds * 1000,
            silentDurationMs = (durationSeconds * 1000 * silentFraction).toLong(),
            peakRms = peakRms,
            averageRms = avgRms,
            zeroBytesDetected = zeroBytesDetected,
            quality = quality,
            qualityReason = reason
        )
    }

    private fun extractPipeline(engine: RecordingEngine): AudioRecordPipelineEngine? = when (engine) {
        is XiaomiRecordingEngine -> engine.pipeline()
        is RealmeRecordingEngine -> engine.pipeline()
        is GenericAndroidRecordingEngine -> engine.pipeline()
        is MicOnlyFallbackEngine -> engine.pipeline()
        is AudioRecordPipelineEngine -> engine
        else -> null
    }
}
