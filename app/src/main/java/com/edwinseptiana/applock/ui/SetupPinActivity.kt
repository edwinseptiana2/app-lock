package com.edwinseptiana.applock.ui

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.databinding.ActivitySetupPinBinding

/**
 * Activity untuk mengatur PIN baru.
 * Pengguna memasukkan PIN 4 digit, lalu konfirmasi ulang.
 */
class SetupPinActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySetupPinBinding
    private lateinit var preferences: AppLockPreferences

    private var currentPin = StringBuilder()
    private var firstPin = ""
    private var isConfirmStep = false
    private val maxPinLength = 6

    // Pattern mode
    private var isPatternMode = false
    private var firstPattern = ""
    private var isPatternConfirmStep = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySetupPinBinding.inflate(layoutInflater)
        setContentView(binding.root)

        preferences = AppLockPreferences(this)

        setupModeToggle()
        setupPinMode()
        setupPatternMode()
    }

    private fun setupModeToggle() {
        binding.tabLayout.addOnTabSelectedListener(object : com.google.android.material.tabs.TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: com.google.android.material.tabs.TabLayout.Tab?) {
                when (tab?.position) {
                    0 -> {
                        isPatternMode = false
                        binding.layoutSetupPin.visibility = android.view.View.VISIBLE
                        binding.layoutSetupPattern.visibility = android.view.View.GONE
                        resetPinInput()
                    }
                    1 -> {
                        isPatternMode = true
                        binding.layoutSetupPin.visibility = android.view.View.GONE
                        binding.layoutSetupPattern.visibility = android.view.View.VISIBLE
                        resetPatternInput()
                    }
                }
            }
            override fun onTabUnselected(tab: com.google.android.material.tabs.TabLayout.Tab?) {}
            override fun onTabReselected(tab: com.google.android.material.tabs.TabLayout.Tab?) {}
        })
    }

    private fun setupPinMode() {
        binding.tvSetupPrompt.text = "Masukkan PIN baru (6 digit)"

        val buttons = listOf(
            binding.btnSetup0, binding.btnSetup1, binding.btnSetup2, binding.btnSetup3,
            binding.btnSetup4, binding.btnSetup5, binding.btnSetup6, binding.btnSetup7,
            binding.btnSetup8, binding.btnSetup9
        )

        buttons.forEachIndexed { index, button ->
            button.setOnClickListener {
                if (currentPin.length < maxPinLength) {
                    currentPin.append(index)
                    updateSetupDots()

                    if (currentPin.length == maxPinLength) {
                        handlePinComplete()
                    }
                }
            }
        }

        binding.btnSetupDelete.setOnClickListener {
            if (currentPin.isNotEmpty()) {
                currentPin.deleteCharAt(currentPin.length - 1)
                updateSetupDots()
            }
        }

        binding.btnSetupCancel.setOnClickListener {
            finish()
        }
    }

    private fun setupPatternMode() {
        binding.tvSetupPatternPrompt.text = "Gambar pola baru"

        binding.setupPatternView.setOnPatternCompleteListener { pattern ->
            if (pattern.length < 4) {
                Toast.makeText(this, "Pola minimal 4 titik", Toast.LENGTH_SHORT).show()
                binding.setupPatternView.clearPattern()
                return@setOnPatternCompleteListener
            }

            if (!isPatternConfirmStep) {
                firstPattern = pattern
                isPatternConfirmStep = true
                binding.tvSetupPatternPrompt.text = "Gambar pola sekali lagi untuk konfirmasi"
                binding.setupPatternView.clearPattern()
            } else {
                if (pattern == firstPattern) {
                    preferences.savePattern(pattern)
                    preferences.setLockType("pattern")
                    Toast.makeText(this, "Pola berhasil diatur!", Toast.LENGTH_SHORT).show()
                    finish()
                } else {
                    Toast.makeText(this, "Pola tidak cocok! Coba lagi.", Toast.LENGTH_SHORT).show()
                    resetPatternInput()
                }
            }
        }

        binding.btnSetupPatternCancel.setOnClickListener {
            finish()
        }
    }

    private fun handlePinComplete() {
        if (!isConfirmStep) {
            firstPin = currentPin.toString()
            isConfirmStep = true
            currentPin.clear()
            updateSetupDots()
            binding.tvSetupPrompt.text = "Konfirmasi PIN Anda"
        } else {
            if (currentPin.toString() == firstPin) {
                preferences.savePin(firstPin)
                preferences.setLockType("pin")
                Toast.makeText(this, "PIN berhasil diatur!", Toast.LENGTH_SHORT).show()
                finish()
            } else {
                Toast.makeText(this, "PIN tidak cocok! Coba lagi.", Toast.LENGTH_SHORT).show()
                resetPinInput()
            }
        }
    }

    private fun updateSetupDots() {
        val dots = listOf(
            binding.dotSetup1,
            binding.dotSetup2,
            binding.dotSetup3,
            binding.dotSetup4,
            binding.dotSetup5,
            binding.dotSetup6
        )
        dots.forEachIndexed { index, view ->
            if (index < currentPin.length) {
                view.setBackgroundResource(com.edwinseptiana.applock.R.drawable.dot_filled)
            } else {
                view.setBackgroundResource(com.edwinseptiana.applock.R.drawable.dot_empty)
            }
        }
    }

    private fun resetPinInput() {
        currentPin.clear()
        firstPin = ""
        isConfirmStep = false
        updateSetupDots()
        binding.tvSetupPrompt.text = "Masukkan PIN baru (6 digit)"
    }

    private fun resetPatternInput() {
        firstPattern = ""
        isPatternConfirmStep = false
        binding.setupPatternView.clearPattern()
        binding.tvSetupPatternPrompt.text = "Gambar pola baru"
    }
}
