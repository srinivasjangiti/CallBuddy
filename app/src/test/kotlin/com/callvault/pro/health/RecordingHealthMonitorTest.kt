package com.callvault.pro.health

import com.callvault.pro.domain.model.RecordingQuality
import com.callvault.pro.recording.health.RecordingHealthMonitor
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.callvault.pro.recording.RecordingEngine
import com.callvault.pro.domain.model.EngineDescriptor
import com.callvault.pro.domain.model.RecordingSource
import java.io.File

class RecordingHealthMonitorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun makeMockEngine(capturesBothLegs: Boolean): RecordingEngine {
        val engine = mockk<RecordingEngine>()
        every { engine.capturesBothLegs } returns capturesBothLegs
        every { engine.sourceId } returns RecordingSource.AUDIO_RECORD_MIC
        every { engine.displayName } returns "MockEngine"
        every { engine.descriptor() } returns EngineDescriptor(
            engineId = "mock",
            displayName = "MockEngine",
            manufacturer = "Test",
            supportedSources = listOf(RecordingSource.AUDIO_RECORD_MIC),
            confidenceScore = 0.5f,
            expectedLimitations = "",
            knownFirmwareRestrictions = "",
            capturesBothLegs = capturesBothLegs
        )
        return engine
    }

    @Test
    fun `zero-byte file yields EMPTY_FILE quality`() {
        val file = tempFolder.newFile("test.m4a")
        file.writeBytes(ByteArray(0))
        val engine = makeMockEngine(capturesBothLegs = true)
        val monitor = RecordingHealthMonitor(engine, file, durationSeconds = 30L)
        val report = monitor.buildReport()
        assertEquals(RecordingQuality.EMPTY_FILE, report.quality)
        assertTrue(report.zeroBytesDetected)
    }

    @Test
    fun `zero duration yields FAILED quality`() {
        val file = tempFolder.newFile("test2.m4a")
        file.writeBytes(ByteArray(1024))
        val engine = makeMockEngine(capturesBothLegs = true)
        val monitor = RecordingHealthMonitor(engine, file, durationSeconds = 0L)
        val report = monitor.buildReport()
        assertEquals(RecordingQuality.FAILED, report.quality)
    }

    @Test
    fun `mic-only engine yields MIC_ONLY quality even when file exists`() {
        val file = tempFolder.newFile("test3.m4a")
        file.writeBytes(ByteArray(4096))
        val engine = makeMockEngine(capturesBothLegs = false)
        val monitor = RecordingHealthMonitor(engine, file, durationSeconds = 60L)
        val report = monitor.buildReport()
        assertEquals(RecordingQuality.MIC_ONLY, report.quality)
    }

    @Test
    fun `missing file yields EMPTY_FILE quality`() {
        val file = File(tempFolder.root, "nonexistent.m4a")
        val engine = makeMockEngine(capturesBothLegs = true)
        val monitor = RecordingHealthMonitor(engine, file, durationSeconds = 45L)
        val report = monitor.buildReport()
        assertEquals(RecordingQuality.EMPTY_FILE, report.quality)
        assertTrue(report.zeroBytesDetected)
    }
}
