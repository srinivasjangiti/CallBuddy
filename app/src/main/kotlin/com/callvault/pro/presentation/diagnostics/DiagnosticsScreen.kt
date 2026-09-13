package com.callvault.pro.presentation.diagnostics

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.callvault.pro.domain.model.CapabilityVerdict

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    onBack: () -> Unit,
    onOpenCalibration: () -> Unit = {},
    viewModel: DiagnosticsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()

    LaunchedEffect(Unit) { viewModel.refreshStaticInfo() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Diagnostics") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "Back") }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }

            // ── Device Info ──────────────────────────────────────────────
            item {
                DiagnosticsSection(title = "Device Information") {
                    val vendor = state.vendor
                    if (vendor != null) {
                        InfoRow("Manufacturer", vendor.manufacturer)
                        InfoRow("Brand / Model", "${vendor.brand} ${vendor.model}")
                        InfoRow("Android", viewModel.androidVersion())
                        if (!vendor.romIdentifier.isNullOrBlank())
                            InfoRow("ROM", vendor.romIdentifier)
                        if (vendor.isKnownRestrictiveOem)
                            WarningChip("Known restrictive OEM — both-side recording may be limited")
                    } else {
                        Text("Loading…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // ── Permissions ──────────────────────────────────────────────
            item {
                DiagnosticsSection(title = "Permissions") {
                    state.permissionStatus.forEach { (perm, granted) ->
                        val label = perm.substringAfterLast(".")
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                            Icon(
                                if (granted) Icons.Filled.CheckCircle else Icons.Filled.Cancel,
                                contentDescription = null,
                                tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            // ── Audio Sources ────────────────────────────────────────────
            item {
                DiagnosticsSection(title = "Available Audio Sources") {
                    Text(state.audioSourcesSummary, style = MaterialTheme.typography.bodySmall)
                }
            }

            // ── Capability Probe ─────────────────────────────────────────
            item {
                DiagnosticsSection(title = "Capability Validation") {
                    if (state.capabilityResults.isEmpty() && !state.isProbing) {
                        Text(
                            "Tap 'Run Probe' to test which audio sources work on this device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { viewModel.runFullCapabilityProbe() },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Run Audio Source Probe") }
                    } else if (state.isProbing) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            Text("Probing audio sources…", style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        state.capabilityResults.forEach { result ->
                            val (color, icon) = when (result.verdict) {
                                CapabilityVerdict.WORKS -> MaterialTheme.colorScheme.primary to Icons.Filled.CheckCircle
                                CapabilityVerdict.SILENT_OUTPUT -> Color(0xFFF59E0B) to Icons.Filled.VolumeOff
                                CapabilityVerdict.PERMISSION_DENIED -> MaterialTheme.colorScheme.error to Icons.Filled.Lock
                                CapabilityVerdict.INIT_FAILED -> MaterialTheme.colorScheme.error to Icons.Filled.Error
                                CapabilityVerdict.NOT_TESTED -> Color.Gray to Icons.Filled.Help
                            }
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.06f))
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                                    Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(result.source.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                        Text(result.verdict.name, style = MaterialTheme.typography.labelSmall, color = color)
                                        Text(result.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        result.measuredRmsDuringProbe?.let {
                                            Text("RMS: ${String.format("%.1f", it)}", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(onClick = { viewModel.runFullCapabilityProbe() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Re-run Probe")
                        }
                    }
                }
            }

            // ── Engine Ranking ───────────────────────────────────────────
            if (state.rankedDescriptors.isNotEmpty()) {
                item {
                    DiagnosticsSection(title = "Engine Ranking") {
                        state.rankedDescriptors.forEachIndexed { idx, desc ->
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (idx == 0) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "${idx + 1}. ${desc.displayName}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Normal,
                                            modifier = Modifier.weight(1f)
                                        )
                                        ConfidenceBadge(desc.confidenceScore)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "Both sides: ${if (desc.capturesBothLegs) "Yes" else "No — mic only"}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        "Limitations: ${desc.expectedLimitations}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (desc.knownFirmwareRestrictions.isNotBlank()) {
                                        Text(
                                            "Firmware: ${desc.knownFirmwareRestrictions}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    DiagnosticsSection(title = "Selected Engine") {
                        val id = state.selectedEngineId
                        val conf = state.selectedEngineConfidence
                        if (id != null) {
                            InfoRow("Engine ID", id)
                            InfoRow("Confidence", "${(conf * 100).toInt()}%")
                            if (conf < 0.50f) {
                                WarningChip("Low confidence — remote party audio may not be captured on this ROM. Run Diagnostics → Make a test call to verify.")
                            }
                        } else {
                            Text("No engine selected yet — run probe above", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            // ── OEM Knowledge Base ───────────────────────────────────────
            if (state.oemRecommendation.isNotBlank()) {
                item {
                    DiagnosticsSection(title = "OEM Knowledge Base") {
                        Text(state.oemRecommendation, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // ── Learned Engine Performance (self-learning) ───────────────
            if (state.learningRows.isNotEmpty()) {
                item {
                    DiagnosticsSection(title = "Learned Engine Performance") {
                        Text(
                            "Confidence adapts as real calls complete — it starts at the OEM " +
                                "prior and shifts toward actual success rate as samples accumulate.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        state.learningRows.forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(row.descriptor.displayName, style = MaterialTheme.typography.labelMedium)
                                    val samples = row.stats?.totalSamples ?: 0
                                    Text(
                                        if (samples == 0) "No real-call data yet — using OEM prior"
                                        else "$samples real calls — last: ${row.stats?.lastOutcome}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                ConfidenceBadge(row.adaptiveConfidence)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { viewModel.resetLearning() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Reset Learned Data")
                        }
                    }
                }
            }

            // ── Latest Recording Validation ───────────────────────────────
            state.latestValidation?.let { v ->
                item {
                    DiagnosticsSection(title = "Latest Recording Validation") {
                        InfoRow("Status", v.status)
                        InfoRow("Duration valid", if (v.durationValid) "Yes" else "No")
                        InfoRow("File size valid", if (v.fileSizeValid) "Yes" else "No")
                        InfoRow("Samples present", if (v.samplesPresent) "Yes" else "No")
                        InfoRow("Bitrate", "${v.estimatedBitrateBps} bps (${if (v.bitrateValid) "ok" else "out of range"})")
                        InfoRow("Silence", "${String.format("%.0f", v.silencePercentage)}%")
                        InfoRow("Duplex likelihood", "${(v.duplexLikelihood * 100).toInt()}%")
                        InfoRow("Mic-only likelihood", "${(v.micOnlyLikelihood * 100).toInt()}%")
                        Spacer(Modifier.height(4.dp))
                        Text(v.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // ── Test Call Calibration ─────────────────────────────────────
            item {
                DiagnosticsSection(title = "Test Call Calibration") {
                    Text(
                        "Run a guided calibration that tests each candidate engine against a real " +
                            "call you place, then locks in whichever one actually performed best on " +
                            "this device — instead of trusting estimates alone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onOpenCalibration, modifier = Modifier.fillMaxWidth()) {
                        Text("Run Test Call Calibration")
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun DiagnosticsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.width(130.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WarningChip(message: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(Icons.Filled.Warning, contentDescription = null,
            tint = Color(0xFFF59E0B), modifier = Modifier.size(16.dp).padding(top = 1.dp))
        Spacer(Modifier.width(6.dp))
        Text(message, style = MaterialTheme.typography.bodySmall, color = Color(0xFFF59E0B))
    }
}

@Composable
private fun ConfidenceBadge(score: Float) {
    val pct = (score * 100).toInt()
    val color = when {
        pct >= 70 -> MaterialTheme.colorScheme.primary
        pct >= 45 -> Color(0xFFF59E0B)
        else -> MaterialTheme.colorScheme.error
    }
    Surface(shape = MaterialTheme.shapes.small, color = color.copy(alpha = 0.15f)) {
        Text(
            "$pct%",
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Bold
        )
    }
}
