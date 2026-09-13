package com.callvault.pro.recording.capability

import com.callvault.pro.domain.model.FirmwareNote
import com.callvault.pro.domain.model.OemProfile
import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.domain.model.VendorProfile

/**
 * Static knowledge layer: Manufacturer → ROM → known issues → recommended engine → expected result.
 *
 * This is the "OEM Knowledge Database" called for in the production hardening review: a structured
 * lookup that explains *why* an engine is recommended for a given device, rather than a flat list of
 * vendor-detected strings. [RecordingStrategyManager] uses this as a cold-start prior; once
 * [com.callvault.pro.database.EngineStatsDao] has runtime samples for this exact device, the learned
 * confidence in [com.callvault.pro.recording.strategy.EngineConfidenceCalculator] takes over.
 *
 * Adding support for a new OEM/ROM means adding one [OemProfile] here — no other code changes.
 */
object OemKnowledgeBase {

    private val XIAOMI_HYPEROS = OemProfile(
        key = "xiaomi_hyperos",
        displayName = "Xiaomi / Redmi / POCO — HyperOS",
        matchManufacturers = listOf("xiaomi"),
        matchBrands = listOf("redmi", "poco", "xiaomi"),
        supportedSources = listOf(
            RecordingSource.AUDIO_RECORD_VOICE_COMMUNICATION,
            RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION,
            RecordingSource.AUDIO_RECORD_MIC
        ),
        recommendedSource = RecordingSource.AUDIO_RECORD_VOICE_COMMUNICATION,
        expectedLimitations = "VOICE_CALL is blocked at the HAL level on all known HyperOS builds. " +
            "VOICE_COMMUNICATION requires MIUI/HyperOS Optimization disabled in Developer Options to " +
            "pass call audio through; with it left on, expect SILENT_OUTPUT and an automatic fallback " +
            "to VOICE_RECOGNITION.",
        knownFirmwareBehavior = listOf(
            FirmwareNote(
                romVersionPrefix = "HyperOS",
                issue = "VOICE_CALL blocked unconditionally",
                recommendedSource = RecordingSource.AUDIO_RECORD_VOICE_COMMUNICATION
            ),
            FirmwareNote(
                romVersionPrefix = "MIUI 14",
                issue = "System call recorder holds the audio source exclusively on some builds; " +
                    "a parallel AudioRecord fails silently (RECORDSTATE_STOPPED)",
                recommendedSource = RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION
            ),
            FirmwareNote(
                romVersionPrefix = "MIUI 13",
                issue = "VOICE_COMMUNICATION passes through only with MIUI Optimization OFF",
                recommendedSource = RecordingSource.AUDIO_RECORD_VOICE_COMMUNICATION
            )
        ),
        generalNote = "Run the OEM setup wizard to disable MIUI/HyperOS Optimization — this single " +
            "toggle is the biggest swing factor in both-leg capture quality on Xiaomi devices."
    )

    private val REALME_OPPO_COLOROS = OemProfile(
        key = "realme_oppo_coloros",
        displayName = "Realme / Oppo — ColorOS",
        matchManufacturers = listOf("realme", "oppo"),
        matchBrands = listOf("realme", "oppo"),
        supportedSources = listOf(
            RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION,
            RecordingSource.AUDIO_RECORD_MIC
        ),
        recommendedSource = RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION,
        expectedLimitations = "ColorOS's audio policy HAL mutes VOICE_CALL and VOICE_COMMUNICATION for " +
            "every third-party app uniformly — this is not version or toggle dependent, unlike MIUI. " +
            "VOICE_RECOGNITION is left open because assistant frameworks depend on it.",
        knownFirmwareBehavior = listOf(
            FirmwareNote(
                romVersionPrefix = "ColorOS 12",
                issue = "VOICE_CALL / VOICE_COMMUNICATION return all-zero PCM (HAL-level mute)",
                recommendedSource = RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION
            ),
            FirmwareNote(
                romVersionPrefix = "ColorOS 11",
                issue = "Same HAL-level mute as ColorOS 12",
                recommendedSource = RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION
            )
        ),
        generalNote = "No developer-option workaround exists on ColorOS the way MIUI Optimization works " +
            "on Xiaomi — the VOICE_RECOGNITION bypass is the only reliable path."
    )

    private val GENERIC_ANDROID = OemProfile(
        key = "generic_android",
        displayName = "Generic Android / AOSP-derived",
        matchManufacturers = emptyList(),
        supportedSources = listOf(
            RecordingSource.AUDIO_RECORD_VOICE_CALL,
            RecordingSource.AUDIO_RECORD_VOICE_COMMUNICATION,
            RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION,
            RecordingSource.AUDIO_RECORD_MIC
        ),
        recommendedSource = RecordingSource.AUDIO_RECORD_VOICE_CALL,
        expectedLimitations = "Behavior is unpredictable across the wider Android ecosystem. Devices " +
            "running close to AOSP (Pixel, some Samsung One UI builds, Android One) may allow VOICE_CALL; " +
            "most other OEM skins silently block it post-Android 10. Always trust the live probe over " +
            "this prior on unknown devices.",
        knownFirmwareBehavior = emptyList(),
        generalNote = "Run a full capability probe immediately on first launch for any device not " +
            "covered by a vendor-specific profile."
    )

    private val ALL_PROFILES = listOf(XIAOMI_HYPEROS, REALME_OPPO_COLOROS, GENERIC_ANDROID)

    /** Resolve the best-matching profile for a detected vendor. Always returns a profile (generic as fallback). */
    fun profileFor(vendor: VendorProfile): OemProfile {
        val mfr = vendor.manufacturer.lowercase()
        val brand = vendor.brand.lowercase()
        return ALL_PROFILES.firstOrNull { profile ->
            profile.matchManufacturers.any { mfr.contains(it) } ||
                profile.matchBrands.any { brand.contains(it) }
        } ?: GENERIC_ANDROID
    }

    /**
     * Recommended source for this exact vendor+ROM, factoring in any version-specific firmware note.
     * Falls back to the profile's general recommendation when no specific note matches.
     */
    fun recommendedSourceFor(vendor: VendorProfile): RecordingSource {
        val profile = profileFor(vendor)
        val rom = vendor.romIdentifier
        if (rom != null) {
            val matchedNote = profile.knownFirmwareBehavior.firstOrNull { note ->
                rom.contains(note.romVersionPrefix, ignoreCase = true)
            }
            if (matchedNote != null) return matchedNote.recommendedSource
        }
        return profile.recommendedSource
    }

    fun allProfiles(): List<OemProfile> = ALL_PROFILES
}
