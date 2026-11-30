package com.example.audio

import com.example.model.AudioMetrics
import com.example.model.DspParameters

object NativeDspBridge {
    private var libraryLoaded = false

    init {
        try {
            System.loadLibrary("liversp")
            libraryLoaded = true
        } catch (e: UnsatisfiedLinkError) {
            libraryLoaded = false
        }
    }

    fun isNativeLibraryAvailable(): Boolean = libraryLoaded

    fun startEngine(inputDeviceId: Int, outputDeviceId: Int): Boolean {
        if (!libraryLoaded) return false
        return nativeStartEngine(inputDeviceId, outputDeviceId)
    }

    fun stopEngine() {
        if (!libraryLoaded) return
        nativeStopEngine()
    }

    fun updateParameters(params: DspParameters, monitorEnabled: Boolean = false) {
        if (!libraryLoaded) return
        nativeUpdateParameters(
            masterGain = params.masterGain,
            lowDb = params.lowGainDb,
            midDb = params.midGainDb,
            highDb = params.highGainDb,
            reverbMix = params.reverbMix,
            stereoWidth = params.stereoWidth,
            noiseGateEnabled = params.noiseGateEnabled,
            bypass = params.bypass,
            monitorEnabled = monitorEnabled
        )
    }

    fun readMetrics(buffer: FloatArray): AudioMetrics {
        if (!libraryLoaded || buffer.size < 5) {
            return AudioMetrics()
        }
        nativeGetMetrics(buffer)
        return AudioMetrics(
            leftPeak = buffer[0].coerceIn(0f, 1f),
            rightPeak = buffer[1].coerceIn(0f, 1f),
            isEngineRunning = buffer[2] > 0.5f,
            sampleRateHz = buffer[3].toInt().takeIf { it > 0 } ?: 48000,
            xRunCount = buffer[4].toInt().coerceAtLeast(0)
        )
    }

    fun isRunning(): Boolean {
        if (!libraryLoaded) return false
        return nativeIsRunning()
    }

    private external fun nativeStartEngine(inputDeviceId: Int, outputDeviceId: Int): Boolean
    private external fun nativeStopEngine()
    private external fun nativeUpdateParameters(
        masterGain: Float,
        lowDb: Float,
        midDb: Float,
        highDb: Float,
        reverbMix: Float,
        stereoWidth: Float,
        noiseGateEnabled: Boolean,
        bypass: Boolean,
        monitorEnabled: Boolean
    )

    private external fun nativeGetMetrics(outMetrics: FloatArray)
    private external fun nativeIsRunning(): Boolean
}
