package com.edwinseptiana.applock.ui

import android.content.Intent
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.animation.AnimationUtils
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.edwinseptiana.applock.R
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.databinding.ActivityLockScreenBinding
import com.edwinseptiana.applock.service.AppLockService

/**
 * Activity layar kunci yang ditampilkan saat pengguna mencoba membuka
 * aplikasi yang dikunci. Mendukung PIN dan Pattern lock.
 */
class LockScreenActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
    }

    private lateinit var binding: ActivityLockScreenBinding
    private lateinit var preferences: AppLockPreferences
    private var targetPackage: String = ""
    private var currentPin = StringBuilder()
    private val maxPinLength = 4
    private var failedAttempts = 0
    private val maxAttempts = 5

    // Pattern
    private var patternInput = StringBuilder()
    private var isPatternMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLockScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)

        preferences = AppLockPreferences(this)
        targetPackage = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: ""

        if (targetPackage.isEmpty()) {
            finish()
            return
        }

        isPatternMode = preferences.getLockType() == "pattern"
        setupUI()
    }

    private fun setupUI() {
        // Tampilkan nama aplikasi yang dikunci
        try {
            val pm = packageManager
            val appInfo = pm.getApplicationInfo(targetPackage, 0)
            val appName = pm.getApplicationLabel(appInfo).toString()
            val appIcon = pm.getApplicationIcon(appInfo)
            binding.tvLockedAppName.text = appName
            binding.imgLockedApp.setImageDrawable(appIcon)
        } catch (e: Exception) {
            binding.tvLockedAppName.text = "Aplikasi Terkunci"
        }

        if (isPatternMode) {
            setupPatternMode()
        } else {
            setupPinMode()
        }
    }

    private fun setupPinMode() {
        binding.layoutPin.visibility = android.view.View.VISIBLE
        binding.layoutPattern.visibility = android.view.View.GONE

        binding.tvPrompt.text = "Masukkan PIN untuk membuka"

        // Setup tombol angka
        val buttons = listOf(
            binding.btn0, binding.btn1, binding.btn2, binding.btn3,
            binding.btn4, binding.btn5, binding.btn6, binding.btn7,
            binding.btn8, binding.btn9
        )

        buttons.forEachIndexed { index, button ->
            button.setOnClickListener {
                if (currentPin.length < maxPinLength) {
                    currentPin.append(index)
                    updatePinDots()

                    if (currentPin.length == maxPinLength) {
                        verifyPin()
                    }
                }
            }
        }

        binding.btnDelete.setOnClickListener {
            if (currentPin.isNotEmpty()) {
                currentPin.deleteCharAt(currentPin.length - 1)
                updatePinDots()
            }
        }

        binding.btnCancel.setOnClickListener {
            goHome()
        }
    }

    private fun setupPatternMode() {
        binding.layoutPin.visibility = android.view.View.GONE
        binding.layoutPattern.visibility = android.view.View.VISIBLE

        binding.tvPromptPattern.text = "Gambar pola untuk membuka"

        binding.patternView.setOnPatternCompleteListener { pattern ->
            if (pattern == preferences.getPattern()) {
                onUnlockSuccess()
            } else {
                onUnlockFailed()
                binding.patternView.clearPattern()
            }
        }

        binding.btnCancelPattern.setOnClickListener {
            goHome()
        }
    }

    private fun updatePinDots() {
        val dots = listOf(binding.dot1, binding.dot2, binding.dot3, binding.dot4)
        dots.forEachIndexed { index, view ->
            if (index < currentPin.length) {
                view.setBackgroundResource(R.drawable.dot_filled)
            } else {
                view.setBackgroundResource(R.drawable.dot_empty)
            }
        }
    }

    private fun verifyPin() {
        val savedPin = preferences.getPin()
        if (currentPin.toString() == savedPin) {
            onUnlockSuccess()
        } else {
            onUnlockFailed()
        }
    }

    private fun onUnlockSuccess() {
        AppLockService.unlockedApps.add(targetPackage)
        finish()
    }

    private fun onUnlockFailed() {
        failedAttempts++
        currentPin.clear()
        updatePinDots()

        // Vibrate
        val vibrator = getSystemService(Vibrator::class.java)
        vibrator?.vibrate(VibrationEffect.createOneShot(200, VibrationEffect.DEFAULT_AMPLITUDE))

        // Shake animation
        val shake = AnimationUtils.loadAnimation(this, R.anim.shake)
        if (isPatternMode) {
            binding.layoutPattern.startAnimation(shake)
        } else {
            binding.layoutPinDots.startAnimation(shake)
        }

        if (failedAttempts >= maxAttempts) {
            Toast.makeText(this, "Terlalu banyak percobaan! Coba lagi nanti.", Toast.LENGTH_LONG).show()
            binding.root.postDelayed({ goHome() }, 1500)
        } else {
            val remaining = maxAttempts - failedAttempts
            if (isPatternMode) {
                binding.tvPromptPattern.text = "Pola salah! Sisa $remaining percobaan"
            } else {
                binding.tvPrompt.text = "PIN salah! Sisa $remaining percobaan"
            }
        }
    }

    private fun goHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(homeIntent)
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        goHome()
    }
}
