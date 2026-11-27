package com.edwinseptiana.applock.util

import android.app.ActivityOptions
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.edwinseptiana.applock.R
import com.edwinseptiana.applock.ui.LockScreenActivity

object AppLockHelper {

    private const val TAG = "AppLockHelper"
    const val NOTIFICATION_ID_FULLSCREEN = 2002
    private const val CHANNEL_ID_FULLSCREEN = "app_lock_fullscreen_channel"

    private var lastLaunchTime = 0L
    private var lastTargetPackage = ""

    fun showLockScreen(context: Context, targetPackage: String) {
        val now = System.currentTimeMillis()
        if (now - lastLaunchTime < 400L && lastTargetPackage == targetPackage) {
            return
        }
        lastLaunchTime = now
        lastTargetPackage = targetPackage

        Log.d(TAG, "showLockScreen requested for: $targetPackage")

        val intent = Intent(context, LockScreenActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            putExtra(LockScreenActivity.EXTRA_PACKAGE_NAME, targetPackage)
        }

        // Siapkan ActivityOptions untuk Android 14+ (Upside Down Cake / Android 15)
        val optionsBundle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                ActivityOptions.makeBasic().apply {
                    setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                }.toBundle()
            } catch (t: Throwable) {
                null
            }
        } else {
            null
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            100,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // METODE 1: Full-Screen Intent Notification (Paling ampuh di Android 10 - 15 untuk memunculkan Activity dari background)
        try {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (notificationManager != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val channel = NotificationChannel(
                        CHANNEL_ID_FULLSCREEN,
                        "Layar Kunci Aplikasi",
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = "Menampilkan layar kunci saat aplikasi yang dibatasi dibuka"
                        setSound(null, null)
                        enableVibration(false)
                        setShowBadge(false)
                    }
                    notificationManager.createNotificationChannel(channel)
                }

                val notification = NotificationCompat.Builder(context, CHANNEL_ID_FULLSCREEN)
                    .setSmallIcon(R.drawable.ic_lock)
                    .setContentTitle("Aplikasi Terkunci")
                    .setContentText("Masukkan PIN untuk membuka aplikasi")
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setFullScreenIntent(pendingIntent, true)
                    .setAutoCancel(true)
                    .setSilent(true)
                    .build()

                notificationManager.notify(NOTIFICATION_ID_FULLSCREEN, notification)
            }
        } catch (e: Exception) {
            Log.w(TAG, "FullScreenIntent notification failed: ${e.message}")
        }

        // METODE 2: PendingIntent.send() dengan izin Background Activity Start
        try {
            if (optionsBundle != null) {
                pendingIntent.send(context, 0, intent, null, null, null, optionsBundle)
            } else {
                pendingIntent.send()
            }
        } catch (e: Exception) {
            Log.w(TAG, "PendingIntent send failed: ${e.message}")
        }

        // METODE 3: Direct context.startActivity()
        try {
            if (optionsBundle != null) {
                context.startActivity(intent, optionsBundle)
            } else {
                context.startActivity(intent)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Direct startActivity failed: ${e.message}")
        }
    }
}
