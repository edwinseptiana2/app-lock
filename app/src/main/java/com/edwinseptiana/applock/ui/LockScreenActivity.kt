package com.edwinseptiana.applock.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.LayoutInflater
import android.view.View
import android.view.animation.AnimationUtils
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.edwinseptiana.applock.R
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.data.AppLockSession
import com.edwinseptiana.applock.databinding.ActivityLockScreenBinding
import com.edwinseptiana.applock.util.IntruderCaptureHelper
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.Executor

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

    private lateinit var executor: Executor
    private lateinit var biometricPrompt: BiometricPrompt
    private lateinit var promptInfo: BiometricPrompt.PromptInfo

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLockScreenBinding.inflate(layoutInflater)
        setContentView(binding.root)

        preferences = AppLockPreferences(this)
        targetPackage = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: ""
        isSelfVerify = intent.getBooleanExtra(EXTRA_IS_SELF_VERIFY, false)

        dismissFullScreenNotification()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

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
        setupBiometric()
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
        dismissFullScreenNotification()
        currentPin.clear()
        failedAttempts = 0
        isPatternMode = preferences.getLockType() == "pattern"
        setupBiometric()
        setupUI()
    }

    private fun setupBiometric() {
        executor = ContextCompat.getMainExecutor(this)
        biometricPrompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                onUnlockSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                // Jika user batal menempelkan sidik jari, tetap di layar PIN
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                onUnlockFailed()
            }
        })

        promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Buka dengan Sidik Jari")
            .setSubtitle("Sentuh sensor sidik jari untuk membuka")
            .setNegativeButtonText("Gunakan ${if (isPatternMode) "Pola" else "PIN"}")
            .build()
    }

    private fun tryAuthenticateBiometric() {
        val biometricManager = BiometricManager.from(this)
        val canAuth = biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
        if (canAuth == BiometricManager.BIOMETRIC_SUCCESS && preferences.isBiometricEnabled()) {
            biometricPrompt.authenticate(promptInfo)
        }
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

        binding.btnForgotPassword.setOnClickListener {
            showForgotPasswordDialog()
        }

        val biometricManager = BiometricManager.from(this)
        val canAuth = biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
        if (canAuth == BiometricManager.BIOMETRIC_SUCCESS && preferences.isBiometricEnabled()) {
            binding.btnFingerprint.visibility = View.VISIBLE
            binding.btnFingerprint.setOnClickListener {
                tryAuthenticateBiometric()
            }
            // Otomatis tawarkan sidik jari saat pertama muncul
            tryAuthenticateBiometric()
        } else {
            binding.btnFingerprint.visibility = View.GONE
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

        binding.btnForgotPasswordPattern.setOnClickListener {
            showForgotPasswordDialog()
        }

        val biometricManager = BiometricManager.from(this)
        val canAuth = biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
        if (canAuth == BiometricManager.BIOMETRIC_SUCCESS && preferences.isBiometricEnabled()) {
            binding.btnFingerprintPattern.visibility = View.VISIBLE
            binding.btnFingerprintPattern.setOnClickListener {
                tryAuthenticateBiometric()
            }
            tryAuthenticateBiometric()
        } else {
            binding.btnFingerprintPattern.visibility = View.GONE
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

        // Pemicu Foto Penyusup jika fitur aktif dan salah minimal 2 kali
        if (preferences.isIntruderSelfieEnabled() && failedAttempts >= 2) {
            val appLabel = if (isSelfVerify) "AppLock" else binding.tvLockedAppName.text.toString()
            IntruderCaptureHelper.captureFrontPhoto(this, appLabel)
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

    private fun showForgotPasswordDialog() {
        if (!preferences.isSecurityQuestionSet()) {
            Toast.makeText(
                this,
                "Pertanyaan keamanan belum diatur. Silakan atur di menu utama AppLock.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val question = preferences.getSecurityQuestion()
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_security_recovery, null)
        val tvQuestion = dialogView.findViewById<TextView>(R.id.tvRecoveryQuestion)
        val etAnswer = dialogView.findViewById<EditText>(R.id.etRecoveryAnswer)

        tvQuestion.text = question

        MaterialAlertDialogBuilder(this)
            .setTitle("🔓 Pemulihan PIN / Pola")
            .setView(dialogView)
            .setPositiveButton("Verifikasi") { _, _ ->
                val answer = etAnswer.text?.toString() ?: ""
                if (preferences.checkSecurityAnswer(answer)) {
                    Toast.makeText(this, "Jawaban benar! Akses dibuka.", Toast.LENGTH_SHORT).show()
                    onUnlockSuccess()
                } else {
                    Toast.makeText(this, "Jawaban salah!", Toast.LENGTH_SHORT).show()
                    onUnlockFailed()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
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

    private fun dismissFullScreenNotification() {
        try {
            val notificationManager = getSystemService(android.app.NotificationManager::class.java)
            notificationManager?.cancel(com.edwinseptiana.applock.util.AppLockHelper.NOTIFICATION_ID_FULLSCREEN)
        } catch (_: Exception) {}
    }
}
