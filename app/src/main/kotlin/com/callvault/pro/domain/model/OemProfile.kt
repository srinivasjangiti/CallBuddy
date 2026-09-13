package com.callvault.pro.domain.model

/**
 * One known firmware behavior note for a specific ROM/version combination.
 * `romVersionPrefix` is matched against [VendorProfile.romIdentifier] using startsWith/contains
 * so a single note can cover a whole major version family (e.g. "MIUI 14", "HyperOS").
 */
data class FirmwareNote(
    val romVersionPrefix: String,
    val issue: String,
    val recommendedSource: RecordingSource
)

/**
 * Static compatibility knowledge for one manufacturer family.
 *
 * This is intentionally NOT a replacement for live probing (DeviceCapabilityDetector) — OEM
 * behavior varies by region, carrier build, and firmware patch level even within one ROM version.
 * It exists to (a) seed sensible defaults before any probe/calibration data exists, and
 * (b) explain *why* a given source is recommended in Diagnostics, so the person reading it
 * understands the reasoning instead of seeing an opaque ranking.
 */
data class OemProfile(
    val key: String,
    val displayName: String,
    val matchManufacturers: List<String>,
    val matchBrands: List<String> = emptyList(),
    val supportedSources: List<RecordingSource>,
    val recommendedSource: RecordingSource,
    val expectedLimitations: String,
    val knownFirmwareBehavior: List<FirmwareNote>,
    val generalNote: String
)
