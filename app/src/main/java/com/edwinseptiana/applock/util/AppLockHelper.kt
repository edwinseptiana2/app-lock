package com.edwinseptiana.applock.util

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.edwinseptiana.applock.ui.LockScreenActivity

object AppLockHelper {

    private const val TAG = "AppLockHelper"
    private var isLaunching = false
    private val handler = Handler(Looper.getMainLooper())

    fun showLockScreen(context: Context, targetPackage: String) {
        if (isLaunching) return
        isLaunching = true

        val intent = Intent(context, LockScreenActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            putExtra(LockScreenActivity.EXTRA_PACKAGE_NAME, targetPackage)
        }

        // 1. Coba langsung dengan context.startActivity (paling responsif dari Service jika ada izin SYSTEM_ALERT_WINDOW)
        var startedDirectly = false
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                try {
                    val options = ActivityOptions.makeBasic().apply {
                        setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        )
                    }.toBundle()
                    context.startActivity(intent, options)
                    startedDirectly = true
                } catch (_: Throwable) {
                    context.startActivity(intent)
                    startedDirectly = true
                }
            } else {
                context.startActivity(intent)
                startedDirectly = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Direct startActivity failed, falling back to PendingIntent: ${e.message}")
        }

        // 2. Fallback via PendingIntent jika direct start diblokir oleh background start restriction
        if (!startedDirectly) {
            try {
                val optionsBundle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    try {
                        ActivityOptions.makeBasic().apply {
                            setPendingIntentBackgroundActivityStartMode(
                                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                            )
                        }.toBundle()
                    } catch (_: Throwable) {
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
                if (optionsBundle != null) {
                    pendingIntent.send(context, 0, intent, null, null, null, optionsBundle)
                } else {
                    pendingIntent.send()
                }
            } catch (ex: Exception) {
                Log.e(TAG, "PendingIntent send failed", ex)
            }
        }

        handler.postDelayed({
            isLaunching = false
        }, 500)
    }
}
