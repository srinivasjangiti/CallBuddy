package com.callvault.pro.recording.validation

import android.Manifest
import android.media.MediaRecorder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.callvault.pro.domain.model.RecordingQuality
import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.recording.engines.AudioRecordPipelineEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * Exercises the deep validation pipeline against a real recorded file (not a mock), since its
 * core job — opening the container with MediaExtractor — can only be meaningfully verified against
 * actual encoded output.
 */
@RunWith(AndroidJUnit4::class)
class RecordingValidatorTest {

    @get:Rule
    val permissionRule: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun validate_realRecording_detectsReadableContainerWithSamples() = runTest {
        val engine = AudioRecordPipelineEngine(
            sourceId = RecordingSource.AUDIO_RECORD_MIC,
            androidAudioSource = MediaRecorder.AudioSource.MIC,
            displayName = "Validator E2E test",
            capturesBothLegs = false
        )
        val outputFile = tempFolder.newFile("validator_test.m4a")
        assertTrue(engine.start(outputFile))
        Thread.sleep(1500)
        val durationSeconds = engine.stop() ?: 0L

        val report = RecordingValidator().validate(
            recordingId = 1L,
            outputFile = outputFile,
            engine = engine,
            durationSecondsFromEngine = durationSeconds
        )

        assertTrue("File must exist after a real recording", report.fileExists)
        assertTrue("Duration should be valid for a 1.5s recording", report.durationValid)
        assertTrue("Container must have at least one readable audio sample", report.samplesPresent)
        // capturesBothLegs=false on this engine, so duplex likelihood should stay low
        assertTrue("Mic-only-configured engine should have higher mic-only than duplex likelihood",
            report.micOnlyLikelihood >= report.duplexLikelihood)
        assertEquals(RecordingQuality.MIC_ONLY, report.status)
    }

    @Test
    fun validate_missingFile_returnsEmptyFileStatus() = runTest {
        val missing = java.io.File(tempFolder.root, "does_not_exist.m4a")
        val report = RecordingValidator().validate(
            recordingId = 2L,
            outputFile = missing,
            engine = null,
            durationSecondsFromEngine = 0L
        )
        assertFalse(report.fileExists)
        assertEquals(RecordingQuality.EMPTY_FILE, report.status)
        assertFalse(report.allChecksPassed)
    }
}
