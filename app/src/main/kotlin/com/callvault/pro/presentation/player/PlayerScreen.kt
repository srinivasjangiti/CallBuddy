package com.callvault.pro.presentation.player

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.media3.common.util.UnstableApi
import com.callvault.pro.domain.model.RecordingQuality
import com.callvault.pro.util.PhoneNumberFormatUtils
import com.callvault.pro.util.TimeUtils

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun PlayerScreen(
    recordingId: Long,
    onBack: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    LaunchedEffect(recordingId) { viewModel.load(recordingId) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(state.recording?.contactName
                        ?: state.recording?.phoneNumber?.let { PhoneNumberFormatUtils.formatForDisplay(it) }
                        ?: "Playback")
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = {
                        viewModel.shareIntent()?.let { intent ->
                            context.startActivity(android.content.Intent.createChooser(intent, "Share recording"))
                        }
                    }) { Icon(Icons.Filled.Share, contentDescription = "Share") }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            state.error?.let { errorMsg ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text(
                        errorMsg,
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                Spacer(Modifier.height(16.dp))
            }

            state.recording?.let { rec ->
                // Quality badge
                val (badgeColor, badgeLabel) = when (rec.quality) {
                    RecordingQuality.SUCCESS -> MaterialTheme.colorScheme.primary to "Both sides captured"
                    RecordingQuality.PARTIAL -> MaterialTheme.colorScheme.tertiary to "Partial capture"
                    RecordingQuality.MIC_ONLY -> MaterialTheme.colorScheme.secondary to "Mic only"
                    RecordingQuality.EMPTY_FILE -> MaterialTheme.colorScheme.error to "Empty file"
                    RecordingQuality.CORRUPTED -> MaterialTheme.colorScheme.error to "File corrupted"
                    RecordingQuality.FAILED -> MaterialTheme.colorScheme.error to "Recording failed"
                }
                AssistChip(
                    onClick = {},
                    label = { Text(badgeLabel, style = MaterialTheme.typography.labelSmall) },
                    colors = AssistChipDefaults.assistChipColors(containerColor = badgeColor.copy(alpha = 0.1f))
                )

                Spacer(Modifier.height(8.dp))
                Text(PhoneNumberFormatUtils.formatForDisplay(rec.phoneNumber), style = MaterialTheme.typography.bodyMedium)
                Text(TimeUtils.formatTimestamp(rec.timestamp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { showRenameDialog = true }) { Text("Rename") }
                Spacer(Modifier.height(24.dp))
            }

            // Seek slider
            val duration = state.durationMs.toFloat().coerceAtLeast(1f)
            Slider(
                value = state.positionMs.toFloat().coerceIn(0f, duration),
                onValueChange = { viewModel.seekTo(it.toLong()) },
                valueRange = 0f..duration,
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(TimeUtils.formatDuration(state.positionMs / 1000))
                Text(TimeUtils.formatDuration(state.durationMs / 1000))
            }

            Spacer(Modifier.height(24.dp))

            if (state.isBuffering) {
                CircularProgressIndicator(modifier = Modifier.size(48.dp))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    IconButton(onClick = { viewModel.skipBackward() }) {
                        Icon(Icons.Filled.Replay10, contentDescription = "Back 10s", modifier = Modifier.size(36.dp))
                    }
                    FilledIconButton(onClick = { viewModel.togglePlayPause() }, modifier = Modifier.size(64.dp)) {
                        Icon(
                            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(36.dp)
                        )
                    }
                    IconButton(onClick = { viewModel.skipForward() }) {
                        Icon(Icons.Filled.Forward10, contentDescription = "Forward 10s", modifier = Modifier.size(36.dp))
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            Text("Playback speed", style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.5f, 1.0f, 1.5f, 2.0f).forEach { speed ->
                    FilterChip(
                        selected = state.speed == speed,
                        onClick = { viewModel.setSpeed(speed) },
                        label = { Text("${speed}x") }
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete recording?") },
            text = { Text("This action cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { showDeleteConfirm = false; viewModel.delete(onBack) }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
        )
    }

    if (showRenameDialog) {
        var text by remember { mutableStateOf(state.recording?.contactName ?: "") }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text("Display name") }) },
            confirmButton = { TextButton(onClick = { viewModel.rename(text); showRenameDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") } }
        )
    }
}
