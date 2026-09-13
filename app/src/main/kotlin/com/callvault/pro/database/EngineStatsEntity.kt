package com.callvault.pro.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Per-engine, per-device runtime performance counters.
 *
 * This is the persistent memory behind the "self-learning" engine ranking: every completed
 * recording updates exactly one row (keyed by engineId), and
 * [com.callvault.pro.recording.strategy.EngineConfidenceCalculator] blends these counters with the
 * engine's static prior confidence. Rows survive app restarts — the learned ranking is "saved
 * forever" as called for in the production review, with the explicit reset path in
 * [EngineStatsDao.resetAll] as the user-triggered escape hatch (e.g. after a ROM update changes
 * device behavior).
 */
@Entity(tableName = "engine_stats")
data class EngineStatsEntity(
    @PrimaryKey
    val engineId: String,
    val successCount: Int = 0,
    val partialCount: Int = 0,
    val micOnlyCount: Int = 0,
    val failureCount: Int = 0,
    val emptyFileCount: Int = 0,
    val corruptedCount: Int = 0,
    val totalAverageRmsSum: Double = 0.0,
    val totalSilenceFractionSum: Double = 0.0,
    val lastOutcome: String = "NONE",
    val lastUpdatedMs: Long = 0L
) {
    val totalSamples: Int get() = successCount + partialCount + micOnlyCount + failureCount + emptyFileCount + corruptedCount

    /** Fraction of completed attempts that produced usable, both-leg audio. */
    val empiricalSuccessRate: Double get() =
        if (totalSamples == 0) 0.0 else (successCount + partialCount * 0.5) / totalSamples.toDouble()

    val averageRms: Double get() = if (totalSamples == 0) 0.0 else totalAverageRmsSum / totalSamples
    val averageSilenceFraction: Double get() = if (totalSamples == 0) 0.0 else totalSilenceFractionSum / totalSamples
}
