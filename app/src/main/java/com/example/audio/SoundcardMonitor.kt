package com.example.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.example.model.SoundcardStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SoundcardMonitor(context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _status = MutableStateFlow(SoundcardStatus())
    val status: StateFlow<SoundcardStatus> = _status.asStateFlow()

    private val supportedTypes = setOf(
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADSET
    )

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }
    }

    fun start() {
        refreshDevices()
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
    }

    fun stop() {
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
    }

    fun refreshDevices() {
        val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)

        val preferredInput = selectBestExternalDevice(inputs)
        val preferredOutput = selectBestExternalDevice(outputs)

        val primaryDevice = preferredInput ?: preferredOutput
        if (primaryDevice != null) {
            val rawName = primaryDevice.productName?.toString()?.trim().orEmpty()
            val friendlyName = if (rawName.isNotEmpty() && !rawName.equals("Android", ignoreCase = true)) {
                rawName
            } else {
                typeLabel(primaryDevice.type)
            }
            _status.value = SoundcardStatus(
                isExternalConnected = true,
                deviceName = friendlyName,
                deviceTypeLabel = typeLabel(primaryDevice.type),
                inputDeviceId = preferredInput?.id ?: 0,
                outputDeviceId = preferredOutput?.id ?: 0
            )
        } else {
            _status.value = SoundcardStatus(
                isExternalConnected = false,
                deviceName = "Mikrofon Internal Perangkat",
                deviceTypeLabel = "Built-in Audio",
                inputDeviceId = 0,
                outputDeviceId = 0
            )
        }
    }

    private fun selectBestExternalDevice(devices: Array<AudioDeviceInfo>): AudioDeviceInfo? {
        val matching = devices.filter { it.type in supportedTypes }
        return matching.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_DEVICE }
            ?: matching.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_HEADSET }
            ?: matching.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET }
    }

    private fun typeLabel(type: Int): String = when (type) {
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB Soundcard"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB Headset / DAC"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired Headset 3.5mm"
        else -> "External Audio"
    }
}
