package com.edwinseptiana.applock.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.edwinseptiana.applock.R
import com.edwinseptiana.applock.data.AppLockPreferences
import com.edwinseptiana.applock.ui.MainActivity
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Layanan untuk memancarkan layar HP secara langsung (live stream) ke browser orang tua
 * di jaringan lokal (Wi-Fi) dengan proteksi PIN.
 */
class RemoteScreenService : Service() {

    companion object {
        private const val TAG = "RemoteScreenService"
        private const val CHANNEL_ID = "remote_screen_channel"
        private const val NOTIFICATION_ID = 2002
        const val PORT = 8888

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_DATA_INTENT = "extra_data_intent"

        var isRunning = false
            private set

        fun getDeviceIpAddress(context: Context): String {
            try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                for (nInterface in Collections.list(interfaces)) {
                    val addresses = nInterface.inetAddresses
                    for (address in Collections.list(addresses)) {
                        if (!address.isLoopbackAddress && address is Inet4Address) {
                            val hostAddress = address.hostAddress ?: ""
                            if (hostAddress.isNotEmpty() && !hostAddress.startsWith("127.")) {
                                return hostAddress
                            }
                        }
                    }
                }
            } catch (_: Exception) {}

            try {
                val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val ipInt = wifiManager.connectionInfo.ipAddress
                if (ipInt != 0) {
                    return String.format(
                        "%d.%d.%d.%d",
                        ipInt and 0xff,
                        ipInt shr 8 and 0xff,
                        ipInt shr 16 and 0xff,
                        ipInt shr 24 and 0xff
                    )
                }
            } catch (_: Exception) {}

            return "127.0.0.1"
        }
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var serverSocket: ServerSocket? = null
    private lateinit var preferences: AppLockPreferences

    private val isStreaming = AtomicBoolean(false)
    private val latestJpeg = AtomicReference<ByteArray?>(null)

    override fun onCreate() {
        super.onCreate()
        preferences = AppLockPreferences(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val dataIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_DATA_INTENT)
        }

        if (resultCode == 0 || dataIntent == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                createNotification(),
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, createNotification())
        }
        isRunning = true

        try {
            setupScreenCapture(resultCode, dataIntent)
            startHttpServer()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start screen capture or HTTP server", e)
            stopSelf()
            return START_NOT_STICKY
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        isStreaming.set(false)

        try {
            serverSocket?.close()
        } catch (_: Exception) {}

        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()

        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Pantauan Layar Orang Tua",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Menampilkan status pemantauan layar jarak jauh"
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

        val ip = getDeviceIpAddress(this)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("📡 Pantauan Layar Orang Tua Aktif")
            .setContentText("Akses di browser: http://$ip:$PORT")
            .setSmallIcon(R.drawable.ic_shield)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun setupScreenCapture(resultCode: Int, dataIntent: Intent) {
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = projectionManager.getMediaProjection(resultCode, dataIntent)

        // Callback MediaProjection wajib didaftarkan pada Android 14+ sebelum createVirtualDisplay
        mediaProjection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                super.onStop()
                Log.d(TAG, "MediaProjection stopped by system")
                stopSelf()
            }
        }, null)

        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)

        // Resolusi streaming yang optimal dan ringan (540x960)
        val width = 540
        val height = 960
        val density = metrics.densityDpi

        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "RemoteScreen",
            width, height, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )

        imageReader?.setOnImageAvailableListener({ reader ->
            val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val planes = image.planes
                val buffer = planes[0].buffer
                val pixelStride = planes[0].pixelStride
                val rowStride = planes[0].rowStride
                val rowPadding = rowStride - pixelStride * width

                val bitmap = Bitmap.createBitmap(
                    width + rowPadding / pixelStride,
                    height,
                    Bitmap.Config.ARGB_8888
                )
                bitmap.copyPixelsFromBuffer(buffer)

                val croppedBitmap = if (rowPadding == 0) bitmap else Bitmap.createBitmap(bitmap, 0, 0, width, height)
                val baos = ByteArrayOutputStream()
                croppedBitmap.compress(Bitmap.CompressFormat.JPEG, 60, baos)
                latestJpeg.set(baos.toByteArray())

                if (croppedBitmap != bitmap) bitmap.recycle()
                croppedBitmap.recycle()
            } catch (e: Exception) {
                Log.e(TAG, "Error encoding frame", e)
            } finally {
                image.close()
            }
        }, null)
    }

    private fun startHttpServer() {
        isStreaming.set(true)
        Thread {
            try {
                serverSocket = ServerSocket(PORT)
                while (isStreaming.get() && !serverSocket!!.isClosed) {
                    val client = serverSocket!!.accept()
                    Thread { handleHttpClient(client) }.start()
                }
            } catch (_: Exception) {}
        }.start()
    }

    private fun handleHttpClient(socket: Socket) {
        try {
            val input = socket.getInputStream()
            val output = socket.getOutputStream()

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return

            val rawUri = parts[1]
            val path = rawUri.substringBefore("?")
            val query = if (rawUri.contains("?")) rawUri.substringAfter("?") else ""
            val queryMap = parseQuery(query)

            val currentPin = preferences.getPin() ?: preferences.getPattern() ?: ""
            val providedPin = queryMap["pin"] ?: ""
            val isAuthenticated = currentPin.isNotEmpty() && providedPin == currentPin

            when (path) {
                "/stream" -> {
                    if (!isAuthenticated) {
                        sendUnauthorized(output)
                    } else {
                        streamMjpeg(output)
                    }
                }
                else -> {
                    if (!isAuthenticated) {
                        sendLoginPage(output, providedPin.isNotEmpty())
                    } else {
                        sendDashboardPage(output, providedPin)
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun streamMjpeg(output: OutputStream) {
        val boundary = "frame_boundary"
        val header = "HTTP/1.1 200 OK\r\n" +
                "Connection: close\r\n" +
                "Server: AppLock-Remote/1.0\r\n" +
                "Content-Type: multipart/x-mixed-replace; boundary=--$boundary\r\n\r\n"
        output.write(header.toByteArray())
        output.flush()

        while (isStreaming.get()) {
            val jpeg = latestJpeg.get()
            if (jpeg != null) {
                val frameHeader = "--$boundary\r\n" +
                        "Content-Type: image/jpeg\r\n" +
                        "Content-Length: ${jpeg.size}\r\n\r\n"
                output.write(frameHeader.toByteArray())
                output.write(jpeg)
                output.write("\r\n".toByteArray())
                output.flush()
            }
            Thread.sleep(100L) // ~10 FPS
        }
    }

    private fun sendDashboardPage(output: OutputStream, pin: String) {
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Pantauan Layar - App Lock</title>
                <style>
                    body { background: #0f172a; color: #f8fafc; font-family: system-ui, -apple-system, sans-serif; text-align: center; margin: 0; padding: 20px; }
                    .header { font-size: 22px; font-weight: 700; color: #38bdf8; margin-bottom: 8px; }
                    .badge { display: inline-block; background: #ef4444; color: white; padding: 4px 14px; border-radius: 9999px; font-size: 13px; font-weight: 600; margin-bottom: 16px; animation: pulse 2s infinite; }
                    .stream-container { display: inline-block; background: #000; border-radius: 20px; padding: 6px; box-shadow: 0 10px 30px rgba(0,0,0,0.6); }
                    img { max-height: 75vh; max-width: 90vw; display: block; border-radius: 16px; }
                    .footer { color: #94a3b8; font-size: 13px; margin-top: 16px; }
                    @keyframes pulse { 0% { opacity: 1; } 50% { opacity: 0.6; } 100% { opacity: 1; } }
                </style>
            </head>
            <body>
                <div class="header">🛡️ Pantauan Layar Orang Tua</div>
                <div class="badge">🔴 LIVE STREAMING</div><br>
                <div class="stream-container">
                    <img src="/stream?pin=$pin" alt="Layar HP Anak">
                </div>
                <div class="footer">Layar sedang dipantau secara langsung melalui jaringan lokal.</div>
            </body>
            </html>
        """.trimIndent()

        sendResponse(output, 200, "text/html", html.toByteArray())
    }

    private fun sendLoginPage(output: OutputStream, isFailed: Boolean) {
        val errorMsg = if (isFailed) "<p style='color:#ef4444; font-size:13px;'>PIN salah! Silakan coba lagi.</p>" else ""
        val html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Akses Orang Tua - App Lock</title>
                <style>
                    body { background: #0f172a; color: #f8fafc; font-family: system-ui, -apple-system, sans-serif; display: flex; justify-content: center; align-items: center; height: 100vh; margin: 0; }
                    .card { background: #1e293b; padding: 32px; border-radius: 20px; width: 320px; text-align: center; box-shadow: 0 10px 30px rgba(0,0,0,0.5); border: 1px solid #334155; }
                    h3 { margin-top: 0; color: #38bdf8; }
                    input { width: 85%; padding: 14px; font-size: 20px; text-align: center; letter-spacing: 4px; border-radius: 10px; border: 1px solid #475569; background: #0f172a; color: #fff; margin: 16px 0; }
                    button { background: #38bdf8; color: #0f172a; border: none; padding: 14px 24px; font-size: 16px; font-weight: 700; border-radius: 10px; cursor: pointer; width: 95%; }
                    button:hover { background: #0284c7; }
                </style>
            </head>
            <body>
                <div class="card">
                    <h3>🔒 Akses Orang Tua</h3>
                    <p style="color:#94a3b8; font-size:13px;">Masukkan PIN App Lock untuk memantau layar HP ini.</p>
                    $errorMsg
                    <form method="GET">
                        <input type="password" name="pin" placeholder="PIN" maxlength="6" autofocus required>
                        <button type="submit">Buka Pantauan Layar</button>
                    </form>
                </div>
            </body>
            </html>
        """.trimIndent()

        sendResponse(output, 200, "text/html", html.toByteArray())
    }

    private fun sendUnauthorized(output: OutputStream) {
        val html = "<h3>401 Unauthorized</h3>"
        sendResponse(output, 401, "text/html", html.toByteArray())
    }

    private fun sendResponse(output: OutputStream, statusCode: Int, contentType: String, data: ByteArray) {
        val header = "HTTP/1.1 $statusCode OK\r\n" +
                "Connection: close\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: ${data.size}\r\n\r\n"
        output.write(header.toByteArray())
        output.write(data)
        output.flush()
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        var c: Int
        while (input.read().also { c = it } != -1) {
            if (c == '\n'.code) break
            if (c != '\r'.code) sb.append(c.toChar())
        }
        return if (sb.isNotEmpty()) sb.toString() else null
    }

    private fun parseQuery(query: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        if (query.isEmpty()) return map
        val pairs = query.split("&")
        for (pair in pairs) {
            val idx = pair.indexOf("=")
            if (idx > 0) {
                val key = pair.substring(0, idx)
                val value = pair.substring(idx + 1)
                map[key] = value
            }
        }
        return map
    }
}
