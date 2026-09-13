package com.callvault.pro.presentation.recordings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.callvault.pro.domain.model.CallRecording
import com.callvault.pro.domain.repository.CallRecordingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class RecordingsUiState(
    val recordings: List<CallRecording> = emptyList(),
    val isLoading: Boolean = true,
    val searchQuery: String = "",
    val selectedIds: Set<Long> = emptySet(),
    val isMultiSelectMode: Boolean = false
)

@HiltViewModel
class RecordingsViewModel @Inject constructor(
    private val repository: CallRecordingRepository
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _uiState = MutableStateFlow(RecordingsUiState())
    val uiState: StateFlow<RecordingsUiState> = _uiState

    init {
        viewModelScope.launch {
            combine(repository.observeAll(), _searchQuery) { recordings, query ->
                val filtered = if (query.isBlank()) recordings
                else recordings.filter { r ->
                    (r.contactName?.contains(query, ignoreCase = true) == true) ||
                        r.phoneNumber.contains(query)
                }
                Pair(filtered, query)
            }.collectLatest { (filtered, query) ->
                _uiState.value = _uiState.value.copy(
                    recordings = filtered,
                    searchQuery = query,
                    isLoading = false
                )
            }
        }
    }

    fun updateSearch(query: String) {
        _searchQuery.value = query
    }

    fun toggleSelection(id: Long) {
        val current = _uiState.value.selectedIds.toMutableSet()
        if (current.contains(id)) current.remove(id) else current.add(id)
        _uiState.value = _uiState.value.copy(
            selectedIds = current,
            isMultiSelectMode = current.isNotEmpty()
        )
    }

    fun clearSelection() {
        _uiState.value = _uiState.value.copy(selectedIds = emptySet(), isMultiSelectMode = false)
    }

    fun deleteSelected() {
        val ids = _uiState.value.selectedIds
        viewModelScope.launch {
            val toDelete = _uiState.value.recordings.filter { it.id in ids }
            toDelete.forEach { r -> runCatching { File(r.filePath).delete() } }
            repository.deleteAll(toDelete)
            clearSelection()
        }
    }
}
