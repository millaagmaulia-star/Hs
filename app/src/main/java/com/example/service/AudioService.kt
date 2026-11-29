package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.audio.NativeDspBridge
import com.example.audio.SoundcardMonitor
import com.example.data.DspRepository
import com.example.model.AudioMetrics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AudioService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var soundcardMonitor: SoundcardMonitor
    private lateinit var floatingWindowManager: FloatingWindowManager

    private var meterJob: Job? = null
    private val metricsBuffer = FloatArray(5)
    private var lastRoutedInputId = -1
    private var lastRoutedOutputId = -1

    override fun onCreate() {
        super.onCreate()
        DspRepository.init(applicationContext)
        createNotificationChannel()

        soundcardMonitor = SoundcardMonitor(applicationContext)
        floatingWindowManager = FloatingWindowManager(applicationContext) {
            DspRepository.setFloatingVisible(false)
        }

        soundcardMonitor.start()

        serviceScope.launch {
            soundcardMonitor.status.collectLatest { deviceStatus ->
                DspRepository.updateSoundcardStatus(deviceStatus)
                if (NativeDspBridge.isRunning() &&
                    (deviceStatus.inputDeviceId != lastRoutedInputId ||
                        deviceStatus.outputDeviceId != lastRoutedOutputId)
                ) {
                    restartAudioEngine(deviceStatus.inputDeviceId, deviceStatus.outputDeviceId)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_ENGINE -> {
                promoteToForeground()
                val status = soundcardMonitor.status.value
                restartAudioEngine(status.inputDeviceId, status.outputDeviceId)
            }
            ACTION_SHOW_FLOATING -> {
                promoteToForeground()
                if (!NativeDspBridge.isRunning()) {
                    val status = soundcardMonitor.status.value
                    restartAudioEngine(status.inputDeviceId, status.outputDeviceId)
                }
                floatingWindowManager.show()
            }
            ACTION_HIDE_FLOATING -> {
                floatingWindowManager.hide()
            }
            ACTION_STOP_ENGINE, ACTION_STOP_ALL -> {
                floatingWindowManager.hide()
                stopAudioEngine()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        floatingWindowManager.hide()
        stopAudioEngine()
        soundcardMonitor.stop()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun promoteToForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun restartAudioEngine(inputDeviceId: Int, outputDeviceId: Int) {
        serviceScope.launch(Dispatchers.IO) {
            lastRoutedInputId = inputDeviceId
            lastRoutedOutputId = outputDeviceId
            NativeDspBridge.updateParameters(DspRepository.parameters.value)
            val started = NativeDspBridge.startEngine(inputDeviceId, outputDeviceId)
            if (started) {
                startMeterPolling()
            } else {
                DspRepository.updateMetrics(AudioMetrics(isEngineRunning = false))
            }
        }
    }

    private fun stopAudioEngine() {
        meterJob?.cancel()
        meterJob = null
        NativeDspBridge.stopEngine()
        DspRepository.updateMetrics(AudioMetrics(isEngineRunning = false))
    }

    private fun startMeterPolling() {
        if (meterJob?.isActive == true) return
        meterJob = serviceScope.launch(Dispatchers.Default) {
            while (isActive && NativeDspBridge.isRunning()) {
                val snapshot = NativeDspBridge.readMetrics(metricsBuffer)
                DspRepository.updateMetrics(snapshot)
                delay(33L)
            }
            DspRepository.updateMetrics(AudioMetrics(isEngineRunning = false))
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, AudioService::class.java).apply {
            action = ACTION_STOP_ALL
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text_running))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setContentIntent(openPendingIntent)
            .addAction(
                android.R.drawable.ic_media_pause,
                getString(R.string.notification_action_stop),
                stopPendingIntent
            )
            .build()
    }

    companion object {
        const val CHANNEL_ID = "liversp_dsp_channel"
        const val NOTIFICATION_ID = 4801

        const val ACTION_START_ENGINE = "com.example.action.START_ENGINE"
        const val ACTION_STOP_ENGINE = "com.example.action.STOP_ENGINE"
        const val ACTION_SHOW_FLOATING = "com.example.action.SHOW_FLOATING"
        const val ACTION_HIDE_FLOATING = "com.example.action.HIDE_FLOATING"
        const val ACTION_STOP_ALL = "com.example.action.STOP_ALL"

        fun sendAction(context: Context, action: String) {
            val intent = Intent(context, AudioService::class.java).apply {
                this.action = action
            }
            if (action == ACTION_START_ENGINE || action == ACTION_SHOW_FLOATING) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
