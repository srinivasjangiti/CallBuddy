package com.callvault.pro.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.callvault.pro.domain.model.AppThemeMode
import com.callvault.pro.domain.model.AudioFormat
import com.callvault.pro.domain.model.RecordingFilterMode
import com.callvault.pro.domain.model.RecordingSettings
import com.callvault.pro.domain.model.StorageLocation
import com.callvault.pro.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "callvault_settings")

@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) : SettingsRepository {

    private object Keys {
        val AUTO_RECORD = booleanPreferencesKey("auto_record_enabled")
        val FILTER_MODE = stringPreferencesKey("filter_mode")
        val AUDIO_FORMAT = stringPreferencesKey("audio_format")
        val STORAGE_LOCATION = stringPreferencesKey("storage_location")
        val SAF_URI = stringPreferencesKey("saf_directory_uri")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ENGINE_OVERRIDE = stringPreferencesKey("engine_override")
        val OEM_SETUP_DONE = booleanPreferencesKey("oem_setup_completed")
        val CALIBRATION_ACTIVE = booleanPreferencesKey("calibration_active")
        val CALIBRATION_QUEUE = stringPreferencesKey("calibration_queue") // comma-joined engine ids
        val CALIBRATION_TOTAL = intPreferencesKey("calibration_total_engines")
    }

    private fun Preferences.toSettings(): RecordingSettings = RecordingSettings(
        autoRecordEnabled = this[Keys.AUTO_RECORD] ?: true,
        filterMode = this[Keys.FILTER_MODE]
            ?.let { runCatching { RecordingFilterMode.valueOf(it) }.getOrNull() }
            ?: RecordingFilterMode.ALL_CALLS,
        audioFormat = this[Keys.AUDIO_FORMAT]
            ?.let { runCatching { AudioFormat.valueOf(it) }.getOrNull() }
            ?: AudioFormat.AAC_M4A,
        storageLocation = this[Keys.STORAGE_LOCATION]
            ?.let { runCatching { StorageLocation.valueOf(it) }.getOrNull() }
            ?: StorageLocation.APP_PRIVATE,
        safDirectoryUri = this[Keys.SAF_URI],
        themeMode = this[Keys.THEME_MODE]
            ?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
            ?: AppThemeMode.SYSTEM,
        preferredEngineOverride = this[Keys.ENGINE_OVERRIDE],
        oemSetupCompleted = this[Keys.OEM_SETUP_DONE] ?: false,
        calibrationActive = this[Keys.CALIBRATION_ACTIVE] ?: false,
        calibrationQueue = this[Keys.CALIBRATION_QUEUE]
            ?.takeIf { it.isNotBlank() }
            ?.split(",")
            ?: emptyList(),
        calibrationTotalEngines = this[Keys.CALIBRATION_TOTAL] ?: 0
    )

    override fun observeSettings(): Flow<RecordingSettings> =
        context.dataStore.data.map { prefs -> prefs.toSettings() }

    override suspend fun updateSettings(transform: (RecordingSettings) -> RecordingSettings) {
        context.dataStore.edit { prefs ->
            val result = transform(prefs.toSettings())

            prefs[Keys.AUTO_RECORD] = result.autoRecordEnabled
            prefs[Keys.FILTER_MODE] = result.filterMode.name
            prefs[Keys.AUDIO_FORMAT] = result.audioFormat.name
            prefs[Keys.STORAGE_LOCATION] = result.storageLocation.name
            prefs[Keys.THEME_MODE] = result.themeMode.name
            prefs[Keys.OEM_SETUP_DONE] = result.oemSetupCompleted
            prefs[Keys.CALIBRATION_ACTIVE] = result.calibrationActive
            prefs[Keys.CALIBRATION_QUEUE] = result.calibrationQueue.joinToString(",")
            prefs[Keys.CALIBRATION_TOTAL] = result.calibrationTotalEngines

            // Nullable fields must be explicitly removed when cleared, otherwise a stale value
            // would survive the next read — this was a latent bug fixed in the hardening pass.
            if (result.safDirectoryUri != null) prefs[Keys.SAF_URI] = result.safDirectoryUri
            else prefs.remove(Keys.SAF_URI)

            if (result.preferredEngineOverride != null) prefs[Keys.ENGINE_OVERRIDE] = result.preferredEngineOverride
            else prefs.remove(Keys.ENGINE_OVERRIDE)
        }
    }
}
