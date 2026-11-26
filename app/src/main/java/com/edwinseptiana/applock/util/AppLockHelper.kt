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

        val optionsBundle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                ActivityOptions.makeBasic().apply {
                    setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                }.toBundle()
            } catch (e: Throwable) {
                null
            }
        } else {
            null
        }

        try {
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
        } catch (e: Exception) {
            try {
                if (optionsBundle != null) {
                    context.startActivity(intent, optionsBundle)
                } else {
                    context.startActivity(intent)
                }
            } catch (ex: Exception) {
                Log.e(TAG, "Error starting LockScreenActivity", ex)
            }
        }

        handler.postDelayed({
            isLaunching = false
        }, 500)
    }
}
