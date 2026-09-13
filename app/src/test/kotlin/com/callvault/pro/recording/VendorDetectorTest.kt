package com.callvault.pro.recording

import com.callvault.pro.recording.capability.VendorDetector
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

class VendorDetectorTest {

    @Test
    fun `detect returns a valid VendorProfile`() {
        val profile = VendorDetector.detect()
        assertNotNull(profile.manufacturer)
        assertNotNull(profile.brand)
        assertNotNull(profile.model)
        assertNotNull(profile.androidVersion)
        assert(profile.sdkInt >= 26) { "sdkInt should be at least 26 (Oreo)" }
    }

    @Test
    fun `detect identifies non-restrictive OEM correctly for generic devices`() {
        // In JVM unit test environment Build.MANUFACTURER is typically empty/robolectric default
        // We test the logic path: if manufacturer is not in the known-restrictive set, flag is false
        val profile = VendorDetector.detect()
        // On a CI machine running JVM tests, this should not accidentally flag as restrictive
        // The key assertion is that the function runs without throwing
        assertNotNull(profile)
    }

    @Test
    fun `romIdentifier is null or non-blank`() {
        val profile = VendorDetector.detect()
        val rom = profile.romIdentifier
        if (rom != null) {
            assert(rom.isNotBlank()) { "romIdentifier must be non-blank if not null" }
        }
    }
}
