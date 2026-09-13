package com.callvault.pro.presentation.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.callvault.pro.domain.model.CallRecording
import com.callvault.pro.domain.repository.CallRecordingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class PlayerUiState(
    val recording: CallRecording? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val isBuffering: Boolean = false,
    val error: String? = null
)

@UnstableApi
@HiltViewModel
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: CallRecordingRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState

    private val exoPlayer: ExoPlayer = ExoPlayer.Builder(context).build().also { player ->
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _uiState.value = _uiState.value.copy(isPlaying = isPlaying)
                if (isPlaying) startProgressTicker() else stopProgressTicker()
            }
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> {
                        _uiState.value = _uiState.value.copy(
                            durationMs = player.duration.coerceAtLeast(0L),
                            isBuffering = false
                        )
                    }
                    Player.STATE_BUFFERING -> _uiState.value = _uiState.value.copy(isBuffering = true)
                    Player.STATE_ENDED -> {
                        _uiState.value = _uiState.value.copy(
                            isPlaying = false,
                            positionMs = _uiState.value.durationMs
                        )
                        stopProgressTicker()
                    }
                    else -> {}
                }
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                _uiState.value = _uiState.value.copy(
                    error = "Playback error: ${error.message}",
                    isPlaying = false
                )
            }
        })
    }

    private var progressJob: Job? = null

    fun load(recordingId: Long) {
        viewModelScope.launch {
            val recording = repository.getById(recordingId) ?: return@launch
            _uiState.value = _uiState.value.copy(recording = recording, error = null)
            val file = File(recording.filePath)
            if (!file.exists()) {
                _uiState.value = _uiState.value.copy(error = "Recording file is missing on disk")
                return@launch
            }
            exoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            exoPlayer.prepare()
        }
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    fun seekTo(positionMs: Long) {
        exoPlayer.seekTo(positionMs)
        _uiState.value = _uiState.value.copy(positionMs = positionMs)
    }

    fun skipForward(ms: Long = 10_000L) {
        val target = (exoPlayer.currentPosition + ms).coerceAtMost(exoPlayer.duration)
        seekTo(target)
    }

    fun skipBackward(ms: Long = 10_000L) {
        val target = (exoPlayer.currentPosition - ms).coerceAtLeast(0L)
        seekTo(target)
    }

    fun setSpeed(speed: Float) {
        exoPlayer.setPlaybackSpeed(speed)
        _uiState.value = _uiState.value.copy(speed = speed)
    }

    fun shareIntent(): Intent? {
        val recording = _uiState.value.recording ?: return null
        val file = File(recording.filePath)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(context, "com.callvault.pro.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "audio/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun delete(onDeleted: () -> Unit) {
        val recording = _uiState.value.recording ?: return
        viewModelScope.launch {
            exoPlayer.stop()
            runCatching { File(recording.filePath).delete() }
            repository.delete(recording)
            onDeleted()
        }
    }

    fun rename(newName: String) {
        val recording = _uiState.value.recording ?: return
        viewModelScope.launch {
            val updated = recording.copy(contactName = newName)
            repository.update(updated)
            _uiState.value = _uiState.value.copy(recording = updated)
        }
    }

    private fun startProgressTicker() {
        stopProgressTicker()
        progressJob = viewModelScope.launch {
            while (exoPlayer.isPlaying) {
                _uiState.value = _uiState.value.copy(positionMs = exoPlayer.currentPosition)
                delay(200L)
            }
        }
    }

    private fun stopProgressTicker() { progressJob?.cancel(); progressJob = null }

    override fun onCleared() {
        stopProgressTicker()
        exoPlayer.release()
        super.onCleared()
    }
}
