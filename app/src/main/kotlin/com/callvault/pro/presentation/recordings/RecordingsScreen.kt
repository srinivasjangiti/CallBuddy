package com.callvault.pro.presentation.recordings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.callvault.pro.domain.model.CallDirection
import com.callvault.pro.domain.model.CallRecording
import com.callvault.pro.domain.model.RecordingQuality
import com.callvault.pro.util.FileUtils
import com.callvault.pro.util.PhoneNumberFormatUtils
import com.callvault.pro.util.TimeUtils

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun RecordingsScreen(
    onRecordingClick: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenOemSetup: () -> Unit,
    viewModel: RecordingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            if (state.isMultiSelectMode) {
                TopAppBar(
                    title = { Text("${state.selectedIds.size} selected") },
                    navigationIcon = {
                        IconButton(onClick = { viewModel.clearSelection() }) {
                            Icon(Icons.Filled.Close, "Clear selection")
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.deleteSelected() }) {
                            Icon(Icons.Filled.Delete, "Delete selected")
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text("CallVaultPro") },
                    actions = {
                        IconButton(onClick = onOpenDiagnostics) {
                            Icon(Icons.Filled.BugReport, "Diagnostics")
                        }
                        IconButton(onClick = onOpenOemSetup) {
                            Icon(Icons.Filled.PhoneAndroid, "OEM Setup")
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.Settings, "Settings")
                        }
                    }
                )
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { viewModel.updateSearch(it) },
                placeholder = { Text("Search recordings…") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (state.searchQuery.isNotBlank()) {
                        IconButton(onClick = { viewModel.updateSearch("") }) {
                            Icon(Icons.Filled.Clear, "Clear search")
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                singleLine = true
            )

            when {
                state.isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                state.recordings.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.Voicemail, null, modifier = Modifier.size(64.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(12.dp))
                            Text("No recordings yet", style = MaterialTheme.typography.bodyLarge)
                            Text("Recordings appear here automatically when calls end.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                else -> {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(state.recordings, key = { it.id }) { recording ->
                            RecordingListItem(
                                recording = recording,
                                isSelected = recording.id in state.selectedIds,
                                onClick = {
                                    if (state.isMultiSelectMode) viewModel.toggleSelection(recording.id)
                                    else onRecordingClick(recording.id)
                                },
                                onLongClick = { viewModel.toggleSelection(recording.id) }
                            )
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordingListItem(
    recording: CallRecording,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val qualityColor = when (recording.quality) {
        RecordingQuality.SUCCESS -> MaterialTheme.colorScheme.primary
        RecordingQuality.PARTIAL -> MaterialTheme.colorScheme.tertiary
        RecordingQuality.MIC_ONLY -> MaterialTheme.colorScheme.secondary
        RecordingQuality.EMPTY_FILE -> MaterialTheme.colorScheme.error
        RecordingQuality.CORRUPTED -> MaterialTheme.colorScheme.error
        RecordingQuality.FAILED -> MaterialTheme.colorScheme.error
    }

    Surface(
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        else MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Direction icon
            Icon(
                if (recording.callType == CallDirection.INCOMING) Icons.Filled.CallReceived else Icons.Filled.CallMade,
                contentDescription = recording.callType.name,
                tint = if (recording.callType == CallDirection.INCOMING) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    recording.contactName
                        ?: PhoneNumberFormatUtils.formatForDisplay(recording.phoneNumber),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (recording.contactName != null) {
                    Text(
                        PhoneNumberFormatUtils.formatForDisplay(recording.phoneNumber),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(TimeUtils.formatTimestamp(recording.timestamp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("·", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(TimeUtils.formatDuration(recording.duration),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("·", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(FileUtils.humanReadableSize(recording.fileSize),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(8.dp))
            // Quality indicator
            Surface(shape = MaterialTheme.shapes.extraSmall, color = qualityColor.copy(alpha = 0.15f)) {
                Text(
                    when (recording.quality) {
                        RecordingQuality.SUCCESS -> "✓"
                        RecordingQuality.PARTIAL -> "~"
                        RecordingQuality.MIC_ONLY -> "MIC"
                        RecordingQuality.EMPTY_FILE -> "∅"
                        RecordingQuality.CORRUPTED -> "!"
                        RecordingQuality.FAILED -> "✗"
                    },
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = qualityColor
                )
            }
        }
    }
}
