package com.callvault.pro.recording.engines

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import com.callvault.pro.domain.model.EngineDescriptor
import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.recording.RecordingEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/**
 * Core recording engine: AudioRecord → MediaCodec (AAC) → MediaMuxer (.m4a).
 *
 * Source-agnostic: caller supplies the AudioSource int. Device-specific engines are thin wrappers
 * that choose the right source and tuning constants. This keeps all encode/mux logic in one place.
 *
 * Thread safety: start/stop called from coroutines on Dispatchers.IO. captureLoop runs its own
 * IO coroutine. @Volatile fields bridge the coroutine boundaries.
 */
class AudioRecordPipelineEngine(
    override val sourceId: RecordingSource,
    private val androidAudioSource: Int,
    override val displayName: String,
    private val sampleRate: Int = 16_000,
    override val capturesBothLegs: Boolean = true,
    private val engineDescriptor: EngineDescriptor? = null
) : RecordingEngine {

    companion object {
        private const val TAG = "AudioRecordPipeline"
        private const val BIT_RATE = 64_000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val RMS_SILENCE_THRESHOLD = 50.0  // empirically calibrated for 16-bit PCM
        private const val MAX_WINDOW_SAMPLES = 3_600     // ~1 hour at 1 sample/sec
        private const val WINDOW_DURATION_NANOS = 1_000_000_000L
    }

    private var audioRecord: AudioRecord? = null
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var muxerTrackIndex = -1
    private var muxerStarted = false
    private var captureJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)
    private var startTimeNanos = 0L

    @Volatile private var running = false

    // Health tracking — written by capture loop, read by health monitor
    val accumulatedRmsSum = AtomicLong(0L)
    val accumulatedSampleCount = AtomicLong(0L)
    val silentFrameCount = AtomicLong(0L)
    val totalFrameCount = AtomicLong(0L)

    // Windowed (~1s) RMS history — used by RecordingValidator to estimate conversational
    // turn-taking patterns (a heuristic signal for duplex vs. single-leg capture, NOT proof of it).
    // Bounded so a long call cannot grow this unboundedly.
    private val windowedRms = java.util.Collections.synchronizedList(mutableListOf<Double>())
    private var windowSumSquares = 0.0
    private var windowSampleCount = 0L
    private var windowStartNanos = 0L

    override fun isPotentiallyAvailable(): Boolean = try {
        AudioRecord.getMinBufferSize(sampleRate, CHANNEL_CONFIG, ENCODING) > 0
    } catch (t: Throwable) { false }

    override fun descriptor(): EngineDescriptor = engineDescriptor ?: EngineDescriptor(
        engineId = sourceId.name,
        displayName = displayName,
        manufacturer = "Generic",
        supportedSources = listOf(sourceId),
        confidenceScore = 0.5f,
        expectedLimitations = "OEM audio policy may silence non-MIC sources",
        knownFirmwareRestrictions = "VOICE_CALL/VOICE_COMMUNICATION blocked on most OEMs post-Android 10",
        capturesBothLegs = capturesBothLegs
    )

    override suspend fun start(outputFile: File): Boolean = withContext(Dispatchers.IO) {
        try {
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, CHANNEL_CONFIG, ENCODING)
            if (minBuf <= 0) return@withContext false
            val bufferSize = minBuf * 4

            audioRecord = AudioRecord(androidAudioSource, sampleRate, CHANNEL_CONFIG, ENCODING, bufferSize)
            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.w(TAG, "$displayName: AudioRecord init failed for source=$androidAudioSource")
                releaseQuiet()
                return@withContext false
            }

            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, bufferSize)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxerStarted = false
            muxerTrackIndex = -1

            // Reset health counters
            accumulatedRmsSum.set(0L)
            accumulatedSampleCount.set(0L)
            silentFrameCount.set(0L)
            totalFrameCount.set(0L)
            windowedRms.clear()
            windowSumSquares = 0.0
            windowSampleCount = 0L
            windowStartNanos = System.nanoTime()

            audioRecord?.startRecording()
            if (audioRecord?.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                Log.w(TAG, "$displayName: startRecording() failed to reach RECORDING state")
                releaseQuiet()
                return@withContext false
            }

            running = true
            startTimeNanos = System.nanoTime()
            captureJob = scope.launch { captureLoop(bufferSize) }
            Log.i(TAG, "$displayName: started recording to ${outputFile.name}")
            true
        } catch (se: SecurityException) {
            Log.e(TAG, "$displayName: RECORD_AUDIO denied", se)
            releaseQuiet()
            false
        } catch (t: Throwable) {
            Log.e(TAG, "$displayName: init failed", t)
            releaseQuiet()
            false
        }
    }

    private suspend fun captureLoop(bufferSize: Int) {
        val pcmBuffer = ByteArray(bufferSize)
        val record = audioRecord ?: return
        val mediaCodec = codec ?: return

        while (running) {
            val read = record.read(pcmBuffer, 0, pcmBuffer.size)
            if (read <= 0) continue

            // RMS calculation for health monitoring
            updateRmsStats(pcmBuffer, read)

            val inIndex = mediaCodec.dequeueInputBuffer(10_000)
            if (inIndex >= 0) {
                val inputBuffer = mediaCodec.getInputBuffer(inIndex)
                inputBuffer?.clear()
                inputBuffer?.put(pcmBuffer, 0, read)
                val presentationUs = (System.nanoTime() - startTimeNanos) / 1000
                mediaCodec.queueInputBuffer(inIndex, 0, read, presentationUs, 0)
            }
            drainEncoder(mediaCodec)
        }

        // EOS signal
        val inIndex = mediaCodec.dequeueInputBuffer(10_000)
        if (inIndex >= 0) {
            mediaCodec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }
        drainEncoder(mediaCodec, drainAll = true)
    }

    private fun updateRmsStats(buffer: ByteArray, count: Int) {
        var sumSquares = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < count) {
            // Little-endian 16-bit PCM
            val sample = (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
            sumSquares += sample.toDouble() * sample.toDouble()
            samples++
            i += 2
        }
        if (samples > 0) {
            val frameRms = sqrt(sumSquares / samples)
            // Accumulate using integer encoding (multiply by 100 to preserve 2 decimal places)
            accumulatedRmsSum.addAndGet((frameRms * 100).toLong())
            accumulatedSampleCount.incrementAndGet()
            totalFrameCount.incrementAndGet()
            if (frameRms < RMS_SILENCE_THRESHOLD) silentFrameCount.incrementAndGet()

            windowSumSquares += sumSquares
            windowSampleCount += samples
            val now = System.nanoTime()
            if (now - windowStartNanos >= WINDOW_DURATION_NANOS) {
                val windowRms = if (windowSampleCount > 0) sqrt(windowSumSquares / windowSampleCount) else 0.0
                synchronized(windowedRms) {
                    if (windowedRms.size < MAX_WINDOW_SAMPLES) windowedRms.add(windowRms)
                }
                windowSumSquares = 0.0
                windowSampleCount = 0L
                windowStartNanos = now
            }
        }
    }

    private fun drainEncoder(mediaCodec: MediaCodec, drainAll: Boolean = false) {
        val bufferInfo = MediaCodec.BufferInfo()
        while (true) {
            val outIndex = mediaCodec.dequeueOutputBuffer(bufferInfo, if (drainAll) 10_000L else 0L)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> { if (!drainAll) return else continue }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val localMuxer = muxer ?: return
                    muxerTrackIndex = localMuxer.addTrack(mediaCodec.outputFormat)
                    localMuxer.start()
                    muxerStarted = true
                }
                outIndex >= 0 -> {
                    val encodedData: ByteBuffer = mediaCodec.getOutputBuffer(outIndex) ?: continue
                    if (bufferInfo.size > 0 && muxerStarted) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        muxer?.writeSampleData(muxerTrackIndex, encodedData, bufferInfo)
                    }
                    mediaCodec.releaseOutputBuffer(outIndex, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    override suspend fun stop(): Long? = withContext(Dispatchers.IO) {
        if (!running) return@withContext null
        val durationSeconds = (System.nanoTime() - startTimeNanos) / 1_000_000_000L
        running = false
        try { audioRecord?.stop() } catch (_: Throwable) {}
        captureJob?.join()
        releaseQuiet()
        Log.i(TAG, "$displayName: stopped, duration=${durationSeconds}s")
        durationSeconds
    }

    override fun abort() {
        running = false
        releaseQuiet()
    }

    private fun releaseQuiet() {
        try { audioRecord?.release() } catch (_: Throwable) {}
        try { codec?.stop() } catch (_: Throwable) {}
        try { codec?.release() } catch (_: Throwable) {}
        try { if (muxerStarted) muxer?.stop() } catch (_: Throwable) {}
        try { muxer?.release() } catch (_: Throwable) {}
        audioRecord = null; codec = null; muxer = null; muxerStarted = false
    }

    /** Short idle-state RMS probe used by the capability detector. */
    suspend fun probeRms(durationMs: Long = 400): Double = withContext(Dispatchers.IO) {
        var probeRecord: AudioRecord? = null
        try {
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, CHANNEL_CONFIG, ENCODING)
            if (minBuf <= 0) return@withContext -1.0
            probeRecord = AudioRecord(androidAudioSource, sampleRate, CHANNEL_CONFIG, ENCODING, minBuf * 2)
            if (probeRecord.state != AudioRecord.STATE_INITIALIZED) return@withContext -1.0
            probeRecord.startRecording()
            val buf = ShortArray(minBuf / 2)
            val deadline = System.currentTimeMillis() + durationMs
            var sumSq = 0.0; var count = 0
            while (System.currentTimeMillis() < deadline) {
                val read = probeRecord.read(buf, 0, buf.size)
                for (i in 0 until read) { sumSq += buf[i].toDouble() * buf[i].toDouble() }
                count += read
            }
            probeRecord.stop()
            if (count == 0) 0.0 else sqrt(sumSq / count)
        } catch (se: SecurityException) { -2.0 }
        catch (t: Throwable) { -1.0 }
        finally { try { probeRecord?.release() } catch (_: Throwable) {} }
    }

    /** Snapshot of current health metrics — safe to call while recording. */
    fun currentHealthSnapshot(): Triple<Double, Double, Double> {
        val count = accumulatedSampleCount.get()
        val avgRms = if (count == 0L) 0.0 else accumulatedRmsSum.get().toDouble() / count / 100.0
        val silentFraction = if (totalFrameCount.get() == 0L) 0.0
            else silentFrameCount.get().toDouble() / totalFrameCount.get()
        return Triple(avgRms, silentFraction, accumulatedRmsSum.get().toDouble() / 100.0)
    }

    /**
     * ~1-second-resolution RMS history for the just-completed (or in-progress) recording.
     * Used by RecordingValidator as one input to its duplex-vs-mic-only heuristic — conversational
     * turn-taking tends to show alternating loud/quiet windows, while a one-sided or silenced feed
     * tends to be flatter. Safe to call after stop() since release() does not clear this list.
     */
    fun windowedRmsHistory(): List<Double> = synchronized(windowedRms) { windowedRms.toList() }
}
