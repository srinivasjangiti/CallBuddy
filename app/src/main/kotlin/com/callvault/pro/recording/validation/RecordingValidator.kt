package com.callvault.pro.recording.validation

import android.media.MediaExtractor
import android.util.Log
import com.callvault.pro.domain.model.RecordingQuality
import com.callvault.pro.domain.model.RecordingValidationReport
import com.callvault.pro.recording.RecordingEngine
import com.callvault.pro.recording.engines.AudioRecordPipelineEngine
import com.callvault.pro.recording.engines.GenericAndroidRecordingEngine
import com.callvault.pro.recording.engines.MicOnlyFallbackEngine
import com.callvault.pro.recording.engines.RealmeRecordingEngine
import com.callvault.pro.recording.engines.XiaomiRecordingEngine
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * End-to-end Recording Validation Pipeline.
 *
 * Runs AFTER [com.callvault.pro.recording.health.RecordingHealthMonitor] has already produced its
 * synchronous, in-memory-counter-based [com.callvault.pro.domain.model.RecordingHealthReport]. This
 * pipeline goes one level deeper: it reopens the finished file from disk with MediaExtractor and
 * checks the actual container, the way a person trying to play the file back would experience it.
 * This is what catches the gap the production review called out explicitly — a file that "looks"
 * fine by size/duration but has a malformed or sample-less audio track.
 *
 * What this validator CAN determine:
 *  - the file exists, has a plausible size and duration, and its container is readable
 *  - the audio track has at least one decodable sample
 *  - whether the measured bitrate is in the range the encoder was configured for
 *  - RMS/silence-derived MIC_ONLY vs. likely-duplex heuristics
 *
 * What it CANNOT determine, and does not claim to: whether the audio that *is* present originated
 * from the remote party specifically, as opposed to ambient sound near the microphone. That
 * requires either a system-level audio routing guarantee Android does not expose to third-party
 * apps, or empirical confirmation from a real test call (see the Calibration Wizard). The
 * [RecordingValidationReport.duplexLikelihood] and [RecordingValidationReport.micOnlyLikelihood]
 * fields are explicitly named "likelihood", not "fact", for this reason.
 */
class RecordingValidator {

    companion object {
        private const val TAG = "RecordingValidator"
        private const val MIN_VALID_DURATION_MS = 1_000L
        private const val EXPECTED_BIT_RATE_BPS = 64_000L
        private const val BITRATE_TOLERANCE = 0.6 // container/muxer overhead makes this a wide band
        private const val RMS_VALID_THRESHOLD = 50.0
        private const val MIN_CONTAINER_SIZE_BYTES = 200L // an empty MP4 box skeleton is non-trivial size
    }

    /**
     * Run the full pipeline for a just-finalized recording.
     * Safe to call off the main thread; performs blocking file I/O.
     */
    fun validate(
        recordingId: Long,
        outputFile: File,
        engine: RecordingEngine?,
        durationSecondsFromEngine: Long
    ): RecordingValidationReport {
        val now = System.currentTimeMillis()
        val fileExists = outputFile.exists()
        val fileSize = if (fileExists) outputFile.length() else 0L

        if (!fileExists || fileSize == 0L) {
            return RecordingValidationReport(
                recordingId = recordingId,
                fileExists = fileExists,
                durationValid = false,
                fileSizeValid = false,
                samplesPresent = false,
                estimatedBitrateBps = 0L,
                bitrateValid = false,
                rmsAboveThreshold = false,
                silencePercentage = 100.0,
                micOnlyLikelihood = 0f,
                duplexLikelihood = 0f,
                status = RecordingQuality.EMPTY_FILE,
                notes = "File does not exist or is zero bytes — recording produced no data.",
                validatedAtMs = now
            )
        }

        val container = inspectContainer(outputFile)
        val pipeline = extractPipeline(engine)
        val (avgRms, silenceFraction, _) = pipeline?.currentHealthSnapshot() ?: Triple(0.0, 1.0, 0.0)
        val windowedRms = pipeline?.windowedRmsHistory().orEmpty()

        val containerDurationMs = container?.durationUs?.let { it / 1000 } ?: (durationSecondsFromEngine * 1000)
        val durationValid = containerDurationMs >= MIN_VALID_DURATION_MS
        val fileSizeValid = fileSize >= MIN_CONTAINER_SIZE_BYTES

        val estimatedBitrate = if (containerDurationMs > 0) {
            (fileSize * 8_000L) / containerDurationMs
        } else 0L
        val bitrateValid = container != null &&
            abs(estimatedBitrate - EXPECTED_BIT_RATE_BPS) <= EXPECTED_BIT_RATE_BPS * BITRATE_TOLERANCE

        val samplesPresent = container?.hasReadableSample == true
        val rmsAboveThreshold = avgRms >= RMS_VALID_THRESHOLD
        val silencePercentage = (silenceFraction * 100.0).coerceIn(0.0, 100.0)

        val capturesBothLegs = engine?.capturesBothLegs ?: false
        val (micOnlyLikelihood, duplexLikelihood) = estimateDuplexLikelihood(capturesBothLegs, windowedRms)

        val status = classify(
            fileSizeValid = fileSizeValid,
            durationValid = durationValid,
            samplesPresent = samplesPresent,
            capturesBothLegs = capturesBothLegs,
            silenceFraction = silenceFraction
        )

        val notes = buildNotes(status, container, estimatedBitrate, bitrateValid)

        Log.i(TAG, "Validation[$recordingId]: status=$status duration=${containerDurationMs}ms " +
            "size=${fileSize}B bitrate=${estimatedBitrate}bps samplesPresent=$samplesPresent")

        return RecordingValidationReport(
            recordingId = recordingId,
            fileExists = true,
            durationValid = durationValid,
            fileSizeValid = fileSizeValid,
            samplesPresent = samplesPresent,
            estimatedBitrateBps = estimatedBitrate,
            bitrateValid = bitrateValid,
            rmsAboveThreshold = rmsAboveThreshold,
            silencePercentage = silencePercentage,
            micOnlyLikelihood = micOnlyLikelihood,
            duplexLikelihood = duplexLikelihood,
            status = status,
            notes = notes,
            validatedAtMs = now
        )
    }

    private data class ContainerInfo(
        val durationUs: Long,
        val hasReadableSample: Boolean,
        val trackCount: Int,
        val mimeType: String?
    )

    /** Opens the finished file with MediaExtractor and checks the audio track is actually decodable. */
    private fun inspectContainer(file: File): ContainerInfo? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            val trackCount = extractor.trackCount
            if (trackCount == 0) return ContainerInfo(0L, false, 0, null)

            var audioTrackIndex = -1
            var mime: String? = null
            var durationUs = 0L
            for (i in 0 until trackCount) {
                val format = extractor.getTrackFormat(i)
                val trackMime = runCatching { format.getString(android.media.MediaFormat.KEY_MIME) }.getOrNull()
                if (trackMime?.startsWith("audio/") == true) {
                    audioTrackIndex = i
                    mime = trackMime
                    durationUs = runCatching { format.getLong(android.media.MediaFormat.KEY_DURATION) }.getOrDefault(0L)
                    break
                }
            }
            if (audioTrackIndex == -1) return ContainerInfo(0L, false, trackCount, null)

            extractor.selectTrack(audioTrackIndex)
            val buffer = java.nio.ByteBuffer.allocate(4096)
            val readBytes = extractor.readSampleData(buffer, 0)
            val hasSample = readBytes > 0

            ContainerInfo(durationUs, hasSample, trackCount, mime)
        } catch (t: Throwable) {
            Log.w(TAG, "Container inspection failed for ${file.name}", t)
            null
        } finally {
            try { extractor.release() } catch (_: Throwable) {}
        }
    }

    /**
     * Heuristic duplex/mic-only likelihood. The engine's static capturesBothLegs flag is the
     * dominant signal (70%) since it reflects which audio source was actually opened. The RMS
     * variance across ~1s windows is a secondary, corroborating signal (30%): real two-party
     * conversation tends to alternate between louder and quieter windows as each side speaks,
     * while a single fixed source (silenced channel, or pure ambient mic pickup) tends to be flatter.
     * This is explicitly NOT a claim of certainty — see the class doc.
     */
    private fun estimateDuplexLikelihood(capturesBothLegs: Boolean, windowedRms: List<Double>): Pair<Float, Float> {
        val enginePrior = if (capturesBothLegs) 0.7 else 0.1

        val varianceSignal = if (windowedRms.size >= 4) {
            val mean = windowedRms.average()
            if (mean <= 0.0) 0.0 else {
                val variance = windowedRms.sumOf { (it - mean) * (it - mean) } / windowedRms.size
                val coefficientOfVariation = sqrt(variance) / mean
                // Normalize: CoV above ~0.6 is treated as "strongly alternating" (turn-taking-like)
                coefficientOfVariation.coerceIn(0.0, 0.6) / 0.6
            }
        } else 0.0

        val duplex = (enginePrior * 0.7 + varianceSignal * 0.3).coerceIn(0.0, 1.0)
        val micOnly = (1.0 - duplex).coerceIn(0.0, 1.0)
        return micOnly.toFloat() to duplex.toFloat()
    }

    private fun classify(
        fileSizeValid: Boolean,
        durationValid: Boolean,
        samplesPresent: Boolean,
        capturesBothLegs: Boolean,
        silenceFraction: Double
    ): RecordingQuality = when {
        !fileSizeValid || !durationValid -> RecordingQuality.EMPTY_FILE
        !samplesPresent -> RecordingQuality.CORRUPTED
        !capturesBothLegs -> RecordingQuality.MIC_ONLY
        silenceFraction >= 0.90 -> RecordingQuality.FAILED
        silenceFraction >= 0.40 -> RecordingQuality.PARTIAL
        else -> RecordingQuality.SUCCESS
    }

    private fun buildNotes(
        status: RecordingQuality,
        container: ContainerInfo?,
        estimatedBitrate: Long,
        bitrateValid: Boolean
    ): String = buildString {
        append("Container: ")
        append(if (container == null) "unreadable" else "${container.trackCount} track(s), mime=${container.mimeType ?: "none"}")
        append(". Bitrate ~${estimatedBitrate}bps (")
        append(if (bitrateValid) "within expected range" else "outside expected range — possible truncation or encode issue")
        append("). Status: $status.")
    }

    private fun extractPipeline(engine: RecordingEngine?): AudioRecordPipelineEngine? = when (engine) {
        is XiaomiRecordingEngine -> engine.pipeline()
        is RealmeRecordingEngine -> engine.pipeline()
        is GenericAndroidRecordingEngine -> engine.pipeline()
        is MicOnlyFallbackEngine -> engine.pipeline()
        is AudioRecordPipelineEngine -> engine
        else -> null
    }
}
