package com.callvault.pro.domain.model

/** All audio sources the framework can probe or record from. */
enum class RecordingSource {
    AUDIO_RECORD_VOICE_CALL,
    AUDIO_RECORD_VOICE_COMMUNICATION,
    AUDIO_RECORD_VOICE_RECOGNITION,
    AUDIO_RECORD_MIC
}

enum class CapabilityVerdict {
    WORKS,
    SILENT_OUTPUT,
    PERMISSION_DENIED,
    INIT_FAILED,
    NOT_TESTED
}

/** Result of one audio-source probe for storage in Room and display in Diagnostics. */
data class CapabilityTestResult(
    val source: RecordingSource,
    val verdict: CapabilityVerdict,
    val detail: String,
    val measuredRmsDuringProbe: Double? = null
)

data class VendorProfile(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val romIdentifier: String?,
    val isKnownRestrictiveOem: Boolean
)

/** Complete snapshot of a device validation run, persisted to Room. */
data class DeviceValidationSnapshot(
    val id: Long = 0L,
    val timestampMs: Long,
    val vendor: VendorProfile,
    val probeResults: List<CapabilityTestResult>,
    val selectedEngineId: String?,
    val selectedEngineConfidence: Float
)

/** Structured description of one engine's capabilities and known limits. */
data class EngineDescriptor(
    val engineId: String,
    val displayName: String,
    val manufacturer: String,
    val supportedSources: List<RecordingSource>,
    val confidenceScore: Float,         // 0.0..1.0
    val expectedLimitations: String,
    val knownFirmwareRestrictions: String,
    val capturesBothLegs: Boolean
)
