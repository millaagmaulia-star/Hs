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

    fun updateLowDb(db: Float) {
        DspRepository.updateParameters(
            parameters.value.copy(lowGainDb = db, activePreset = DspPreset.CUSTOM)
        )
    }

    fun updateMidDb(db: Float) {
        DspRepository.updateParameters(
            parameters.value.copy(midGainDb = db, activePreset = DspPreset.CUSTOM)
        )
    }

    fun updateHighDb(db: Float) {
        DspRepository.updateParameters(
            parameters.value.copy(highGainDb = db, activePreset = DspPreset.CUSTOM)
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
