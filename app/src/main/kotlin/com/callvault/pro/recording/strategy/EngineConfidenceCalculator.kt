package com.callvault.pro.recording.strategy

import com.callvault.pro.database.EngineStatsEntity
import com.callvault.pro.domain.model.EngineDescriptor

/**
 * Turns a static prior confidence (the hardcoded estimates that used to be the final word — e.g.
 * "0.72 for Xiaomi VOICE_COMMUNICATION") plus accumulated runtime outcomes into one adaptive
 * confidence score.
 *
 * Design: Bayesian-style shrinkage rather than a hard cutover. With zero runtime samples the
 * learned score equals the static prior (cold start — exactly the OEM Knowledge Base estimate).
 * As real outcomes accumulate, the empirical success rate is weighted in more heavily, so the
 * engine genuinely "learns" the device's actual behavior instead of trusting a hardcoded guess
 * forever. This is intentionally a pure function of its inputs — no I/O, no Android dependency —
 * so it is fully unit-testable.
 *
 * weight = samples / (samples + PRIOR_WEIGHT_SAMPLES)
 * confidence = (1 - weight) * staticPrior + weight * empiricalScore
 *
 * empiricalScore itself blends three runtime signals:
 *  - success rate (both-leg captures count fully, partials count half) — dominant signal
 *  - average RMS health (normalized against a healthy-call reference level) — secondary signal
 *  - average silence fraction (inverted) — secondary signal
 */
object EngineConfidenceCalculator {

    /** Number of samples at which learned data carries as much weight as the static prior. */
    private const val PRIOR_WEIGHT_SAMPLES = 5.0

    /** RMS level (16-bit PCM) considered comfortably "healthy" for a normal voice call. */
    private const val HEALTHY_RMS_REFERENCE = 600.0

    fun adaptiveConfidence(descriptor: EngineDescriptor, stats: EngineStatsEntity?): Float {
        val staticPrior = descriptor.confidenceScore.toDouble().coerceIn(0.0, 1.0)
        if (stats == null || stats.totalSamples == 0) return staticPrior.toFloat()

        val samples = stats.totalSamples.toDouble()
        val weight = samples / (samples + PRIOR_WEIGHT_SAMPLES)

        val successRate = stats.empiricalSuccessRate.coerceIn(0.0, 1.0)
        val rmsHealth = (stats.averageRms / HEALTHY_RMS_REFERENCE).coerceIn(0.0, 1.0)
        val silenceHealth = (1.0 - stats.averageSilenceFraction).coerceIn(0.0, 1.0)

        // success rate dominates; RMS/silence are corroborating signals, not primary drivers
        val empiricalScore = successRate * 0.7 + rmsHealth * 0.15 + silenceHealth * 0.15

        val blended = (1 - weight) * staticPrior + weight * empiricalScore
        return blended.coerceIn(0.0, 1.0).toFloat()
    }

    /**
     * True once an engine has accumulated enough consistent failures that it should be
     * deprioritized below engines we have no data on at all, even if its static prior is high.
     * Guards against a confidently-wrong hardcoded estimate dominating real evidence forever.
     */
    fun isEmpiricallyUnreliable(stats: EngineStatsEntity?): Boolean {
        if (stats == null || stats.totalSamples < 3) return false
        return stats.empiricalSuccessRate < 0.2
    }
}
