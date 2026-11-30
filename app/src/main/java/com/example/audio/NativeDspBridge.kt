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
            eq63HzDb = params.eq63HzDb,
            eq160HzDb = params.eq160HzDb,
            eq400HzDb = params.eq400HzDb,
            eq1kHzDb = params.eq1kHzDb,
            eq2_5kHzDb = params.eq2_5kHzDb,
            eq6_3kHzDb = params.eq6_3kHzDb,
            eq16kHzDb = params.eq16kHzDb,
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
            leftPeak = buffer.get(0).coerceIn(0f, 1f),
            rightPeak = buffer.get(1).coerceIn(0f, 1f),
            isEngineRunning = buffer.get(2) > 0.5f,
            sampleRateHz = buffer.get(3).toInt().takeIf { it > 0 } ?: 48000,
            xRunCount = buffer.get(4).toInt().coerceAtLeast(0)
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
        eq63HzDb: Float,
        eq160HzDb: Float,
        eq400HzDb: Float,
        eq1kHzDb: Float,
        eq2_5kHzDb: Float,
        eq6_3kHzDb: Float,
        eq16kHzDb: Float,
        reverbMix: Float,
        stereoWidth: Float,
        noiseGateEnabled: Boolean,
        bypass: Boolean,
        monitorEnabled: Boolean
    )

    private external fun nativeGetMetrics(outMetrics: FloatArray)
    private external fun nativeIsRunning(): Boolean
}
