package com.callvault.pro.strategy

import com.callvault.pro.database.EngineStatsDao
import com.callvault.pro.database.ValidationResultDao
import com.callvault.pro.database.ValidationResultEntity
import com.callvault.pro.domain.model.CapabilityTestResult
import com.callvault.pro.domain.model.CapabilityVerdict
import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.recording.capability.DeviceCapabilityDetector
import com.callvault.pro.recording.strategy.RecordingStrategyManager
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RecordingStrategyManagerTest {

    private lateinit var capabilityDetector: DeviceCapabilityDetector
    private lateinit var validationResultDao: ValidationResultDao
    private lateinit var engineStatsDao: EngineStatsDao
    private lateinit var manager: RecordingStrategyManager

    @Before
    fun setUp() {
        capabilityDetector = mockk()
        validationResultDao = mockk(relaxed = true)
        engineStatsDao = mockk(relaxed = true)

        // Default: VOICE_RECOGNITION works, others silent
        coEvery { capabilityDetector.runFullProbe() } returns listOf(
            CapabilityTestResult(
                RecordingSource.AUDIO_RECORD_VOICE_CALL,
                CapabilityVerdict.SILENT_OUTPUT,
                "OEM policy mutes this source",
                rms = 0.0
            ),
            CapabilityTestResult(
                RecordingSource.AUDIO_RECORD_VOICE_COMMUNICATION,
                CapabilityVerdict.SILENT_OUTPUT,
                "OEM policy mutes this source",
                rms = 0.0
            ),
            CapabilityTestResult(
                RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION,
                CapabilityVerdict.WORKS,
                "Working",
                rms = 250.0
            ),
            CapabilityTestResult(
                RecordingSource.AUDIO_RECORD_MIC,
                CapabilityVerdict.WORKS,
                "Working",
                rms = 800.0
            )
        )

        manager = RecordingStrategyManager(capabilityDetector, validationResultDao, engineStatsDao)
    }

    @Test
    fun `buildRankedChain always ends with a mic-only fallback`() = runTest {
        val chain = manager.buildRankedChain(forceRevalidate = true)
        assertNotNull(chain)
        assertTrue("Chain must not be empty", chain.isNotEmpty())
        val last = chain.last()
        assertFalse(
            "Last engine in chain must be mic-only fallback",
            last.capturesBothLegs
        )
    }

    @Test
    fun `reportRuntimeFailure excludes failed engine on next call`() = runTest {
        val chain = manager.buildRankedChain(forceRevalidate = true)
        val firstEngineId = chain.first().descriptor().engineId
        manager.reportRuntimeFailure(firstEngineId)
        val nextChain = manager.buildRankedChain()
        val ids = nextChain.map { it.descriptor().engineId }
        assertFalse(
            "Failed engine '$firstEngineId' should be excluded",
            ids.contains(firstEngineId)
        )
    }

    @Test
    fun `invalidateCache forces rebuild on next call`() = runTest {
        manager.buildRankedChain(forceRevalidate = true)
        manager.invalidateCache()
        // Should not throw and should return a valid chain
        val chain = manager.buildRankedChain()
        assertNotNull(chain)
        assertTrue(chain.isNotEmpty())
    }

    @Test
    fun `lastProbeResults returns populated list after probe`() = runTest {
        manager.buildRankedChain(forceRevalidate = true)
        val results = manager.lastProbeResults()
        assertTrue("Probe results must be non-empty after build", results.isNotEmpty())
    }
}

private fun CapabilityTestResult(
    source: RecordingSource,
    verdict: CapabilityVerdict,
    detail: String,
    rms: Double?
) = com.callvault.pro.domain.model.CapabilityTestResult(source, verdict, detail, rms)
