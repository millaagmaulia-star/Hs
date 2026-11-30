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
            eq63HzDb = 1.0f,
            eq160HzDb = 1.5f,
            eq400HzDb = -0.5f,
            eq1kHzDb = 1.5f,
            eq2_5kHzDb = 2.5f,
            eq6_3kHzDb = 3.0f,
            eq16kHzDb = 2.0f,
            reverbMix = 0.35f,
            stereoWidth = 1.25f,
            noiseGateEnabled = true,
            bypass = false,
            activePreset = null
        )
    ),
    DANGDUT_KOPLO(
        displayName = "Dangdut/Koplo",
        subtitle = "Bass punchy & cengkok jernih",
        defaultParams = DspParameters(
            masterGain = 1.15f,
            eq63HzDb = 4.5f,
            eq160HzDb = 3.0f,
            eq400HzDb = -1.5f,
            eq1kHzDb = 2.0f,
            eq2_5kHzDb = 3.5f,
            eq6_3kHzDb = 4.5f,
            eq16kHzDb = 3.0f,
            reverbMix = 0.28f,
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
            eq63HzDb = -3.0f,
            eq160HzDb = -1.5f,
            eq400HzDb = 0.5f,
            eq1kHzDb = 3.0f,
            eq2_5kHzDb = 3.5f,
            eq6_3kHzDb = 1.5f,
            eq16kHzDb = 0.5f,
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
    val eq63HzDb: Float = 1.0f,
    val eq160HzDb: Float = 1.5f,
    val eq400HzDb: Float = -0.5f,
    val eq1kHzDb: Float = 1.5f,
    val eq2_5kHzDb: Float = 2.5f,
    val eq6_3kHzDb: Float = 3.0f,
    val eq16kHzDb: Float = 2.0f,
    val reverbMix: Float = 0.35f,
    val stereoWidth: Float = 1.25f,
    val noiseGateEnabled: Boolean = true,
    val bypass: Boolean = false,
    val activePreset: DspPreset? = DspPreset.POP_BALLAD
) {
    val lowGainDb: Float get() = eq160HzDb
    val midGainDb: Float get() = eq1kHzDb
    val highGainDb: Float get() = eq6_3kHzDb
}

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
