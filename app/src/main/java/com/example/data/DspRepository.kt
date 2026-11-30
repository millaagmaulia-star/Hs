package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.audio.NativeDspBridge
import com.example.model.AudioMetrics
import com.example.model.DspParameters
import com.example.model.DspPreset
import com.example.model.LyricsLine
import com.example.model.LyricsState
import com.example.model.SoundcardStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val Context.dspDataStore: DataStore<Preferences> by preferencesDataStore(name = "liversp_dsp_prefs")

object DspRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var appContext: Context? = null
    private var isInitialized = false
    private var lyricsTickerJob: Job? = null

    private val KEY_MASTER_GAIN = floatPreferencesKey("master_gain")
    private val KEY_LOW_DB = floatPreferencesKey("low_db")
    private val KEY_MID_DB = floatPreferencesKey("mid_db")
    private val KEY_HIGH_DB = floatPreferencesKey("high_db")
    private val KEY_REVERB_MIX = floatPreferencesKey("reverb_mix")
    private val KEY_STEREO_WIDTH = floatPreferencesKey("stereo_width")
    private val KEY_NOISE_GATE = booleanPreferencesKey("noise_gate")
    private val KEY_PRESET = stringPreferencesKey("active_preset")

    private val _parameters = MutableStateFlow(DspPreset.POP_BALLAD.toParameters())
    val parameters: StateFlow<DspParameters> = _parameters.asStateFlow()

    private val _metrics = MutableStateFlow(AudioMetrics())
    val metrics: StateFlow<AudioMetrics> = _metrics.asStateFlow()

    private val _soundcardStatus = MutableStateFlow(SoundcardStatus())
    val soundcardStatus: StateFlow<SoundcardStatus> = _soundcardStatus.asStateFlow()

    private val _isFloatingVisible = MutableStateFlow(false)
    val isFloatingVisible: StateFlow<Boolean> = _isFloatingVisible.asStateFlow()

    private val _lyrics = MutableStateFlow(LyricsState())
    val lyrics: StateFlow<LyricsState> = _lyrics.asStateFlow()

    fun init(context: Context) {
        if (isInitialized) return
        isInitialized = true
        val ctx = context.applicationContext
        appContext = ctx
        scope.launch {
            val prefs = ctx.dspDataStore.data.first()
            val presetName = prefs[KEY_PRESET]
            val preset = DspPreset.entries.firstOrNull { it.name == presetName } ?: DspPreset.POP_BALLAD
            val loaded = DspParameters(
                masterGain = prefs[KEY_MASTER_GAIN] ?: preset.defaultParams.masterGain,
                eq160HzDb = prefs[KEY_LOW_DB] ?: preset.defaultParams.eq160HzDb,
                eq1kHzDb = prefs[KEY_MID_DB] ?: preset.defaultParams.eq1kHzDb,
                eq6_3kHzDb = prefs[KEY_HIGH_DB] ?: preset.defaultParams.eq6_3kHzDb,
                reverbMix = prefs[KEY_REVERB_MIX] ?: preset.defaultParams.reverbMix,
                stereoWidth = prefs[KEY_STEREO_WIDTH] ?: preset.defaultParams.stereoWidth,
                noiseGateEnabled = prefs[KEY_NOISE_GATE] ?: true,
                bypass = false,
                activePreset = preset
            )
            _parameters.value = loaded
            NativeDspBridge.updateParameters(loaded)
        }
    }

    fun applyPreset(preset: DspPreset) {
        val next = preset.toParameters().copy(bypass = _parameters.value.bypass)
        updateParameters(next)
    }

    fun updateParameters(next: DspParameters) {
        val clamped = next.copy(
            masterGain = next.masterGain.coerceIn(0f, 2.0f),
            eq63HzDb = next.eq63HzDb.coerceIn(-12f, 12f),
            eq160HzDb = next.eq160HzDb.coerceIn(-12f, 12f),
            eq400HzDb = next.eq400HzDb.coerceIn(-12f, 12f),
            eq1kHzDb = next.eq1kHzDb.coerceIn(-12f, 12f),
            eq2_5kHzDb = next.eq2_5kHzDb.coerceIn(-12f, 12f),
            eq6_3kHzDb = next.eq6_3kHzDb.coerceIn(-12f, 12f),
            eq16kHzDb = next.eq16kHzDb.coerceIn(-12f, 12f),
            reverbMix = next.reverbMix.coerceIn(0f, 0.85f),

            stereoWidth = next.stereoWidth.coerceIn(1.0f, 1.50f)
        )
        _parameters.value = clamped
        NativeDspBridge.updateParameters(clamped)
        persistParameters(clamped)
    }

    fun toggleBypass() {
        val current = _parameters.value
        updateParameters(current.copy(bypass = !current.bypass))
    }

    fun updateMetrics(metrics: AudioMetrics) {
        _metrics.value = metrics
    }

    fun updateSoundcardStatus(status: SoundcardStatus) {
        _soundcardStatus.value = status
    }

    fun setFloatingVisible(visible: Boolean) {
        _isFloatingVisible.value = visible
    }

    fun loadLyrics(fileName: String, rawContent: String) {
        stopLyricsTicker()
        val parsedLines = parseLyricsContent(rawContent)
        val hasTimestamps = parsedLines.any { it.timestampMs != null }
        _lyrics.value = LyricsState(
            fileName = fileName,
            lines = parsedLines,
            currentIndex = 0,
            isPlaying = false,
            elapsedMs = 0L,
            isSyncedLrc = hasTimestamps
        )
    }

    fun toggleLyricsPlayPause() {
        val current = _lyrics.value
        if (current.lines.isEmpty()) return
        if (current.isPlaying) {
            stopLyricsTicker()
            _lyrics.value = current.copy(isPlaying = false)
        } else {
            _lyrics.value = current.copy(isPlaying = true)
            startLyricsTicker()
        }
    }

    fun nextLyricLine() {
        val current = _lyrics.value
        if (current.lines.isEmpty()) return
        val nextIdx = (current.currentIndex + 1).coerceAtMost(current.lines.lastIndex)
        val nextTs = current.lines[nextIdx].timestampMs ?: current.elapsedMs
        _lyrics.value = current.copy(currentIndex = nextIdx, elapsedMs = nextTs)
    }

    fun previousLyricLine() {
        val current = _lyrics.value
        if (current.lines.isEmpty()) return
        val prevIdx = (current.currentIndex - 1).coerceAtLeast(0)
        val prevTs = current.lines[prevIdx].timestampMs ?: current.elapsedMs
        _lyrics.value = current.copy(currentIndex = prevIdx, elapsedMs = prevTs)
    }

    fun restartLyrics() {
        stopLyricsTicker()
        val current = _lyrics.value
        _lyrics.value = current.copy(currentIndex = 0, elapsedMs = 0L, isPlaying = false)
    }

    private fun startLyricsTicker() {
        stopLyricsTicker()
        lyricsTickerJob = scope.launch {
            var lastTick = System.currentTimeMillis()
            while (isActive && _lyrics.value.isPlaying) {
                delay(150L)
                val now = System.currentTimeMillis()
                val dt = now - lastTick
                lastTick = now

                val state = _lyrics.value
                if (state.lines.isEmpty()) break

                if (state.isSyncedLrc) {
                    val newElapsed = state.elapsedMs + dt
                    var idx = state.currentIndex
                    for (i in state.lines.indices) {
                        val ts = state.lines[i].timestampMs ?: continue
                        if (ts <= newElapsed) {
                            idx = i
                        }
                    }
                    _lyrics.value = state.copy(elapsedMs = newElapsed, currentIndex = idx)
                } else {
                    // For plain .txt lyrics, auto-advance smoothly every 4 seconds when playing
                    val newElapsed = state.elapsedMs + dt
                    val stepIdx = (newElapsed / 4000L).toInt().coerceAtMost(state.lines.lastIndex)
                    _lyrics.value = state.copy(
                        elapsedMs = newElapsed,
                        currentIndex = stepIdx,
                        isPlaying = stepIdx < state.lines.lastIndex
                    )
                }
            }
        }
    }

    private fun stopLyricsTicker() {
        lyricsTickerJob?.cancel()
        lyricsTickerJob = null
    }

    private fun persistParameters(params: DspParameters) {
        val ctx = appContext ?: return
        scope.launch(Dispatchers.IO) {
            ctx.dspDataStore.edit { prefs ->
                prefs[KEY_MASTER_GAIN] = params.masterGain
                prefs[KEY_LOW_DB] = params.lowGainDb
                prefs[KEY_MID_DB] = params.midGainDb
                prefs[KEY_HIGH_DB] = params.highGainDb
                prefs[KEY_REVERB_MIX] = params.reverbMix
                prefs[KEY_STEREO_WIDTH] = params.stereoWidth
                prefs[KEY_NOISE_GATE] = params.noiseGateEnabled
                prefs[KEY_PRESET] = (params.activePreset ?: DspPreset.CUSTOM).name
            }
        }
    }

    private fun parseLyricsContent(raw: String): List<LyricsLine> {
        val lrcRegex = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?](.*)""")
        val result = mutableListOf<LyricsLine>()

        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach

            val matches = lrcRegex.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val textPart = trimmed.replace(Regex("""\[\d{1,2}:\d{2}(?:\.\d{1,3})?]"""), "").trim()
                if (textPart.isNotEmpty()) {
                    matches.forEach { m ->
                        val min = m.groupValues[1].toLongOrNull() ?: 0L
                        val sec = m.groupValues[2].toLongOrNull() ?: 0L
                        val fracRaw = m.groupValues[3]
                        val ms = when (fracRaw.length) {
                            1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                            2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                            3 -> fracRaw.toLongOrNull() ?: 0L
                            else -> 0L
                        }
                        val totalMs = (min * 60_000L) + (sec * 1_000L) + ms
                        result.add(LyricsLine(timestampMs = totalMs, text = textPart))
                    }
                }
            } else if (!trimmed.startsWith("[")) {
                result.add(LyricsLine(timestampMs = null, text = trimmed))
            }
        }

        return if (result.any { it.timestampMs != null }) {
            result.sortedBy { it.timestampMs ?: Long.MAX_VALUE }
        } else {
            result
        }
    }
}
