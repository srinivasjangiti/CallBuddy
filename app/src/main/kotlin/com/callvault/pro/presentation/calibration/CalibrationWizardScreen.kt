package com.callvault.pro.presentation.calibration

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalibrationWizardScreen(
    onBack: () -> Unit,
    viewModel: CalibrationWizardViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Test Call Calibration") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "Back") } }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(Modifier.height(8.dp)) }

            when (state.phase) {
                CalibrationPhase.INTRO -> item { IntroCard(onStart = viewModel::startCalibration) }
                CalibrationPhase.RUNNING -> {
                    item { RunningHeaderCard(state) }
                    items(state.engines.size) { idx ->
                        EngineProgressCard(state.engines[idx], isCurrent = state.engines[idx].engineId ==
                            state.engines.firstOrNull { it.outcome == null }?.engineId)
                    }
                    item {
                        OutlinedButton(onClick = viewModel::cancelCalibration, modifier = Modifier.fillMaxWidth()) {
                            Text("Cancel Calibration")
                        }
                    }
                }
                CalibrationPhase.COMPLETE -> {
                    item { ResultCard(state, onRestart = viewModel::restartCalibration) }
                    items(state.engines.size) { idx -> EngineProgressCard(state.engines[idx], isCurrent = false) }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun IntroCard(onStart: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Icon(Icons.Filled.PhoneInTalk, contentDescription = null, modifier = Modifier.size(32.dp))
            Spacer(Modifier.height(12.dp))
            Text("Find the engine that actually works on your device", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                "The idle probe in Diagnostics is a good estimate, but the only way to truly know " +
                    "which recording method captures both sides of a call on this exact device and " +
                    "ROM build is to test it on a real call.\n\n" +
                    "Here's how it works:\n" +
                    "1. Tap Start below.\n" +
                    "2. Place or receive one short real call (10+ seconds is enough) — talk normally.\n" +
                    "3. Hang up. We'll automatically test the next candidate on your next call.\n" +
                    "4. Repeat until every candidate has been tried.\n" +
                    "5. We'll lock in whichever engine actually performed best.\n\n" +
                    "You can cancel at any point — partial results are still saved.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                Text("Start Calibration")
            }
        }
    }
}

@Composable
private fun RunningHeaderCard(state: CalibrationUiState) {
    val completed = state.totalEngines - state.remainingCount
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    "Calibration in progress — $completed of ${state.totalEngines} tested",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(10.dp))
            if (state.currentEngineName != null) {
                Text(
                    "Next: place a real call now to test \"${state.currentEngineName}\". " +
                        "We'll automatically use it for your very next call.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EngineProgressCard(engine: CalibrationEngineProgress, isCurrent: Boolean) {
    val (icon, tint) = when {
        engine.outcome == null && isCurrent -> Icons.Filled.RadioButtonUnchecked to MaterialTheme.colorScheme.primary
        engine.outcome == null -> Icons.Filled.RadioButtonUnchecked to Color.Gray
        engine.outcome in listOf("SUCCESS", "PARTIAL") -> Icons.Filled.CheckCircle to MaterialTheme.colorScheme.primary
        else -> Icons.Filled.CheckCircle to MaterialTheme.colorScheme.error
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(engine.displayName, style = MaterialTheme.typography.labelMedium)
                Text(
                    engine.outcome?.let { "Result: $it" } ?: if (isCurrent) "Waiting for your test call…" else "Pending",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ResultCard(state: CalibrationUiState, onRestart: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
            Spacer(Modifier.height(12.dp))
            Text("Calibration complete", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            if (state.resultEngineId != null) {
                Text(
                    "Best-performing engine on this device: ${state.engines.firstOrNull { it.engineId == state.resultEngineId }?.displayName ?: state.resultEngineId}",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Confidence: ${state.resultConfidencePct}% — this is now your locked-in engine. " +
                        "It will keep adapting as you take more calls.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text("No engine could be confirmed — all candidates failed. Mic-only fallback remains active.", style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onRestart, modifier = Modifier.fillMaxWidth()) {
                Text("Recalibrate")
            }
        }
    }
}
