package com.callvault.pro.strategy

import com.callvault.pro.database.EngineStatsEntity
import com.callvault.pro.domain.model.EngineDescriptor
import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.recording.strategy.EngineConfidenceCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineConfidenceCalculatorTest {

    private fun descriptor(confidence: Float) = EngineDescriptor(
        engineId = "test_engine",
        displayName = "Test Engine",
        manufacturer = "Test",
        supportedSources = listOf(RecordingSource.AUDIO_RECORD_VOICE_COMMUNICATION),
        confidenceScore = confidence,
        expectedLimitations = "",
        knownFirmwareRestrictions = "",
        capturesBothLegs = true
    )

    @Test
    fun `cold start with no stats returns the static prior unchanged`() {
        val desc = descriptor(0.72f)
        val confidence = EngineConfidenceCalculator.adaptiveConfidence(desc, null)
        assertEquals(0.72f, confidence, 0.001f)
    }

    @Test
    fun `cold start with zero samples returns the static prior unchanged`() {
        val desc = descriptor(0.72f)
        val stats = EngineStatsEntity(engineId = "test_engine")
        val confidence = EngineConfidenceCalculator.adaptiveConfidence(desc, stats)
        assertEquals(0.72f, confidence, 0.001f)
    }

    @Test
    fun `consistent real successes pull confidence up toward empirical evidence`() {
        val desc = descriptor(0.45f) // low static prior
        val stats = EngineStatsEntity(
            engineId = "test_engine",
            successCount = 20,
            totalAverageRmsSum = 20 * 700.0,   // healthy RMS every time
            totalSilenceFractionSum = 20 * 0.05 // almost no silence
        )
        val confidence = EngineConfidenceCalculator.adaptiveConfidence(desc, stats)
        assertTrue("Confidence should rise well above the low static prior with 20 clean successes",
            confidence > 0.7f)
    }

    @Test
    fun `consistent real failures pull confidence down from a high static prior`() {
        val desc = descriptor(0.90f) // high static prior
        val stats = EngineStatsEntity(
            engineId = "test_engine",
            failureCount = 20,
            totalAverageRmsSum = 0.0,
            totalSilenceFractionSum = 20 * 1.0
        )
        val confidence = EngineConfidenceCalculator.adaptiveConfidence(desc, stats)
        assertTrue("Confidence should fall well below the high static prior with 20 failures",
            confidence < 0.3f)
    }

    @Test
    fun `a handful of samples only partially shifts confidence away from the prior`() {
        val desc = descriptor(0.50f)
        val stats = EngineStatsEntity(
            engineId = "test_engine",
            successCount = 1,
            totalAverageRmsSum = 700.0,
            totalSilenceFractionSum = 0.05
        )
        val confidence = EngineConfidenceCalculator.adaptiveConfidence(desc, stats)
        // With PRIOR_WEIGHT_SAMPLES=5, one sample should move it only partway, not all the way
        assertTrue(confidence in 0.50f..0.75f)
    }

    @Test
    fun `isEmpiricallyUnreliable is false below the minimum sample count`() {
        val stats = EngineStatsEntity(engineId = "x", failureCount = 2)
        assertTrue(!EngineConfidenceCalculator.isEmpiricallyUnreliable(stats))
    }

    @Test
    fun `isEmpiricallyUnreliable is true after consistent failures`() {
        val stats = EngineStatsEntity(engineId = "x", failureCount = 5, successCount = 0)
        assertTrue(EngineConfidenceCalculator.isEmpiricallyUnreliable(stats))
    }

    @Test
    fun `confidence is always coerced into the valid 0 to 1 range`() {
        val desc = descriptor(1.5f) // intentionally out-of-range static value
        val confidence = EngineConfidenceCalculator.adaptiveConfidence(desc, null)
        assertTrue(confidence in 0f..1f)
    }
}
