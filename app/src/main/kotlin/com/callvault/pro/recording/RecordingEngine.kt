package com.callvault.pro.recording

import com.callvault.pro.domain.model.EngineDescriptor
import com.callvault.pro.domain.model.RecordingSource
import java.io.File

/**
 * Contract every concrete recording strategy must fulfill.
 *
 * Lifecycle:
 *  1. isPotentiallyAvailable()  — cheap static gate
 *  2. descriptor()              — engine metadata for ranking and diagnostics
 *  3. start(outputFile)         — open audio path, begin encoding; false = try next engine
 *  4. stop()                    — finalize container, return duration in seconds
 *  5. abort()                   — emergency teardown
 */
interface RecordingEngine {
    val sourceId: RecordingSource
    val displayName: String
    val capturesBothLegs: Boolean

    fun isPotentiallyAvailable(): Boolean
    fun descriptor(): EngineDescriptor

    suspend fun start(outputFile: File): Boolean
    suspend fun stop(): Long?
    fun abort()
}

class RecordingStartException(message: String, cause: Throwable? = null) : Exception(message, cause)
