package com.callvault.pro.recording.capability

import android.os.Build
import com.callvault.pro.domain.model.VendorProfile

/**
 * Derives a VendorProfile from Android build properties.
 * No context required — pure static reflection of system constants.
 */
object VendorDetector {

    private val KNOWN_RESTRICTIVE_OEMS = setOf(
        "xiaomi", "redmi", "poco",
        "realme", "oppo",
        "vivo", "iqoo",
        "huawei", "honor"
    )

    fun detect(): VendorProfile {
        val manufacturer = Build.MANUFACTURER ?: "Unknown"
        val brand = Build.BRAND ?: "Unknown"
        val model = Build.MODEL ?: "Unknown"
        val release = Build.VERSION.RELEASE ?: "Unknown"
        val sdk = Build.VERSION.SDK_INT
        val romIdentifier = detectRomIdentifier(manufacturer, brand)
        val isRestrictive = KNOWN_RESTRICTIVE_OEMS.any { oemKey ->
            manufacturer.lowercase().contains(oemKey) || brand.lowercase().contains(oemKey)
        }

        return VendorProfile(
            manufacturer = manufacturer,
            brand = brand,
            model = model,
            androidVersion = release,
            sdkInt = sdk,
            romIdentifier = romIdentifier,
            isKnownRestrictiveOem = isRestrictive
        )
    }

    private fun detectRomIdentifier(manufacturer: String, brand: String): String? {
        val mfr = manufacturer.lowercase()
        val br = brand.lowercase()
        return when {
            mfr.contains("xiaomi") || br.contains("redmi") || br.contains("poco") -> {
                val miuiVersion = getSystemProperty("ro.miui.ui.version.name")
                    ?: getSystemProperty("ro.miui.version.name")
                if (miuiVersion != null) "MIUI $miuiVersion" else "MIUI (version unknown)"
            }
            mfr.contains("realme") -> {
                val realmeuiVersion = getSystemProperty("ro.build.version.realmeui")
                if (realmeuiVersion != null) "RealmeUI $realmeuiVersion" else "ColorOS (Realme)"
            }
            mfr.contains("oppo") || br.contains("oppo") -> {
                val colorOsVersion = getSystemProperty("ro.build.version.opporom")
                if (colorOsVersion != null) "ColorOS $colorOsVersion" else "ColorOS"
            }
            mfr.contains("samsung") -> {
                val oneUiVersion = getSystemProperty("ro.build.version.oneui")
                if (oneUiVersion != null) "OneUI $oneUiVersion" else "OneUI (Samsung)"
            }
            mfr.contains("huawei") -> "EMUI / HarmonyOS"
            mfr.contains("vivo") -> "FuntouchOS / OriginOS"
            else -> null
        }
    }

    @Suppress("DiscouragedPrivateApi")
    private fun getSystemProperty(key: String): String? = try {
        val clazz = Class.forName("android.os.SystemProperties")
        val method = clazz.getMethod("get", String::class.java)
        val value = method.invoke(null, key) as? String
        value?.takeIf { it.isNotBlank() }
    } catch (_: Throwable) { null }
}
