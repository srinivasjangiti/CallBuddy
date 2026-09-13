package com.callvault.pro.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.media3.common.util.UnstableApi
import com.callvault.pro.presentation.calibration.CalibrationWizardScreen
import com.callvault.pro.presentation.diagnostics.DiagnosticsScreen
import com.callvault.pro.presentation.oem.OemSetupWizardScreen
import com.callvault.pro.presentation.player.PlayerScreen
import com.callvault.pro.presentation.recordings.RecordingsScreen
import com.callvault.pro.presentation.settings.SettingsScreen

sealed class Screen(val route: String) {
    object Recordings : Screen("recordings")
    object Settings : Screen("settings")
    object Diagnostics : Screen("diagnostics")
    object OemSetup : Screen("oem_setup")
    object Calibration : Screen("calibration")
    object Player : Screen("player/{recordingId}") {
        fun createRoute(id: Long) = "player/$id"
    }
}

@OptIn(UnstableApi::class)
@Composable
fun CallVaultNavGraph(navController: NavHostController) {
    NavHost(navController = navController, startDestination = Screen.Recordings.route) {

        composable(Screen.Recordings.route) {
            RecordingsScreen(
                onRecordingClick = { id -> navController.navigate(Screen.Player.createRoute(id)) },
                onOpenSettings = { navController.navigate(Screen.Settings.route) },
                onOpenDiagnostics = { navController.navigate(Screen.Diagnostics.route) },
                onOpenOemSetup = { navController.navigate(Screen.OemSetup.route) }
            )
        }

        composable(Screen.Settings.route) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }

        composable(Screen.Diagnostics.route) {
            DiagnosticsScreen(
                onBack = { navController.popBackStack() },
                onOpenCalibration = { navController.navigate(Screen.Calibration.route) }
            )
        }

        composable(Screen.OemSetup.route) {
            OemSetupWizardScreen(
                onBack = { navController.popBackStack() },
                onComplete = { navController.popBackStack() }
            )
        }

        composable(Screen.Calibration.route) {
            CalibrationWizardScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = Screen.Player.route,
            arguments = listOf(navArgument("recordingId") { type = NavType.LongType })
        ) { backStackEntry ->
            val id = backStackEntry.arguments?.getLong("recordingId") ?: return@composable
            PlayerScreen(
                recordingId = id,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
