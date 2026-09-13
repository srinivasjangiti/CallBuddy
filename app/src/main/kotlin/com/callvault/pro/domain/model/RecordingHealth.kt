package com.callvault.pro.domain.model

/** Quality assessment of a completed or in-progress recording. */
enum class RecordingQuality {
    SUCCESS,      // Both legs captured, non-silent throughout
    PARTIAL,      // Some silence gaps detected but usable audio present
    MIC_ONLY,     // Microphone-only fallback was used — remote party not captured
    EMPTY_FILE,   // Output file is zero bytes — recording never produced data
    CORRUPTED,    // File has bytes but the container/track is unreadable or has no audio samples
    FAILED        // Zero duration, all engines failed to start, or call path entirely muted
}

data class RecordingHealthSample(
    val timestampMs: Long,
    val rmsAmplitude: Double,
    val isSilent: Boolean
)

data class RecordingHealthReport(
    val totalDurationMs: Long,
    val silentDurationMs: Long,
    val peakRms: Double,
    val averageRms: Double,
    val zeroBytesDetected: Boolean,
    val quality: RecordingQuality,
    val qualityReason: String
)

/**
 * Result of the post-recording deep validation pass (container-level, not just RMS-level).
 *
 * This is deliberately separate from [RecordingHealthReport]: the health report is produced
 * synchronously from counters the engine already tracked in memory, while this report opens the
 * finished file on disk and inspects its actual container/track structure with MediaExtractor —
 * catching cases a pure RMS view cannot, such as a muxer that wrote a valid-looking file size but
 * never started a track.
 *
 * [micOnlyLikelihood] and [duplexLikelihood] are best-effort heuristic estimates, not ground truth.
 * Definitively proving that the *remote party's* audio (and not just ambient/local mic pickup) is
 * present in a recording is not something any on-device signal analysis can guarantee — it would
 * require comparing against a known reference signal from the other end of the call. The Test Call
 * Calibration wizard ([com.callvault.pro.presentation.calibration.CalibrationWizardViewModel]) closes
 * part of that gap by having the person place a real call and observing actual outcomes per engine,
 * but even that is empirical evidence, not a formal proof.
 */
data class RecordingValidationReport(
    val recordingId: Long,
    val fileExists: Boolean,
    val durationValid: Boolean,
    val fileSizeValid: Boolean,
    val samplesPresent: Boolean,
    val estimatedBitrateBps: Long,
    val bitrateValid: Boolean,
    val rmsAboveThreshold: Boolean,
    val silencePercentage: Double,
    val micOnlyLikelihood: Float,
    val duplexLikelihood: Float,
    val status: RecordingQuality,
    val notes: String,
    val validatedAtMs: Long
) {
    val allChecksPassed: Boolean get() =
        fileExists && durationValid && fileSizeValid && samplesPresent && bitrateValid
}
