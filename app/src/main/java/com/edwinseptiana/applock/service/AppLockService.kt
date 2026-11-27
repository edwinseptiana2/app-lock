package com.edwinseptiana.applock.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import androidx.core.app.NotificationCompat
import com.edwinseptiana.applock.R
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.data.AppLockSession
import com.edwinseptiana.applock.ui.MainActivity
import com.edwinseptiana.applock.util.AppLockHelper
import java.util.Timer
import java.util.TimerTask

/**
 * Foreground Service hemat daya yang memonitor aplikasi di foreground dan batas waktu (timeout).
 */
class AppLockService : Service() {

    companion object {
        private const val CHANNEL_ID = "app_lock_channel"
        private const val NOTIFICATION_ID = 1001
        private const val CHECK_INTERVAL = 300L
    }

    private var timer: Timer? = null
    private lateinit var preferences: AppLockPreferences
    private var lastForegroundApp: String = ""

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    AppLockSession.lockAll()
                    lastForegroundApp = ""
                    stopMonitoring()
                }
                Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON -> {
                    startMonitoring()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferences = AppLockPreferences(this)
        createNotificationChannel()

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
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
            description = "Menjaga aplikasi tetap terlindungi"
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
            .setContentText("Aplikasi Anda sedang dilindungi (Hemat Daya)")
            .setSmallIcon(R.drawable.ic_lock)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expectedComponentName = ComponentName(this, AppLockAccessibilityService::class.java)
        val enabledServicesSetting = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val colonSplitter = TextUtils.SimpleStringSplitter(':')
        colonSplitter.setString(enabledServicesSetting)

        while (colonSplitter.hasNext()) {
            val componentNameString = colonSplitter.next()
            val enabledComponent = ComponentName.unflattenFromString(componentNameString)
            if (enabledComponent != null && enabledComponent == expectedComponentName) {
                return true
            }
        }
        return false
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

        // Abaikan paket sistem (SystemUI, Keyboard, Android Framework)
        if (foregroundApp == "com.android.systemui" || foregroundApp == "android" || foregroundApp.contains("inputmethod")) {
            return
        }

        if (lastForegroundApp.isNotEmpty() && lastForegroundApp != foregroundApp) {
            if (lastForegroundApp == packageName) {
                AppLockSession.setSelfUnlocked(false)
            } else {
                val lastTimeout = preferences.getAppTimeout(lastForegroundApp)
                AppLockSession.onAppSwitchedAway(lastForegroundApp, lastTimeout)
            }
        }

        lastForegroundApp = foregroundApp

        if (foregroundApp == packageName) return

        val hasPinOrPattern = preferences.isPinSet() || preferences.isPatternSet()
        if (!hasPinOrPattern) return

        val timeoutMinutes = preferences.getAppTimeout(foregroundApp)
        if (preferences.isAppLocked(foregroundApp) && !AppLockSession.isAppUnlocked(foregroundApp, timeoutMinutes)) {
            AppLockHelper.showLockScreen(this, foregroundApp)
        }
    }

    private fun getForegroundApp(): String? {
        val usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val endTime = System.currentTimeMillis()
        val beginTime = endTime - 1000 * 10

        val usageEvents = usageStatsManager.queryEvents(beginTime, endTime)
        var lastEvent: UsageEvents.Event? = null

        while (usageEvents.hasNextEvent()) {
            val event = UsageEvents.Event()
            usageEvents.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                event.eventType == 1 ||
                event.eventType == 2) {
                lastEvent = event
            }
        }

        if (lastEvent != null) {
            return lastEvent.packageName
        }

        val stats = usageStatsManager.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            endTime - 1000 * 60 * 60,
            endTime
        )
        return stats?.maxByOrNull { it.lastTimeUsed }?.packageName
    }
}
