package com.callvault.pro.recording.strategy

import android.util.Log
import com.callvault.pro.database.EngineStatsDao
import com.callvault.pro.database.EngineStatsEntity
import com.callvault.pro.database.ValidationResultDao
import com.callvault.pro.database.ValidationResultEntity
import com.callvault.pro.domain.model.CapabilityTestResult
import com.callvault.pro.domain.model.CapabilityVerdict
import com.callvault.pro.domain.model.EngineDescriptor
import com.callvault.pro.domain.model.RecordingHealthReport
import com.callvault.pro.domain.model.RecordingQuality
import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.domain.model.VendorProfile
import com.callvault.pro.recording.RecordingEngine
import com.callvault.pro.recording.capability.DeviceCapabilityDetector
import com.callvault.pro.recording.capability.OemKnowledgeBase
import com.callvault.pro.recording.capability.VendorDetector
import com.callvault.pro.recording.engines.GenericAndroidRecordingEngine
import com.callvault.pro.recording.engines.MicOnlyFallbackEngine
import com.callvault.pro.recording.engines.RealmeRecordingEngine
import com.callvault.pro.recording.engines.XiaomiRecordingEngine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Central authority for recording strategy decisions.
 *
 * Responsibilities:
 * - Run DeviceCapabilityDetector validation before any engine is trusted
 * - Build and rank engine candidate chain from vendor profile + probe results + OEM knowledge
 *   base prior + learned runtime confidence (self-learning — see [EngineConfidenceCalculator])
 * - Persist the winning engine to Room so the choice survives process death
 * - Auto-fallback: if a runtime failure occurs, marks that engine and moves to the next
 * - Record real recording outcomes back into [EngineStatsDao] so confidence adapts over time
 * - Drive the Test Call Calibration queue (one engine forced per real call, in rotation)
 * - Expose ranked descriptors and probe results to the Diagnostics screen
 */
@Singleton
class RecordingStrategyManager @Inject constructor(
    private val capabilityDetector: DeviceCapabilityDetector,
    private val validationResultDao: ValidationResultDao,
    private val engineStatsDao: EngineStatsDao
) {

    companion object {
        private const val TAG = "RecordingStrategyManager"
        private const val LOW_CONFIDENCE_THRESHOLD = 0.40f
        private const val UNRELIABLE_PENALTY = 0.1
    }

    private val mutex = Mutex()
    private var cachedChain: List<RecordingEngine>? = null
    private var lastProbeResults: List<CapabilityTestResult> = emptyList()
    private val runtimeFailedEngines = mutableSetOf<String>()

    /** Build or return cached ranked chain. Call forceRevalidate=true after settings change. */
    suspend fun buildRankedChain(
        preferredEngineOverride: String? = null,
        forceRevalidate: Boolean = false
    ): List<RecordingEngine> = mutex.withLock {
        if (!forceRevalidate && cachedChain != null && preferredEngineOverride == null) {
            return@withLock filterOutFailed(cachedChain!!)
        }

        val vendor = VendorDetector.detect()
        Log.i(TAG, "Validating: ${vendor.manufacturer}/${vendor.brand} rom=${vendor.romIdentifier} sdk=${vendor.sdkInt}")

        val probeResults = capabilityDetector.runFullProbe()
        lastProbeResults = probeResults

        val workingSources = probeResults
            .filter { it.verdict == CapabilityVerdict.WORKS }
            .sortedByDescending { it.measuredRmsDuringProbe ?: 0.0 }
            .map { it.source }

        Log.i(TAG, "Working sources: $workingSources")

        val statsByEngineId = runCatching { engineStatsDao.getAll().associateBy { it.engineId } }
            .getOrDefault(emptyMap())
        val oemRecommendedSource = OemKnowledgeBase.recommendedSourceFor(vendor)

        val chain = mutableListOf<RecordingEngine>()

        if (preferredEngineOverride != null) {
            resolveEngineById(preferredEngineOverride)?.let { chain.add(it) }
        }

        val mfr = vendor.manufacturer.lowercase()
        val brand = vendor.brand.lowercase()

        val rankedComparator = buildRankingComparator(workingSources, oemRecommendedSource, statsByEngineId)

        when {
            mfr.contains("xiaomi") || brand.contains("redmi") ||
                brand.contains("poco") || brand.contains("xiaomi") -> {
                chain.addAll(XiaomiRecordingEngine.candidates().sortedWith(rankedComparator))
            }
            mfr.contains("realme") || mfr.contains("oppo") ||
                brand.contains("realme") || brand.contains("oppo") -> {
                chain.add(RealmeRecordingEngine())
            }
            else -> {
                chain.addAll(GenericAndroidRecordingEngine.candidateChain().sortedWith(rankedComparator))
            }
        }

        // Mic-only is always the terminal fallback, regardless of ranking — it is the one engine
        // guaranteed to function on every device, just without both-leg capture.
        val withoutMic = chain.filterNot { it.sourceId == RecordingSource.AUDIO_RECORD_MIC }
        val uniqueChain = (withoutMic.distinctBy { it.sourceId } + MicOnlyFallbackEngine())

        val bestDescriptor = uniqueChain.firstOrNull()?.descriptor()
        val confidence = bestDescriptor?.let {
            EngineConfidenceCalculator.adaptiveConfidence(it, statsByEngineId[it.engineId])
        } ?: 0.0f

        if (confidence < LOW_CONFIDENCE_THRESHOLD) {
            Log.w(TAG, "Low confidence ($confidence) — both-leg capture unlikely")
        }

        persistValidationResult(vendor, probeResults, bestDescriptor, confidence)

        cachedChain = uniqueChain
        Log.i(TAG, "Chain built (${uniqueChain.size} engines): ${uniqueChain.map { it.descriptor().engineId }}")
        filterOutFailed(uniqueChain)
    }

    /**
     * Comparator that ranks candidates by: (1) this-session live-probe evidence, (2) OEM knowledge
     * base recommendation as a tie-break when probe evidence is absent/ambiguous, (3) adaptive
     * learned confidence (empirically-unreliable engines are penalized so they sink below
     * untested alternatives, even if their static prior was high).
     */
    private fun buildRankingComparator(
        workingSources: List<RecordingSource>,
        oemRecommendedSource: RecordingSource,
        statsByEngineId: Map<String, EngineStatsEntity>
    ): Comparator<RecordingEngine> {
        fun probeRank(engine: RecordingEngine): Int {
            val idx = workingSources.indexOf(engine.sourceId)
            return if (idx == -1) -999 else -idx
        }
        fun oemRank(engine: RecordingEngine): Int = if (engine.sourceId == oemRecommendedSource) 1 else 0
        fun learnedRank(engine: RecordingEngine): Double {
            val stats = statsByEngineId[engine.descriptor().engineId]
            val confidence = EngineConfidenceCalculator.adaptiveConfidence(engine.descriptor(), stats).toDouble()
            return if (EngineConfidenceCalculator.isEmpiricallyUnreliable(stats)) confidence * UNRELIABLE_PENALTY
            else confidence
        }
        return compareByDescending<RecordingEngine> { probeRank(it) }
            .thenByDescending { oemRank(it) }
            .thenByDescending { learnedRank(it) }
    }

    /** Mark an engine as runtime-failed so it is excluded from future selections this session. */
    fun reportRuntimeFailure(engineId: String) {
        Log.w(TAG, "Runtime failure reported for engine: $engineId — excluding from future attempts")
        runtimeFailedEngines.add(engineId)
    }

    /** Reset failure tracking (e.g. after settings change or user-triggered revalidation). */
    fun invalidateCache() {
        cachedChain = null
        runtimeFailedEngines.clear()
    }

    fun lastProbeResults(): List<CapabilityTestResult> = lastProbeResults

    suspend fun rankedDescriptors(): List<EngineDescriptor> =
        buildRankedChain().map { it.descriptor() }

    /**
     * Adaptive confidence for every known candidate engine for the current vendor, for display in
     * Diagnostics — including engines not currently in the active chain, so the person can see how
     * the learned ranking is evolving.
     */
    suspend fun engineConfidenceReport(): List<Pair<EngineDescriptor, EngineStatsEntity?>> {
        val vendor = VendorDetector.detect()
        val mfr = vendor.manufacturer.lowercase()
        val brand = vendor.brand.lowercase()
        val candidates: List<RecordingEngine> = when {
            mfr.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco") ->
                XiaomiRecordingEngine.candidates()
            mfr.contains("realme") || mfr.contains("oppo") || brand.contains("realme") || brand.contains("oppo") ->
                listOf(RealmeRecordingEngine())
            else -> GenericAndroidRecordingEngine.candidateChain()
        } + MicOnlyFallbackEngine()
        val stats = runCatching { engineStatsDao.getAll().associateBy { it.engineId } }.getOrDefault(emptyMap())
        return candidates.map { it.descriptor() to stats[it.descriptor().engineId] }
    }

    /**
     * Update the self-learning store with the real outcome of a completed recording.
     * This is what makes the ranking adapt over time instead of trusting hardcoded priors forever.
     */
    suspend fun recordOutcome(engineId: String, report: RecordingHealthReport) {
        try {
            val existing = engineStatsDao.get(engineId) ?: EngineStatsEntity(engineId = engineId)
            val silenceFraction = if (report.totalDurationMs > 0) {
                report.silentDurationMs.toDouble() / report.totalDurationMs.toDouble()
            } else 1.0

            val updated = existing.copy(
                successCount = existing.successCount + if (report.quality == RecordingQuality.SUCCESS) 1 else 0,
                partialCount = existing.partialCount + if (report.quality == RecordingQuality.PARTIAL) 1 else 0,
                micOnlyCount = existing.micOnlyCount + if (report.quality == RecordingQuality.MIC_ONLY) 1 else 0,
                failureCount = existing.failureCount + if (report.quality == RecordingQuality.FAILED) 1 else 0,
                emptyFileCount = existing.emptyFileCount + if (report.quality == RecordingQuality.EMPTY_FILE) 1 else 0,
                corruptedCount = existing.corruptedCount + if (report.quality == RecordingQuality.CORRUPTED) 1 else 0,
                totalAverageRmsSum = existing.totalAverageRmsSum + report.averageRms,
                totalSilenceFractionSum = existing.totalSilenceFractionSum + silenceFraction,
                lastOutcome = report.quality.name,
                lastUpdatedMs = System.currentTimeMillis()
            )
            engineStatsDao.upsert(updated)
            Log.i(TAG, "Recorded outcome for $engineId: ${report.quality} (totalSamples=${updated.totalSamples})")
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to record outcome for $engineId", t)
        }
    }

    /** Reset all learned runtime data (e.g. after a ROM update, or explicit user-triggered recalibration). */
    suspend fun resetLearning() {
        runCatching { engineStatsDao.resetAll() }
        invalidateCache()
    }

    // --- Test Call Calibration support -----------------------------------------------------

    /**
     * Ordered list of real (non mic-only) candidate engine ids for the current vendor, used by the
     * Calibration Wizard to test each one across consecutive real calls.
     */
    fun buildCalibrationQueue(): List<String> {
        val vendor = VendorDetector.detect()
        val mfr = vendor.manufacturer.lowercase()
        val brand = vendor.brand.lowercase()
        return when {
            mfr.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco") ->
                XiaomiRecordingEngine.candidates().map { it.descriptor().engineId }
            mfr.contains("realme") || mfr.contains("oppo") || brand.contains("realme") || brand.contains("oppo") ->
                listOf(RealmeRecordingEngine().descriptor().engineId)
            else -> GenericAndroidRecordingEngine.candidateChain().map { it.descriptor().engineId }
        }
    }

    /** Resolve a specific engine by id, e.g. the next one in the calibration queue. */
    fun resolveEngineById(id: String): RecordingEngine? = findEngineById(id)

    /** Which engine currently has the best learned (or, pre-calibration, OEM prior) confidence. */
    suspend fun bestLearnedEngineId(): String? = buildRankedChain(forceRevalidate = true).firstOrNull {
        it.sourceId != RecordingSource.AUDIO_RECORD_MIC
    }?.descriptor()?.engineId

    private fun filterOutFailed(chain: List<RecordingEngine>): List<RecordingEngine> =
        chain.filter { it.descriptor().engineId !in runtimeFailedEngines }
            .takeIf { it.isNotEmpty() } ?: chain

    private fun findEngineById(id: String): RecordingEngine? = when (id) {
        "realme_voice_recognition" -> RealmeRecordingEngine()
        "mic_only" -> MicOnlyFallbackEngine()
        "xiaomi_voice_communication" ->
            XiaomiRecordingEngine.candidates().firstOrNull { it.descriptor().engineId == "xiaomi_voice_communication" }
        "xiaomi_voice_recognition" ->
            XiaomiRecordingEngine.candidates().firstOrNull { it.descriptor().engineId == "xiaomi_voice_recognition" }
        else -> GenericAndroidRecordingEngine.candidateChain().firstOrNull { it.descriptor().engineId == id }
    }

    private suspend fun persistValidationResult(
        vendor: VendorProfile,
        probeResults: List<CapabilityTestResult>,
        bestDescriptor: EngineDescriptor?,
        confidence: Float
    ) {
        try {
            val json = JSONArray().apply {
                probeResults.forEach { r ->
                    put(JSONObject().apply {
                        put("source", r.source.name)
                        put("verdict", r.verdict.name)
                        put("detail", r.detail)
                        r.measuredRmsDuringProbe?.let { put("rms", it) }
                    })
                }
            }
            validationResultDao.insert(ValidationResultEntity(
                timestampMs = System.currentTimeMillis(),
                manufacturer = vendor.manufacturer,
                brand = vendor.brand,
                model = vendor.model,
                romIdentifier = vendor.romIdentifier,
                probeResultsJson = json.toString(),
                selectedEngineId = bestDescriptor?.engineId,
                confidenceScore = confidence
            ))
            val cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
            validationResultDao.deleteOlderThan(cutoff)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to persist validation result", t)
        }
    }
}
