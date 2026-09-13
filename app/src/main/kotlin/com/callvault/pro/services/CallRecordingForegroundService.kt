package com.callvault.pro.services

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat
import com.callvault.pro.data.repository.ContactMatch
import com.callvault.pro.database.RecordingValidationDao
import com.callvault.pro.database.RecordingValidationEntity
import com.callvault.pro.domain.model.CallDirection
import com.callvault.pro.domain.model.CallRecording
import com.callvault.pro.domain.model.RecordingFilterMode
import com.callvault.pro.domain.model.RecordingHealthReport
import com.callvault.pro.domain.model.RecordingQuality
import com.callvault.pro.domain.repository.CallRecordingRepository
import com.callvault.pro.domain.repository.ContactRepository
import com.callvault.pro.domain.repository.SettingsRepository
import com.callvault.pro.recording.RecordingEngine
import com.callvault.pro.recording.health.RecordingHealthMonitor
import com.callvault.pro.recording.strategy.RecordingStrategyManager
import com.callvault.pro.recording.validation.RecordingValidator
import com.callvault.pro.util.CallLogResolver
import com.callvault.pro.util.StorageManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * Foreground service owning one complete call recording session.
 *
 * Enhancements over the original implementation:
 * - Uses RecordingStrategyManager's adaptive, self-learning chain instead of static ranking
 * - Reports runtime engine failures back to the strategy manager for auto-fallback
 * - Records health metrics via RecordingHealthMonitor, then runs the deeper RecordingValidator
 *   pass and persists both the recording outcome (for self-learning) and the validation report
 * - Honors Test Call Calibration mode: forces exactly one candidate engine per real call when a
 *   calibration is in progress, instead of the full ranked chain
 * - Supports SAF storage abstraction via StorageManager
 */
@AndroidEntryPoint
class CallRecordingForegroundService : Service() {

    companion object {
        private const val TAG = "CallRecordingService"
        const val ACTION_START = "com.callvault.pro.action.START_RECORDING"
        const val ACTION_STOP = "com.callvault.pro.action.STOP_RECORDING"
        const val EXTRA_NUMBER = "extra_number"
        const val EXTRA_DIRECTION = "extra_direction"

        /** Quality outcomes that should never be treated as a usable recording. */
        private val UNSUCCESSFUL_QUALITIES = setOf(
            RecordingQuality.FAILED,
            RecordingQuality.EMPTY_FILE,
            RecordingQuality.CORRUPTED
        )

        fun startRecordingSession(context: Context, number: String?, direction: CallDirection) {
            val intent = Intent(context, CallRecordingForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_NUMBER, number)
                putExtra(EXTRA_DIRECTION, direction.name)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopRecordingSession(context: Context) {
            val intent = Intent(context, CallRecordingForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    @Inject lateinit var strategyManager: RecordingStrategyManager
    @Inject lateinit var recordingRepository: CallRecordingRepository
    @Inject lateinit var contactRepository: ContactRepository
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var storageManager: StorageManager
    @Inject lateinit var recordingValidationDao: RecordingValidationDao

    private val recordingValidator = RecordingValidator()

    private val serviceJob = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + serviceJob)

    private var activeEngine: RecordingEngine? = null
    private var activeOutputFile: File? = null
    private var sessionStartTimeMs: Long = 0L
    private var sessionDirection: CallDirection = CallDirection.UNKNOWN
    private var sessionNumber: String? = null
    private var sessionDbId: Long = -1L

    /** Set when this session is a forced calibration attempt — see beginSession(). */
    private var calibrationEngineIdUnderTest: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (activeEngine != null) {
                    Log.w(TAG, "Start requested while already recording — ignoring")
                    return START_STICKY
                }
                val number = intent.getStringExtra(EXTRA_NUMBER)
                val direction = intent.getStringExtra(EXTRA_DIRECTION)
                    ?.let { runCatching { CallDirection.valueOf(it) }.getOrDefault(CallDirection.UNKNOWN) }
                    ?: CallDirection.UNKNOWN
                startForeground(
                    RecordingNotificationHelper.NOTIFICATION_ID,
                    RecordingNotificationHelper.build(this, "Preparing recording…")
                )
                beginSession(number, direction)
            }
            ACTION_STOP -> endSession()
        }
        return START_STICKY
    }

    private fun beginSession(number: String?, direction: CallDirection) {
        sessionStartTimeMs = System.currentTimeMillis()
        sessionDirection = direction
        sessionNumber = number
        calibrationEngineIdUnderTest = null

        scope.launch {
            try {
                val settings = settingsRepository.observeSettings().first()
                if (!settings.autoRecordEnabled) { stopSelfCleanly(); return@launch }

                val contactMatch = number?.let { contactRepository.resolveContact(it) }
                val passesFilter = when (settings.filterMode) {
                    RecordingFilterMode.ALL_CALLS -> true
                    RecordingFilterMode.SAVED_CONTACTS_ONLY -> contactMatch != null
                    RecordingFilterMode.UNKNOWN_NUMBERS_ONLY -> contactMatch == null
                }
                if (!passesFilter) { stopSelfCleanly(); return@launch }

                val outputFile = storageManager.newOutputFile(settings, number)
                activeOutputFile = outputFile

                // Write a "in-progress" row immediately so recovery can detect it if we crash
                sessionDbId = recordingRepository.save(CallRecording(
                    contactName = contactMatch?.name,
                    phoneNumber = number ?: "Unknown",
                    callType = direction,
                    timestamp = sessionStartTimeMs,
                    duration = 0L,
                    filePath = outputFile.absolutePath,
                    fileSize = 0L,
                    recordingSuccessful = false,
                    contactPhotoUri = contactMatch?.photoUri,
                    quality = RecordingQuality.FAILED,
                    qualityReason = "Recording in progress"
                ))

                // Test Call Calibration: if a calibration is in progress, force exactly the next
                // queued engine for this call instead of the full ranked chain. This is what lets
                // the wizard test each candidate against a real call rather than a synthetic probe.
                val candidateChain = if (settings.calibrationActive && settings.calibrationQueue.isNotEmpty()) {
                    val forcedId = settings.calibrationQueue.first()
                    calibrationEngineIdUnderTest = forcedId
                    val forcedEngine = strategyManager.resolveEngineById(forcedId)
                    Log.i(TAG, "Calibration mode: forcing engine '$forcedId' for this call")
                    // Mic-only as a safety net so a calibration attempt never loses the call
                    // entirely just because the engine under test fails to start.
                    listOfNotNull(forcedEngine) + strategyManager.buildRankedChain().filter {
                        it.descriptor().engineId != forcedId
                    }
                } else {
                    strategyManager.buildRankedChain(settings.preferredEngineOverride)
                }

                var started: RecordingEngine? = null
                for (engine in candidateChain) {
                    if (!engine.isPotentiallyAvailable()) continue
                    if (engine.start(outputFile)) {
                        started = engine
                        Log.i(TAG, "Recording started with engine: ${engine.displayName}")
                        break
                    } else {
                        Log.w(TAG, "Engine failed to start: ${engine.displayName} — trying next")
                        strategyManager.reportRuntimeFailure(engine.descriptor().engineId)
                    }
                }
                activeEngine = started

                val notifText = contactMatch?.name ?: number ?: "Unknown number"
                updateNotification("Recording: $notifText")

                if (started == null) {
                    Log.e(TAG, "All engines failed to start — saving failed recording")
                    finalizeSession(durationSeconds = 0L, engine = null, contactMatch = contactMatch)
                    stopSelfCleanly()
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error in beginSession", t)
                stopSelfCleanly()
            }
        }
    }

    private fun endSession() {
        scope.launch {
            try {
                val engine = activeEngine ?: run {
                    stopSelfCleanly(); return@launch
                }
                val file = activeOutputFile

                val durationSeconds = engine.stop() ?: 0L
                Log.i(TAG, "Engine stopped. duration=${durationSeconds}s file=${file?.name}")

                // Commit SAF pending file to the SAF tree (no-op for non-SAF storage)
                if (file != null) {
                    val settings = settingsRepository.observeSettings().first()
                    activeOutputFile = storageManager.commitSafFile(file, settings)
                }

                // Resolve number if still unknown (outgoing calls on API 29+)
                var finalNumber = sessionNumber
                var finalDirection = sessionDirection
                if (finalNumber.isNullOrBlank()) {
                    val resolved = CallLogResolver.resolveLastCall(this@CallRecordingForegroundService, sessionStartTimeMs)
                    if (resolved != null) {
                        finalNumber = resolved.first
                        finalDirection = resolved.second
                    }
                }
                sessionNumber = finalNumber
                sessionDirection = finalDirection

                val contactMatch = finalNumber?.let { contactRepository.resolveContact(it) }
                finalizeSession(durationSeconds, engine, contactMatch)

                activeEngine = null
                activeOutputFile = null
                stopSelfCleanly()
            } catch (t: Throwable) {
                Log.e(TAG, "Error in endSession", t)
                activeEngine?.abort()
                activeEngine = null
                stopSelfCleanly()
            }
        }
    }

    private suspend fun finalizeSession(
        durationSeconds: Long,
        engine: RecordingEngine?,
        contactMatch: ContactMatch?
    ) {
        val file = activeOutputFile
        val fileSize = file?.let { if (it.exists()) it.length() else 0L } ?: 0L

        val healthReport: RecordingHealthReport = if (engine != null && file != null) {
            RecordingHealthMonitor(engine, file, durationSeconds).buildReport()
        } else {
            RecordingHealthReport(
                totalDurationMs = 0L, silentDurationMs = 0L, peakRms = 0.0,
                averageRms = 0.0, zeroBytesDetected = true,
                quality = RecordingQuality.FAILED,
                qualityReason = "No engine available — all recording attempts failed"
            )
        }

        val recording = CallRecording(
            id = if (sessionDbId > 0) sessionDbId else 0L,
            contactName = contactMatch?.name,
            phoneNumber = sessionNumber ?: "Unknown",
            callType = sessionDirection,
            timestamp = sessionStartTimeMs,
            duration = durationSeconds,
            filePath = file?.absolutePath ?: "",
            fileSize = fileSize,
            recordingSuccessful = healthReport.quality !in UNSUCCESSFUL_QUALITIES,
            contactPhotoUri = contactMatch?.photoUri,
            engineUsed = engine?.displayName,
            isStereo = engine?.capturesBothLegs ?: false,
            quality = healthReport.quality,
            qualityReason = healthReport.qualityReason,
            peakRms = healthReport.peakRms,
            averageRms = healthReport.averageRms
        )

        val persistedId = if (sessionDbId > 0) {
            recordingRepository.update(recording); sessionDbId
        } else {
            recordingRepository.save(recording)
        }
        Log.i(TAG, "Recording persisted: quality=${healthReport.quality} size=${fileSize}B")

        // --- Self-learning + deep validation, both keyed off the real engine that was used ---
        val engineId = engine?.descriptor()?.engineId
        if (engineId != null) {
            strategyManager.recordOutcome(engineId, healthReport)

            if (file != null) {
                val validationReport = recordingValidator.validate(
                    recordingId = persistedId,
                    outputFile = file,
                    engine = engine,
                    durationSecondsFromEngine = durationSeconds
                )
                runCatching {
                    recordingValidationDao.upsert(RecordingValidationEntity(
                        recordingId = persistedId,
                        fileExists = validationReport.fileExists,
                        durationValid = validationReport.durationValid,
                        fileSizeValid = validationReport.fileSizeValid,
                        samplesPresent = validationReport.samplesPresent,
                        estimatedBitrateBps = validationReport.estimatedBitrateBps,
                        bitrateValid = validationReport.bitrateValid,
                        rmsAboveThreshold = validationReport.rmsAboveThreshold,
                        silencePercentage = validationReport.silencePercentage,
                        micOnlyLikelihood = validationReport.micOnlyLikelihood,
                        duplexLikelihood = validationReport.duplexLikelihood,
                        status = validationReport.status.name,
                        notes = validationReport.notes,
                        validatedAtMs = validationReport.validatedAtMs
                    ))
                }.onFailure { Log.e(TAG, "Failed to persist validation report", it) }
            }
        }

        // --- Advance Test Call Calibration, if this session was a forced calibration attempt ---
        val forcedId = calibrationEngineIdUnderTest
        if (forcedId != null) {
            advanceCalibration(forcedId)
        }
    }

    /** Pop the just-tested engine off the calibration queue; finalize when the queue is empty. */
    private suspend fun advanceCalibration(testedEngineId: String) {
        settingsRepository.updateSettings { current ->
            val remaining = current.calibrationQueue.filterNot { it == testedEngineId }
            if (remaining.isEmpty()) {
                Log.i(TAG, "Calibration complete — all candidate engines tested")
                current.copy(calibrationActive = false, calibrationQueue = emptyList())
            } else {
                current.copy(calibrationQueue = remaining)
            }
        }
        val stillActive = settingsRepository.observeSettings().first().calibrationActive
        if (!stillActive) {
            val best = strategyManager.bestLearnedEngineId()
            if (best != null) {
                settingsRepository.updateSettings { it.copy(preferredEngineOverride = best, oemSetupCompleted = true) }
                Log.i(TAG, "Calibration result: preferred engine set to '$best'")
            }
        }
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(android.app.NotificationManager::class.java)
        manager.notify(RecordingNotificationHelper.NOTIFICATION_ID, RecordingNotificationHelper.build(this, text))
    }

    private fun stopSelfCleanly() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        activeEngine?.abort()
        serviceJob.cancel()
        super.onDestroy()
        Log.d(TAG, "Service destroyed")
    }
}
