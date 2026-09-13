package com.callvault.pro.presentation.oem

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.callvault.pro.domain.repository.SettingsRepository
import com.callvault.pro.recording.capability.VendorDetector
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OemSetupStep(
    val title: String,
    val description: String,
    val settingsPackage: String? = null,
    val settingsActivity: String? = null,
    val deepLinkAction: String? = null,
    val isCompleted: Boolean = false
)

data class OemSetupUiState(
    val deviceName: String = Build.MODEL,
    val steps: List<OemSetupStep> = emptyList(),
    val isXiaomi: Boolean = false,
    val isRealme: Boolean = false,
    val isGeneric: Boolean = false
)

@HiltViewModel
class OemSetupWizardViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(OemSetupUiState())
    val uiState: StateFlow<OemSetupUiState> = _uiState

    init {
        buildSteps()
    }

    private fun buildSteps() {
        val vendor = VendorDetector.detect()
        val mfr = vendor.manufacturer.lowercase()
        val brand = vendor.brand.lowercase()

        val isXiaomi = mfr.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco") || brand.contains("xiaomi")
        val isRealme = mfr.contains("realme") || mfr.contains("oppo") ||
            brand.contains("realme") || brand.contains("oppo")

        val steps = when {
            isXiaomi -> buildXiaomiSteps()
            isRealme -> buildRealmeSteps()
            else -> buildGenericSteps()
        }

        _uiState.value = OemSetupUiState(
            deviceName = "${vendor.manufacturer} ${vendor.model}",
            steps = steps,
            isXiaomi = isXiaomi,
            isRealme = isRealme,
            isGeneric = !isXiaomi && !isRealme
        )
    }

    private fun buildXiaomiSteps(): List<OemSetupStep> = listOf(
        OemSetupStep(
            title = "Enable Auto-Start",
            description = "Open Security app → Manage apps → CallVaultPro → set Auto-start to ON. " +
                "Without this, MIUI's app management may kill the recording service when the screen is off.",
            settingsPackage = "com.miui.securitycenter",
            settingsActivity = "com.miui.permcenter.autostart.AutoStartManagementActivity"
        ),
        OemSetupStep(
            title = "Remove Battery Restrictions",
            description = "Settings → Battery → App battery saver → CallVaultPro → set to 'No restrictions'. " +
                "MIUI's aggressive battery management can kill the foreground service mid-call.",
            settingsPackage = null,
            deepLinkAction = "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"
        ),
        OemSetupStep(
            title = "Disable MIUI Optimization (Optional — improves both-side capture)",
            description = "Settings → Additional Settings → Developer Options → MIUI Optimization → OFF. " +
                "This allows VOICE_COMMUNICATION source to pass through, giving the best chance of " +
                "capturing both call sides. Note: Developer Options must be enabled first " +
                "(tap Build Number 7 times in About Phone).",
            settingsPackage = null,
            deepLinkAction = "android.settings.APPLICATION_DEVELOPMENT_SETTINGS"
        ),
        OemSetupStep(
            title = "Grant 'Other Permissions' → Microphone",
            description = "Security app → Permissions → Microphone → CallVaultPro → Allow always. " +
                "MIUI has an additional permissions layer beyond the standard Android permission system.",
            settingsPackage = "com.miui.securitycenter",
            settingsActivity = null
        )
    )

    private fun buildRealmeSteps(): List<OemSetupStep> = listOf(
        OemSetupStep(
            title = "Enable Auto Launch",
            description = "Settings → App Management → CallVaultPro → Other Permissions → " +
                "Allow Auto Launch → ON. ColorOS may prevent the app from starting when a call " +
                "arrives if Auto Launch is disabled.",
            settingsPackage = "com.coloros.safecenter",
            settingsActivity = "com.coloros.privacypermissionsentry.PermissionTopActivity"
        ),
        OemSetupStep(
            title = "Allow Background Activity",
            description = "Settings → App Management → CallVaultPro → Other Permissions → " +
                "Allow Background Activity → ON. Required for the recording service to remain " +
                "active while the screen is off during a call.",
            settingsPackage = "com.coloros.safecenter",
            settingsActivity = null
        ),
        OemSetupStep(
            title = "Remove Battery Optimisation",
            description = "Settings → Battery → Battery Optimisation → All Apps → CallVaultPro → " +
                "'Don't Optimise'. ColorOS's power management terminates background processes " +
                "aggressively on long calls.",
            settingsPackage = null,
            deepLinkAction = "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"
        )
    )

    private fun buildGenericSteps(): List<OemSetupStep> = listOf(
        OemSetupStep(
            title = "Allow Background Execution",
            description = "Settings → Apps → CallVaultPro → Battery → Unrestricted. " +
                "This ensures the recording service is not killed while a call is in progress.",
            settingsPackage = null,
            deepLinkAction = "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"
        ),
        OemSetupStep(
            title = "Disable Battery Optimisation",
            description = "Settings → Battery → Battery Optimisation → All Apps → CallVaultPro → " +
                "Don't Optimise. Required for reliable background recording.",
            settingsPackage = null,
            deepLinkAction = "android.settings.IGNORE_BATTERY_OPTIMIZATION_SETTINGS"
        )
    )

    fun markStepDone(index: Int) {
        val current = _uiState.value.steps.toMutableList()
        if (index in current.indices) {
            current[index] = current[index].copy(isCompleted = true)
            _uiState.value = _uiState.value.copy(steps = current)
        }
    }

    fun completeSetup() {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(oemSetupCompleted = true) }
        }
    }
}
