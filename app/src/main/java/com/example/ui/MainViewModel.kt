package com.example.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.NativeDspBridge
import com.example.audio.SoundcardMonitor
import com.example.data.DspRepository
import com.example.model.AudioMetrics
import com.example.model.DspParameters
import com.example.model.DspPreset
import com.example.model.LyricsState
import com.example.model.SoundcardStatus
import com.example.service.AudioService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val soundcardMonitor = SoundcardMonitor(application)

    val parameters: StateFlow<DspParameters> = DspRepository.parameters
    val metrics: StateFlow<AudioMetrics> = DspRepository.metrics
    val soundcardStatus: StateFlow<SoundcardStatus> = DspRepository.soundcardStatus
    val isFloatingVisible: StateFlow<Boolean> = DspRepository.isFloatingVisible
    val lyrics: StateFlow<LyricsState> = DspRepository.lyrics

    val isNativeAvailable: Boolean = NativeDspBridge.isNativeLibraryAvailable()

    init {
        DspRepository.init(application)
        soundcardMonitor.start()
        viewModelScope.launch {
            soundcardMonitor.status.collectLatest { status ->
                DspRepository.updateSoundcardStatus(status)
            }
        }
    }

    override fun onCleared() {
        soundcardMonitor.stop()
        super.onCleared()
    }

    fun refreshSoundcards() {
        soundcardMonitor.refreshDevices()
    }

    fun startDspEngine() {
        AudioService.sendAction(getApplication(), AudioService.ACTION_START_ENGINE)
    }

    fun stopDspEngine() {
        AudioService.sendAction(getApplication(), AudioService.ACTION_STOP_ENGINE)
    }

    fun showFloatingWindow() {
        AudioService.sendAction(getApplication(), AudioService.ACTION_SHOW_FLOATING)
    }

    fun hideFloatingWindow() {
        AudioService.sendAction(getApplication(), AudioService.ACTION_HIDE_FLOATING)
    }

    fun applyPreset(preset: DspPreset) {
        DspRepository.applyPreset(preset)
    }

    fun updateMasterGain(gain: Float) {
        DspRepository.updateParameters(
            parameters.value.copy(masterGain = gain, activePreset = DspPreset.CUSTOM)
        )
    }

    fun updateEqBand(bandIndex: Int, db: Float) {
        val cur = parameters.value
        val updated = when (bandIndex) {
            0 -> cur.copy(eq63HzDb = db, activePreset = DspPreset.CUSTOM)
            1 -> cur.copy(eq160HzDb = db, activePreset = DspPreset.CUSTOM)
            2 -> cur.copy(eq400HzDb = db, activePreset = DspPreset.CUSTOM)
            3 -> cur.copy(eq1kHzDb = db, activePreset = DspPreset.CUSTOM)
            4 -> cur.copy(eq2_5kHzDb = db, activePreset = DspPreset.CUSTOM)
            5 -> cur.copy(eq6_3kHzDb = db, activePreset = DspPreset.CUSTOM)
            6 -> cur.copy(eq16kHzDb = db, activePreset = DspPreset.CUSTOM)
            else -> cur
        }
        DspRepository.updateParameters(updated)
    }

    fun resetEqFlat() {
        DspRepository.updateParameters(
            parameters.value.copy(
                eq63HzDb = 0f,
                eq160HzDb = 0f,
                eq400HzDb = 0f,
                eq1kHzDb = 0f,
                eq2_5kHzDb = 0f,
                eq6_3kHzDb = 0f,
                eq16kHzDb = 0f,
                activePreset = DspPreset.CUSTOM
            )
        )
    }

    fun updateReverbMix(mix: Float) {
        DspRepository.updateParameters(
            parameters.value.copy(reverbMix = mix, activePreset = DspPreset.CUSTOM)
        )
    }

    fun updateStereoWidth(width: Float) {
        DspRepository.updateParameters(
            parameters.value.copy(stereoWidth = width, activePreset = DspPreset.CUSTOM)
        )
    }

    fun toggleNoiseGate() {
        val current = parameters.value
        DspRepository.updateParameters(current.copy(noiseGateEnabled = !current.noiseGateEnabled))
    }

    fun toggleBypass() {
        DspRepository.toggleBypass()
    }

    fun loadLyricsFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            val fileName = resolveFileName(uri) ?: "lirik.lrc"
            val content = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (content.isNotBlank()) {
                DspRepository.loadLyrics(fileName, content)
            }
        }
    }

    fun toggleLyricsPlayPause() = DspRepository.toggleLyricsPlayPause()
    fun nextLyricLine() = DspRepository.nextLyricLine()
    fun previousLyricLine() = DspRepository.previousLyricLine()
    fun restartLyrics() = DspRepository.restartLyrics()

    private fun resolveFileName(uri: Uri): String? {
        val resolver = getApplication<Application>().contentResolver
        return resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getString(0)
            } else {
                null
            }
        }
    }
}
