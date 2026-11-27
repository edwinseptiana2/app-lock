package com.edwinseptiana.applock.util

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Utility untuk mengambil foto diam-diam lewat kamera depan (Camera2 API background)
 * saat seseorang salah memasukkan PIN atau Pola.
 */
object IntruderCaptureHelper {

    private const val TAG = "IntruderCaptureHelper"

    fun captureFrontPhoto(context: Context, targetAppName: String, onCaptured: ((File) -> Unit)? = null) {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Camera permission not granted, skipping intruder selfie")
            return
        }

        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return

        try {
            var frontCameraId: String? = null
            for (id in cameraManager.cameraIdList) {
                val chars = cameraManager.getCameraCharacteristics(id)
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    frontCameraId = id
                    break
                }
            }

            if (frontCameraId == null) {
                Log.w(TAG, "Front camera not found")
                return
            }

            val handlerThread = HandlerThread("IntruderCameraThread").apply { start() }
            val cameraHandler = Handler(handlerThread.looper)

            val imageReader = ImageReader.newInstance(640, 480, android.graphics.ImageFormat.JPEG, 1)

            cameraManager.openCamera(frontCameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    try {
                        imageReader.setOnImageAvailableListener({ reader ->
                            val image = reader.acquireLatestImage()
                            if (image != null) {
                                try {
                                    val buffer = image.planes[0].buffer
                                    val bytes = ByteArray(buffer.remaining())
                                    buffer.get(bytes)

                                    // Simpan ke direktori internal penyusup
                                    val savedFile = saveIntruderImage(context, bytes, targetAppName)
                                    onCaptured?.invoke(savedFile)
                                } catch (e: Exception) {
                                    Log.e(TAG, "Error saving intruder image", e)
                                } finally {
                                    image.close()
                                    reader.close()
                                    camera.close()
                                    handlerThread.quitSafely()
                                }
                            }
                        }, cameraHandler)

                        val surfaces = listOf(imageReader.surface)
                        camera.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(session: CameraCaptureSession) {
                                try {
                                    val captureBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                        addTarget(imageReader.surface)
                                        set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                    }
                                    session.capture(captureBuilder.build(), null, cameraHandler)
                                } catch (e: Exception) {
                                    Log.e(TAG, "Error initiating capture request", e)
                                    camera.close()
                                    handlerThread.quitSafely()
                                }
                            }

                            override fun onConfigureFailed(session: CameraCaptureSession) {
                                camera.close()
                                handlerThread.quitSafely()
                            }
                        }, cameraHandler)
                    } catch (e: Exception) {
                        Log.e(TAG, "Error creating capture session", e)
                        camera.close()
                        handlerThread.quitSafely()
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    handlerThread.quitSafely()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    handlerThread.quitSafely()
                }
            }, cameraHandler)

        } catch (e: Exception) {
            Log.e(TAG, "Failed to start intruder capture", e)
        }
    }

    private fun saveIntruderImage(context: Context, bytes: ByteArray, targetAppName: String): File {
        val dir = File(context.filesDir, "intruders").apply { if (!exists()) mkdirs() }
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val cleanAppName = targetAppName.replace("[^a-zA-Z0-9]".toRegex(), "_")
        val file = File(dir, "INTRUDER_${cleanAppName}_${timeStamp}.jpg")

        // Putar orientasi gambar agar tegak lurus jika diperlukan
        try {
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bitmap != null) {
                val matrix = Matrix().apply { postRotate(270f) } // Kamera depan portrait biasanya 270 derajat
                val rotatedBitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                FileOutputStream(file).use { out ->
                    rotatedBitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                }
                bitmap.recycle()
                rotatedBitmap.recycle()
                return file
            }
        } catch (_: Exception) {}

        FileOutputStream(file).use { it.write(bytes) }
        return file
    }

    fun getIntruderPhotos(context: Context): List<File> {
        val dir = File(context.filesDir, "intruders")
        if (!dir.exists()) return emptyList()
        return dir.listFiles { file -> file.extension.lowercase() == "jpg" }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun deleteIntruderPhoto(file: File): Boolean {
        return file.delete()
    }
}
