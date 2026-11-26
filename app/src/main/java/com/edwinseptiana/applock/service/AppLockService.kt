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
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.edwinseptiana.applock.R
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.ui.LockScreenActivity
import com.edwinseptiana.applock.ui.MainActivity
import java.util.Timer
import java.util.TimerTask

/**
 * Foreground Service yang memonitor aplikasi yang sedang berjalan di foreground.
 * Jika aplikasi yang dikunci terdeteksi, akan menampilkan LockScreenActivity.
 */
class AppLockService : Service() {

    companion object {
        private const val TAG = "AppLockService"
        private const val CHANNEL_ID = "app_lock_channel"
        private const val NOTIFICATION_ID = 1001
        private const val CHECK_INTERVAL = 500L // Cek setiap 500ms

        // Package yang sudah di-unlock dalam sesi ini
        val unlockedApps = mutableSetOf<String>()

        fun clearUnlockedApp(packageName: String) {
            unlockedApps.remove(packageName)
        }

        fun clearAllUnlocked() {
            unlockedApps.clear()
        }
    }

    private var timer: Timer? = null
    private lateinit var preferences: AppLockPreferences
    private var lastForegroundApp: String = ""
    private var isShowingLock = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    // Kunci ulang semua aplikasi saat layar mati
                    clearAllUnlocked()
                    lastForegroundApp = ""
                }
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
        } catch (e: Exception) {
            // Receiver mungkin belum teregistrasi
        }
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

        // Jangan kunci diri sendiri
        if (foregroundApp == packageName) return

        // Jika berpindah dari app yang di-unlock ke app lain, hapus dari unlockedApps
        if (lastForegroundApp.isNotEmpty() && lastForegroundApp != packageName && lastForegroundApp != foregroundApp) {
            unlockedApps.remove(lastForegroundApp)
        }

        // Jika aplikasi sama dengan sebelumnya, tidak perlu cek ulang
        if (foregroundApp == lastForegroundApp) return

        lastForegroundApp = foregroundApp

        if (preferences.isAppLocked(foregroundApp) && !unlockedApps.contains(foregroundApp)) {
            showLockScreen(foregroundApp)
        }
    }

    private fun getForegroundApp(): String? {
        val usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val endTime = System.currentTimeMillis()
        val beginTime = endTime - 1000 * 10 // 10 detik terakhir

        val usageEvents = usageStatsManager.queryEvents(beginTime, endTime)
        var lastEvent: UsageEvents.Event? = null

        while (usageEvents.hasNextEvent()) {
            val event = UsageEvents.Event()
            usageEvents.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                lastEvent = event
            }
        }

        return lastEvent?.packageName
    }

    private fun showLockScreen(packageName: String) {
        if (isShowingLock) return
        isShowingLock = true

        val intent = Intent(this, LockScreenActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(LockScreenActivity.EXTRA_PACKAGE_NAME, packageName)
        }
        startActivity(intent)

        // Reset flag setelah sedikit delay
        android.os.Handler(mainLooper).postDelayed({
            isShowingLock = false
        }, 1000)
    }
}
