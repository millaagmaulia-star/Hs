package com.example.model

enum class DspPreset(
    val displayName: String,
    val subtitle: String,
    val defaultParams: DspParameters
) {
    POP_BALLAD(
        displayName = "Pop/Balada",
        subtitle = "Vokal hangat & ruang lebar",
        defaultParams = DspParameters(
            masterGain = 1.05f,
            lowGainDb = 1.5f,
            midGainDb = 2.0f,
            highGainDb = 3.0f,
            reverbMix = 0.28f,
            stereoWidth = 1.25f,
            noiseGateEnabled = true,
            bypass = false,
            activePreset = null // populated below
        )
    ),
    DANGDUT_KOPLO(
        displayName = "Dangdut/Koplo",
        subtitle = "Bass punchy & cengkok jernih",
        defaultParams = DspParameters(
            masterGain = 1.15f,
            lowGainDb = 4.0f,
            midGainDb = 3.0f,
            highGainDb = 4.5f,
            reverbMix = 0.22f,
            stereoWidth = 1.40f,
            noiseGateEnabled = true,
            bypass = false,
            activePreset = null
        )
    ),
    MC_TALK(
        displayName = "Ngobrol/MC",
        subtitle = "Suara fokus, kering & jelas",
        defaultParams = DspParameters(
            masterGain = 1.10f,
            lowGainDb = -2.0f,
            midGainDb = 3.5f,
            highGainDb = 1.5f,
            reverbMix = 0.0f,
            stereoWidth = 1.0f,
            noiseGateEnabled = true,
            bypass = false,
            activePreset = null
        )
    ),
    CUSTOM(
        displayName = "Kustom",
        subtitle = "Pengaturan manual",
        defaultParams = DspParameters()
    );

    fun toParameters(): DspParameters = defaultParams.copy(activePreset = this)
}

data class DspParameters(
    val masterGain: Float = 1.05f,
    val lowGainDb: Float = 1.5f,
    val midGainDb: Float = 2.0f,
    val highGainDb: Float = 3.0f,
    val reverbMix: Float = 0.28f,
    val stereoWidth: Float = 1.25f,
    val noiseGateEnabled: Boolean = true,
    val bypass: Boolean = false,
    val activePreset: DspPreset? = DspPreset.POP_BALLAD
)

data class AudioMetrics(
    val leftPeak: Float = 0f,
    val rightPeak: Float = 0f,
    val isEngineRunning: Boolean = false,
    val sampleRateHz: Int = 48000,
    val xRunCount: Int = 0
)

data class SoundcardStatus(
    val isExternalConnected: Boolean = false,
    val deviceName: String = "Mikrofon Internal Perangkat",
    val deviceTypeLabel: String = "Internal",
    val inputDeviceId: Int = 0,
    val outputDeviceId: Int = 0
)

data class LyricsLine(
    val timestampMs: Long?,
    val text: String
)

data class LyricsState(
    val fileName: String? = null,
    val lines: List<LyricsLine> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val elapsedMs: Long = 0L,
    val isSyncedLrc: Boolean = false
) {
    val currentLineText: String
        get() = lines.getOrNull(currentIndex)?.text.orEmpty()

    val nextLineText: String
        get() = lines.getOrNull(currentIndex + 1)?.text.orEmpty()
}
