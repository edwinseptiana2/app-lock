package com.edwinseptiana.applock.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.edwinseptiana.applock.R
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.data.AppLockSession
import com.edwinseptiana.applock.ui.MainActivity
import com.edwinseptiana.applock.util.AppLockHelper
import java.util.Timer
import java.util.TimerTask

/**
 * Foreground Service yang memonitor aplikasi yang sedang berjalan di foreground menggunakan UsageStatsManager.
 */
class AppLockService : Service() {

    companion object {
        private const val CHANNEL_ID = "app_lock_channel"
        private const val NOTIFICATION_ID = 1001
        private const val CHECK_INTERVAL = 200L // Cek setiap 200ms untuk respon lebih cepat
    }

    private var timer: Timer? = null
    private lateinit var preferences: AppLockPreferences
    private var lastForegroundApp: String = ""

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                AppLockSession.lockAll()
                lastForegroundApp = ""
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferences = AppLockPreferences(this)
        createNotificationChannel()

        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        registerReceiver(screenReceiver, filter)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, createNotification())
        startMonitoring()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopMonitoring()
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "App Lock Service",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Menjaga aplikasi tetap terkunci"
            setShowBadge(false)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun createNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("App Lock Aktif")
            .setContentText("Aplikasi Anda sedang dilindungi")
            .setSmallIcon(R.drawable.ic_lock)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun startMonitoring() {
        stopMonitoring()
        timer = Timer()
        timer?.scheduleAtFixedRate(object : TimerTask() {
            override fun run() {
                checkForegroundApp()
            }
        }, 0, CHECK_INTERVAL)
    }

    private fun stopMonitoring() {
        timer?.cancel()
        timer = null
    }

    private fun checkForegroundApp() {
        val foregroundApp = getForegroundApp() ?: return

        // Jangan kunci diri sendiri (MainActivity / LockScreenActivity)
        if (foregroundApp == packageName) return

        // Jika beralih dari aplikasi sebelumnya ke aplikasi lain, kunci kembali aplikasi sebelumnya
        if (lastForegroundApp.isNotEmpty() && lastForegroundApp != packageName && lastForegroundApp != foregroundApp) {
            AppLockSession.lockApp(lastForegroundApp)
        }

        lastForegroundApp = foregroundApp

        if (!preferences.isServiceEnabled() || (!preferences.isPinSet() && !preferences.isPatternSet())) {
            return
        }

        if (preferences.isAppLocked(foregroundApp) && !AppLockSession.isAppUnlocked(foregroundApp)) {
            AppLockHelper.showLockScreen(this, foregroundApp)
        }
    }

    private fun getForegroundApp(): String? {
        val usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val endTime = System.currentTimeMillis()
        val beginTime = endTime - 1000 * 5 // 5 detik terakhir

        val usageEvents = usageStatsManager.queryEvents(beginTime, endTime)
        var lastEvent: UsageEvents.Event? = null

        while (usageEvents.hasNextEvent()) {
            val event = UsageEvents.Event()
            usageEvents.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED || event.eventType == 1) {
                lastEvent = event
            }
        }

        if (lastEvent != null) {
            return lastEvent.packageName
        }

        // Fallback jika queryEvents kosong pada beberapa OEM ROM
        val stats = usageStatsManager.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            beginTime,
            endTime
        )
        return stats?.maxByOrNull { it.lastTimeUsed }?.packageName
    }
}
