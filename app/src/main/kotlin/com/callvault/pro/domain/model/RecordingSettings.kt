package com.callvault.pro.domain.model

enum class AudioFormat { AAC_M4A, AMR_WB_3GP, PCM_WAV }

enum class RecordingFilterMode {
    ALL_CALLS,
    SAVED_CONTACTS_ONLY,
    UNKNOWN_NUMBERS_ONLY
}

enum class AppThemeMode { SYSTEM, LIGHT, DARK }

enum class StorageLocation { APP_PRIVATE, PUBLIC_MUSIC_FOLDER, SAF_SELECTED }

data class RecordingSettings(
    val autoRecordEnabled: Boolean = true,
    val filterMode: RecordingFilterMode = RecordingFilterMode.ALL_CALLS,
    val audioFormat: AudioFormat = AudioFormat.AAC_M4A,
    val storageLocation: StorageLocation = StorageLocation.APP_PRIVATE,
    val safDirectoryUri: String? = null,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val preferredEngineOverride: String? = null,
    val oemSetupCompleted: Boolean = false,
    /** True while the Test Call Calibration wizard is actively forcing one engine per real call. */
    val calibrationActive: Boolean = false,
    /** Engine ids still pending a test call, in test order. First element is tested on the next call. */
    val calibrationQueue: List<String> = emptyList(),
    /** Original queue size when calibration started, so the UI can show "testing N of total". */
    val calibrationTotalEngines: Int = 0
)
