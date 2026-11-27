package com.edwinseptiana.applock.ui

import android.content.Intent
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.animation.AnimationUtils
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.edwinseptiana.applock.R
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.data.AppLockSession
import com.edwinseptiana.applock.databinding.ActivityLockScreenBinding

/**
 * Activity layar kunci yang ditampilkan saat pengguna mencoba membuka
 * aplikasi yang dikunci atau membuka aplikasi AppLock sendiri.
 */
class LockScreenActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_IS_SELF_VERIFY = "extra_is_self_verify"
    }

    private lateinit var binding: ActivityLockScreenBinding
    private lateinit var preferences: AppLockPreferences
    private var targetPackage: String = ""
    private var isSelfVerify = false
    private var currentPin = StringBuilder()
    private val maxPinLength = 6
    private var failedAttempts = 0
    private val maxAttempts = 5
    private var isPatternMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLockScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)

        preferences = AppLockPreferences(this)
        targetPackage = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: ""
        isSelfVerify = intent.getBooleanExtra(EXTRA_IS_SELF_VERIFY, false)

        if (targetPackage.isEmpty() && !isSelfVerify) {
            finish()
            return
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                goHome()
            }
        })

        isPatternMode = preferences.getLockType() == "pattern"
        setupUI()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newTarget = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: ""
        isSelfVerify = intent.getBooleanExtra(EXTRA_IS_SELF_VERIFY, false)
        if (newTarget.isEmpty() && !isSelfVerify) {
            finish()
            return
        }
        targetPackage = newTarget
        currentPin.clear()
        failedAttempts = 0
        isPatternMode = preferences.getLockType() == "pattern"
        setupUI()
    }

    private fun setupUI() {
        if (isSelfVerify) {
            binding.tvLockedAppName.text = "Keamanan App Lock"
            binding.imgLockedApp.setImageResource(R.drawable.ic_shield)
        } else {
            try {
                val pm = packageManager
                val appInfo = pm.getApplicationInfo(targetPackage, 0)
                val appName = pm.getApplicationLabel(appInfo).toString()
                val appIcon = pm.getApplicationIcon(appInfo)
                binding.tvLockedAppName.text = appName
                binding.imgLockedApp.setImageDrawable(appIcon)
            } catch (_: Exception) {
                binding.tvLockedAppName.text = "Aplikasi Terkunci"
            }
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
        binding.tvPrompt.text = if (isSelfVerify) "Masukkan PIN untuk membuka App Lock" else "Masukkan PIN untuk membuka"
        currentPin.clear()
        updatePinDots()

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
        binding.tvPromptPattern.text = if (isSelfVerify) "Gambar pola untuk membuka App Lock" else "Gambar pola untuk membuka"
        binding.patternView.clearPattern()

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
        val dots = listOf(
            binding.dot1,
            binding.dot2,
            binding.dot3,
            binding.dot4,
            binding.dot5,
            binding.dot6
        )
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
        if (isSelfVerify) {
            AppLockSession.setSelfUnlocked(true)
            setResult(RESULT_OK)
            finish()
        } else {
            AppLockSession.unlockApp(targetPackage)
            setResult(RESULT_OK)
            finish()
        }
    }

    private fun onUnlockFailed() {
        failedAttempts++
        currentPin.clear()
        updatePinDots()

        val vibrator = getSystemService(Vibrator::class.java)
        vibrator?.vibrate(VibrationEffect.createOneShot(200, VibrationEffect.DEFAULT_AMPLITUDE))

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
        if (isSelfVerify) {
            setResult(RESULT_CANCELED)
            finish()
        } else {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(homeIntent)
            finish()
        }
    }
}
