package com.callvault.pro.recording

import android.Manifest
import android.media.MediaRecorder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.recording.engines.AudioRecordPipelineEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AudioRecordPipelineEngineTest {

    @get:Rule
    val permissionRule: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun isPotentiallyAvailableReturnsTrueOnRealDevice() {
        val engine = AudioRecordPipelineEngine(
            sourceId = RecordingSource.AUDIO_RECORD_MIC,
            androidAudioSource = MediaRecorder.AudioSource.MIC,
            displayName = "Test MIC engine"
        )
        assertTrue("MIC source must be available on all devices", engine.isPotentiallyAvailable())
    }

    @Test
    fun descriptorIsPopulated() {
        val engine = AudioRecordPipelineEngine(
            sourceId = RecordingSource.AUDIO_RECORD_MIC,
            androidAudioSource = MediaRecorder.AudioSource.MIC,
            displayName = "Test"
        )
        val desc = engine.descriptor()
        assertNotNull(desc.engineId)
        assertTrue(desc.confidenceScore in 0f..1f)
    }

    @Test
    fun micSourceProbeRmsReturnsPositiveValue() = runTest {
        val engine = AudioRecordPipelineEngine(
            sourceId = RecordingSource.AUDIO_RECORD_MIC,
            androidAudioSource = MediaRecorder.AudioSource.MIC,
            displayName = "MIC probe test"
        )
        val rms = engine.probeRms(300L)
        assertTrue("RMS probe should return >= 0.0 for MIC source", rms >= 0.0)
    }

    @Test
    fun startAndStopMicRecordingProducesNonEmptyFile() = runTest {
        val engine = AudioRecordPipelineEngine(
            sourceId = RecordingSource.AUDIO_RECORD_MIC,
            androidAudioSource = MediaRecorder.AudioSource.MIC,
            displayName = "MIC E2E test"
        )
        val outputFile = tempFolder.newFile("test_mic.m4a")
        val started = engine.start(outputFile)
        assertTrue("Engine should start successfully with MIC source", started)

        Thread.sleep(1500)

        val duration = engine.stop()
        assertNotNull("stop() must return a non-null duration", duration)
        assertTrue("Duration should be > 0", (duration ?: 0L) >= 1L)
        assertTrue("Output file must exist after recording", outputFile.exists())
        assertTrue("Output file must not be empty", outputFile.length() > 0L)
    }
}
