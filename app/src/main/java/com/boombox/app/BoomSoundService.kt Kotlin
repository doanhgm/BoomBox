package com.boombox.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class BoomSoundService : Service() {

    companion object {
        const val ACTION_START = "com.boombox.app.ACTION_START"
        const val ACTION_UPDATE = "com.boombox.app.ACTION_UPDATE"
        const val ACTION_STOP = "com.boombox.app.ACTION_STOP"
        const val ACTION_TOGGLE = "com.boombox.app.ACTION_TOGGLE"
        const val ACTION_STATE_CHANGED = "com.boombox.app.STATE_CHANGED"
        const val ACTION_AUDIOBOX_DSP = "com.audiobox.app.DSP_STATE"

        private const val CHANNEL_ID = "boombox_dsp_channel"
        private const val NOTIF_ID = 1001

        @Volatile
        var currentStatus: String = "Đang tắt"
            private set

        @Volatile
        var currentHeadphone: Boolean = false
            private set

        @Volatile
        var isRunning: Boolean = false
            private set

        fun startOrUpdate(ctx: Context) {
            val intent = Intent(ctx, BoomSoundService::class.java).setAction(ACTION_UPDATE)
            ContextCompat.startForegroundService(ctx, intent)
        }

        fun stop(ctx: Context) {
            BoomPrefs.setEnabled(ctx, false)
            val intent = Intent(ctx, BoomSoundService::class.java).setAction(ACTION_STOP)
            runCatching { ctx.startService(intent) }
        }

        fun toggle(ctx: Context) {
            val next = !BoomPrefs.isEnabled(ctx)
            BoomPrefs.setEnabled(ctx, next)
            if (next) startOrUpdate(ctx) else stop(ctx)
        }
    }

    private lateinit var engine: BoomSoundEngine
    private lateinit var audioManager: AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var yieldedByAudioBox = false

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshSoon()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshSoon()
        }
    }

    private val audioBoxReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_AUDIOBOX_DSP) {
                yieldedByAudioBox = intent.getBooleanExtra("active", false)
                applyAndNotify()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        engine = BoomSoundEngine(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createChannel()
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)

        val filter = IntentFilter(ACTION_AUDIOBOX_DSP)
        ContextCompat.registerReceiver(this, audioBoxReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                BoomPrefs.setEnabled(this, false)
                shutdownSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE -> {
                val next = !BoomPrefs.isEnabled(this)
                BoomPrefs.setEnabled(this, next)
                if (!next) {
                    shutdownSelf()
                    return START_NOT_STICKY
                }
            }
        }

        if (!BoomPrefs.isEnabled(this)) {
            shutdownSelf()
            return START_NOT_STICKY
        }

        isRunning = true
        val notif = buildNotification("Đang khởi chạy BoomSound...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        applyAndNotify()
        return START_STICKY
    }

    private fun refreshSoon() {
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({ applyAndNotify() }, 250L)
    }

    private fun applyAndNotify() {
        engine.applyFromPrefs(yieldedByAudioBox)
        currentStatus = engine.lastStatus
        currentHeadphone = engine.isHeadphoneActive

        if (BoomPrefs.isEnabled(this)) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(currentStatus))
        }
        broadcastUiSync()
    }

    private fun shutdownSelf() {
        isRunning = false
        engine.release()
        currentStatus = "Đang tắt"
        currentHeadphone = engine.detectHeadphoneConnected()
        broadcastUiSync()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun broadcastUiSync() {
        sendBroadcast(Intent(ACTION_STATE_CHANGED).setPackage(packageName))
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, BoomTileService::class.java)
            )
        }
    }

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_ID,
            "BoomBox DSP",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Duy trì xử lý âm thanh BoomSound toàn hệ thống"
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(status: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BoomSoundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_boombox_notif)
            .setContentTitle("BoomBox • BoomSound BẬT")
            .setContentText(status)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, "Tắt BoomSound", stopIntent)
            .build()
    }

    override fun onDestroy() {
        isRunning = false
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        runCatching { unregisterReceiver(audioBoxReceiver) }
        engine.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            if (BoomPrefs.isAutoBoot(context) && BoomPrefs.isEnabled(context)) {
                BoomSoundService.startOrUpdate(context)
            }
        }
    }
}
// END BoomSoundService
