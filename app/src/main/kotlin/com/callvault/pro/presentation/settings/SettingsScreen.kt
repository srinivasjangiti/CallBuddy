package com.callvault.pro.presentation.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.callvault.pro.domain.model.AppThemeMode
import com.callvault.pro.domain.model.AudioFormat
import com.callvault.pro.domain.model.RecordingFilterMode
import com.callvault.pro.domain.model.StorageLocation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "Back") } }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            item {
                SectionHeader("Recording")
                SwitchSettingRow(
                    title = "Auto-record all calls",
                    subtitle = "Start recording automatically when a call connects",
                    checked = settings.autoRecordEnabled,
                    onCheckedChange = { viewModel.setAutoRecord(it) }
                )
                HorizontalDivider()
            }

            item {
                SectionHeader("Filter")
                DropdownSettingRow(
                    title = "Record which calls",
                    options = RecordingFilterMode.entries.map { it.name.replace('_', ' ').lowercase().replaceFirstChar { c -> c.uppercase() } },
                    selectedIndex = RecordingFilterMode.entries.indexOf(settings.filterMode),
                    onSelected = { viewModel.setFilterMode(RecordingFilterMode.entries[it]) }
                )
                HorizontalDivider()
            }

            item {
                SectionHeader("Audio Format")
                DropdownSettingRow(
                    title = "Format",
                    options = AudioFormat.entries.map { it.name },
                    selectedIndex = AudioFormat.entries.indexOf(settings.audioFormat),
                    onSelected = { viewModel.setAudioFormat(AudioFormat.entries[it]) }
                )
                HorizontalDivider()
            }

            item {
                SectionHeader("Storage")
                DropdownSettingRow(
                    title = "Save recordings to",
                    options = StorageLocation.entries.map { it.name.replace('_', ' ').lowercase().replaceFirstChar { c -> c.uppercase() } },
                    selectedIndex = StorageLocation.entries.indexOf(settings.storageLocation),
                    onSelected = { viewModel.setStorageLocation(StorageLocation.entries[it]) }
                )
                HorizontalDivider()
            }

            item {
                SectionHeader("Appearance")
                DropdownSettingRow(
                    title = "Theme",
                    options = AppThemeMode.entries.map { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
                    selectedIndex = AppThemeMode.entries.indexOf(settings.themeMode),
                    onSelected = { viewModel.setThemeMode(AppThemeMode.entries[it]) }
                )
                HorizontalDivider()
            }

            item {
                SectionHeader("Advanced")
                if (!settings.preferredEngineOverride.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Engine override", style = MaterialTheme.typography.bodyLarge)
                            Text(settings.preferredEngineOverride ?: "", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { viewModel.setEngineOverride(null) }) { Text("Clear") }
                    }
                } else {
                    ListItem(
                        headlineContent = { Text("Engine override") },
                        supportingContent = { Text("Use Diagnostics screen to select a specific engine") }
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp)
    )
}

@Composable
private fun SwitchSettingRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DropdownSettingRow(title: String, options: List<String>, selectedIndex: Int, onSelected: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Box {
            TextButton(onClick = { expanded = true }) {
                Text(options.getOrElse(selectedIndex) { "—" })
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEachIndexed { index, option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = { onSelected(index); expanded = false }
                    )
                }
            }
        }
    }
}
