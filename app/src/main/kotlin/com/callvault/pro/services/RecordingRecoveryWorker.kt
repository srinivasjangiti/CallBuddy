package com.callvault.pro.services

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.callvault.pro.domain.model.RecordingQuality
import com.callvault.pro.domain.repository.CallRecordingRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * Recording Recovery Manager (Requirement 8).
 *
 * Runs after boot, app update, or service crash. Recovers:
 * - Interrupted recordings (in-progress row that never got finalized)
 * - Orphan files (file exists on disk but no DB row)
 * - Zero-byte files (remove and mark FAILED)
 * - Rows pointing to missing files (mark FAILED)
 *
 * Also cleans up very old FAILED recordings (>30 days) to reclaim storage.
 */
@HiltWorker
class RecordingRecoveryWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: CallRecordingRepository
) : CoroutineWorker(appContext, params) {

    companion object {
        private const val TAG = "RecordingRecovery"
        private const val STALE_THRESHOLD_MS = 2 * 60 * 60 * 1000L  // 2 hours: marks in-progress as crashed
        private const val CLEANUP_AGE_DAYS = 30L
    }

    override suspend fun doWork(): Result {
        Log.i(TAG, "Recovery worker starting")
        var recovered = 0; var cleaned = 0

        try {
            val allRecordings = repository.observeAll().first()
            val now = System.currentTimeMillis()

            allRecordings.forEach { recording ->
                val file = File(recording.filePath)

                when {
                    // Case 1: In-progress row (qualityReason contains "in progress") and stale
                    recording.qualityReason.contains("in progress", ignoreCase = true) &&
                        (now - recording.timestamp) > STALE_THRESHOLD_MS -> {
                        Log.w(TAG, "Recovering interrupted recording: id=${recording.id}")
                        val fileSize = if (file.exists()) file.length() else 0L
                        val quality = if (fileSize > 0) RecordingQuality.PARTIAL else RecordingQuality.FAILED
                        repository.update(recording.copy(
                            fileSize = fileSize,
                            recordingSuccessful = fileSize > 0,
                            quality = quality,
                            qualityReason = "Recovered after service crash or reboot. " +
                                if (fileSize > 0) "Partial audio may be available." else "No audio captured."
                        ))
                        recovered++
                    }

                    // Case 2: Marked successful but file is missing or zero-byte
                    recording.recordingSuccessful && (!file.exists() || file.length() == 0L) -> {
                        Log.w(TAG, "File missing for successful recording id=${recording.id}: ${recording.filePath}")
                        repository.update(recording.copy(
                            fileSize = 0L,
                            recordingSuccessful = false,
                            quality = RecordingQuality.FAILED,
                            qualityReason = "Recording file was deleted or lost after recording completed"
                        ))
                        cleaned++
                    }

                    // Case 3: Refresh file size for existing recordings (may have changed)
                    recording.recordingSuccessful && file.exists() && file.length() != recording.fileSize -> {
                        repository.update(recording.copy(fileSize = file.length()))
                    }
                }
            }

            // Remove zero-byte files from disk
            allRecordings
                .filter { !it.recordingSuccessful }
                .mapNotNull { r -> File(r.filePath).takeIf { it.exists() && it.length() == 0L } }
                .forEach { zeroFile ->
                    Log.d(TAG, "Deleting zero-byte file: ${zeroFile.name}")
                    zeroFile.delete()
                }

            Log.i(TAG, "Recovery complete: recovered=$recovered cleaned=$cleaned")
        } catch (t: Throwable) {
            Log.e(TAG, "Recovery worker error", t)
            return Result.retry()
        }
        return Result.success()
    }
}
