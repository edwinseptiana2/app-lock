package com.edwinseptiana.applock.ui

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.databinding.ActivityParentViewerBinding
import com.edwinseptiana.applock.service.RemoteScreenService
import java.io.OutputStream

/**
 * Activity Mode Orang Tua untuk memantau layar HP anak secara langsung (live streaming).
 * Mengharuskan orang tua memasukkan PIN setiap kali ingin melihat layar anak.
 */
class ParentViewerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityParentViewerBinding
    private lateinit var preferences: AppLockPreferences
    private var isConnected = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityParentViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        preferences = AppLockPreferences(this)

        setupToolbar()
        setupInputs()
        setupListeners()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isConnected) {
                    disconnectStream()
                } else {
                    finish()
                }
            }
        })
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener {
            if (isConnected) {
                disconnectStream()
            } else {
                finish()
            }
        }
    }

    private fun setupInputs() {
        val savedIp = preferences.getParentTargetIp()
        val deviceIp = RemoteScreenService.getDeviceIpAddress(this)

        // Otomatis isikan IP address: gunakan IP yang tersimpan atau IP device saat ini
        if (savedIp.isNotEmpty()) {
            binding.etTargetIp.setText(savedIp)
        } else if (deviceIp.isNotEmpty() && deviceIp != "127.0.0.1") {
            binding.etTargetIp.setText(deviceIp)
        }

        if (deviceIp.isNotEmpty() && deviceIp != "127.0.0.1") {
            binding.tvUseCurrentDeviceIp.text = "📍 Gunakan IP perangkat ini ($deviceIp)"
            binding.tvUseCurrentDeviceIp.visibility = View.VISIBLE
        } else {
            binding.tvUseCurrentDeviceIp.visibility = View.GONE
        }

        // Demi keamanan, PIN SELALU dikosongkan agar orang tua wajib memasukkan PIN secara manual
        binding.etTargetPin.setText("")
    }

    private fun setupListeners() {
        binding.tvUseCurrentDeviceIp.setOnClickListener {
            val deviceIp = RemoteScreenService.getDeviceIpAddress(this)
            if (deviceIp.isNotEmpty() && deviceIp != "127.0.0.1") {
                binding.etTargetIp.setText(deviceIp)
            }
        }

        binding.btnConnect.setOnClickListener {
            val ip = binding.etTargetIp.text?.toString()?.trim() ?: ""
            val portStr = binding.etTargetPort.text?.toString()?.trim() ?: "8888"
            val pin = binding.etTargetPin.text?.toString()?.trim() ?: ""

            if (ip.isEmpty()) {
                binding.etTargetIp.error = "Masukkan alamat IP HP Anak"
                return@setOnClickListener
            }

            if (pin.isEmpty()) {
                binding.etTargetPin.error = "Wajib memasukkan PIN App Lock!"
                Toast.makeText(this, "Silakan masukkan PIN untuk melihat layar anak", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Simpan alamat IP saja untuk kemudahan, jangan simpan PIN agar selalu diminta
            preferences.saveParentTargetIp(ip)

            connectStream(ip, portStr, pin)
        }

        binding.btnDisconnect.setOnClickListener {
            disconnectStream()
        }

        binding.btnScreenshot.setOnClickListener {
            captureAndSaveScreenshot()
        }
    }

    private fun connectStream(ip: String, port: String, pin: String) {
        isConnected = true
        binding.scrollConnection.visibility = View.GONE
        binding.layoutStreamView.visibility = View.VISIBLE
        binding.progressStream.visibility = View.VISIBLE

        val streamUrl = "http://$ip:$port/stream?pin=$pin"

        val htmlContent = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=3.0, user-scalable=yes">
                <style>
                    body {
                        margin: 0;
                        padding: 0;
                        background-color: #000000;
                        display: flex;
                        justify-content: center;
                        align-items: center;
                        height: 100vh;
                        overflow: hidden;
                    }
                    img {
                        max-width: 100%;
                        max-height: 100%;
                        object-fit: contain;
                    }
                </style>
            </head>
            <body>
                <img src="$streamUrl" alt="Live Stream" />
            </body>
            </html>
        """.trimIndent()

        binding.webViewStream.apply {
            settings.javaScriptEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false

            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    binding.progressStream.visibility = View.GONE
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?
                ) {
                    super.onReceivedHttpError(view, request, errorResponse)
                    if (errorResponse?.statusCode == 401) {
                        runOnUiThread {
                            disconnectStream()
                            Toast.makeText(
                                this@ParentViewerActivity,
                                "❌ PIN Salah! Akses pantauan layar ditolak oleh HP Anak.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }

            loadDataWithBaseURL("http://$ip:$port", htmlContent, "text/html", "UTF-8", null)
        }

        Toast.makeText(this, "Menghubungkan ke HP Anak...", Toast.LENGTH_SHORT).show()
    }

    private fun disconnectStream() {
        isConnected = false
        binding.webViewStream.loadUrl("about:blank")
        binding.layoutStreamView.visibility = View.GONE
        binding.scrollConnection.visibility = View.VISIBLE
        // Kosongkan PIN kembali agar tidak tersimpan saat koneksi ditutup
        binding.etTargetPin.setText("")
        binding.etTargetPin.requestFocus()
        Toast.makeText(this, "Pantauan layar diputuskan", Toast.LENGTH_SHORT).show()
    }

    private fun captureAndSaveScreenshot() {
        try {
            val bitmap = Bitmap.createBitmap(
                binding.webViewStream.width,
                binding.webViewStream.height,
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(bitmap)
            binding.webViewStream.draw(canvas)

            val fileName = "Pantauan_Anak_${System.currentTimeMillis()}.jpg"
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/AppLock")
                }
            }

            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
            if (uri != null) {
                val outputStream: OutputStream? = contentResolver.openOutputStream(uri)
                outputStream?.use {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)
                }
                Toast.makeText(this, "Tangkapan layar berhasil disimpan ke Galeri Foto", Toast.LENGTH_LONG).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Gagal mengambil tangkapan layar", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        binding.webViewStream.destroy()
        super.onDestroy()
    }
}
