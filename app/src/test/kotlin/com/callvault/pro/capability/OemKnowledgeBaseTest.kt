package com.callvault.pro.capability

import com.callvault.pro.domain.model.RecordingSource
import com.callvault.pro.domain.model.VendorProfile
import com.callvault.pro.recording.capability.OemKnowledgeBase
import org.junit.Assert.assertEquals
import org.junit.Test

class OemKnowledgeBaseTest {

    private fun vendor(
        manufacturer: String,
        brand: String = manufacturer,
        rom: String? = null
    ) = VendorProfile(
        manufacturer = manufacturer,
        brand = brand,
        model = "Test Model",
        androidVersion = "14",
        sdkInt = 34,
        romIdentifier = rom,
        isKnownRestrictiveOem = false
    )

    @Test
    fun `xiaomi maps to the HyperOS profile`() {
        val profile = OemKnowledgeBase.profileFor(vendor("Xiaomi", "Redmi"))
        assertEquals("xiaomi_hyperos", profile.key)
    }

    @Test
    fun `realme maps to the ColorOS profile`() {
        val profile = OemKnowledgeBase.profileFor(vendor("realme"))
        assertEquals("realme_oppo_coloros", profile.key)
    }

    @Test
    fun `oppo maps to the same ColorOS profile as realme`() {
        val profile = OemKnowledgeBase.profileFor(vendor("OPPO"))
        assertEquals("realme_oppo_coloros", profile.key)
    }

    @Test
    fun `unknown manufacturer falls back to generic profile`() {
        val profile = OemKnowledgeBase.profileFor(vendor("Google", "Pixel"))
        assertEquals("generic_android", profile.key)
    }

    @Test
    fun `xiaomi recommended source defaults to VOICE_COMMUNICATION with no rom match`() {
        val source = OemKnowledgeBase.recommendedSourceFor(vendor("Xiaomi", "Redmi", rom = null))
        assertEquals(RecordingSource.AUDIO_RECORD_VOICE_COMMUNICATION, source)
    }

    @Test
    fun `MIUI 14 firmware note overrides the general xiaomi recommendation`() {
        val source = OemKnowledgeBase.recommendedSourceFor(vendor("Xiaomi", "Redmi", rom = "MIUI 14.0.2"))
        assertEquals(RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION, source)
    }

    @Test
    fun `realme recommended source is always VOICE_RECOGNITION`() {
        val source = OemKnowledgeBase.recommendedSourceFor(vendor("realme", rom = "ColorOS 12"))
        assertEquals(RecordingSource.AUDIO_RECORD_VOICE_RECOGNITION, source)
    }

    @Test
    fun `generic device recommended source is VOICE_CALL`() {
        val source = OemKnowledgeBase.recommendedSourceFor(vendor("Google", "Pixel"))
        assertEquals(RecordingSource.AUDIO_RECORD_VOICE_CALL, source)
    }

    @Test
    fun `all profiles are reachable from allProfiles`() {
        assertEquals(3, OemKnowledgeBase.allProfiles().size)
    }
}
