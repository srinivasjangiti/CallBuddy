package com.callvault.pro.presentation.oem

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OemSetupWizardScreen(
    onBack: () -> Unit,
    onComplete: () -> Unit,
    viewModel: OemSetupWizardViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Device Setup") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "Back") } }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(Modifier.height(8.dp)) }

            item {
                Text(
                    "Required OEM settings for reliable call recording on ${state.deviceName}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
            }

            state.steps.forEachIndexed { index, step ->
                item {
                    SetupStepCard(
                        step = step,
                        stepNumber = index + 1,
                        onOpenSettings = { packageId, activityClass ->
                            openOemSetting(context, packageId, activityClass)
                        },
                        onMarkDone = { viewModel.markStepDone(index) }
                    )
                }
            }

            item {
                val allDone = state.steps.all { it.isCompleted }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { viewModel.completeSetup(); onComplete() },
                    enabled = allDone,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (allDone) "Setup Complete — Start Recording" else "Complete all steps above to continue")
                }

                if (!allDone) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = { viewModel.completeSetup(); onComplete() },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Skip — recording may not capture both sides") }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SetupStepCard(
    step: OemSetupStep,
    stepNumber: Int,
    onOpenSettings: (String?, String?) -> Unit,
    onMarkDone: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (step.isCompleted) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (step.isCompleted) MaterialTheme.colorScheme.primary else Color.Gray,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Step $stepNumber: ${step.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(8.dp))
            Text(step.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (step.settingsPackage != null || step.deepLinkAction != null) {
                    OutlinedButton(
                        onClick = { onOpenSettings(step.settingsPackage, step.settingsActivity) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Open Settings") }
                }
                if (!step.isCompleted) {
                    FilledTonalButton(onClick = onMarkDone, modifier = Modifier.weight(1f)) {
                        Text("Mark as Done")
                    }
                }
            }
        }
    }
}

private fun openOemSetting(context: Context, packageId: String?, activityClass: String?) {
    try {
        when {
            packageId != null && activityClass != null -> {
                val intent = Intent().apply {
                    component = ComponentName(packageId, activityClass)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
            packageId != null -> {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageId")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
            else -> {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:com.callvault.pro")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        }
    } catch (t: Throwable) {
        // If the specific screen doesn't exist on this ROM, fall back to app settings
        try {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:com.callvault.pro")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        } catch (_: Throwable) {}
    }
}
