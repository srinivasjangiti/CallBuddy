package com.callvault.pro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.compose.rememberNavController
import com.callvault.pro.domain.model.AppThemeMode
import com.callvault.pro.domain.repository.SettingsRepository
import com.callvault.pro.presentation.navigation.CallVaultNavGraph
import com.callvault.pro.services.RecordingNotificationHelper
import com.callvault.pro.services.TelephonyCallbackManager
import com.callvault.pro.ui.theme.CallVaultTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var telephonyCallbackManager: TelephonyCallbackManager
    @Inject lateinit var settingsRepository: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RecordingNotificationHelper.createChannel(this)
        telephonyCallbackManager.register()

        setContent {
            val themeMode by settingsRepository.observeSettings()
                .map { it.themeMode }
                .collectAsState(initial = AppThemeMode.SYSTEM)

            CallVaultTheme(themeMode = themeMode) {
                val navController = rememberNavController()
                CallVaultNavGraph(navController = navController)
            }
        }
    }

    override fun onDestroy() {
        telephonyCallbackManager.unregister()
        super.onDestroy()
    }
}
