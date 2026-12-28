package com.jarvis.assistant.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.jarvis.assistant.tools.BlockedApps
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Accessibility service backing ScreenInspector, Optical Scan screenshots, and screen-control tools.
 */
class JarvisAccessibilityService : AccessibilityService() {

    data class ScreenCaptureData(
        val base64Jpeg: String,
        val width: Int,
        val height: Int,
        val packageName: String,
        val blocked: Boolean = false,
        val frameHash: Long = 0L
    )

    private var handlerThread: HandlerThread? = null
    private var serviceHandler: Handler? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        val thread = HandlerThread("JarvisAccessibilityThread").apply { start() }
        handlerThread = thread
        serviceHandler = Handler(thread.looper)
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen state is inspected on demand via rootInActiveWindow.
    }

    override fun onInterrupt() {
        // Nothing ongoing to interrupt.
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        handlerThread?.quitSafely()
        handlerThread = null
        serviceHandler = null
    }

    fun getInspectorHandler(): Handler? = serviceHandler

    fun captureScreenBase64(maxDim: Int = 720, quality: Int = 68): String? {
        val result = captureScreenWithMeta(maxDim = maxDim, quality = quality)
        return if (result != null && !result.blocked && result.base64Jpeg.isNotEmpty()) {
            result.base64Jpeg
        } else {
            null
        }
    }

    fun captureScreenWithMeta(maxDim: Int = 720, quality: Int = 68): ScreenCaptureData? {
        val fgPackage = runCatching { rootInActiveWindow?.packageName?.toString().orEmpty() }.getOrDefault("")
        if (BlockedApps.isBlockedAppOrPackage(fgPackage, null)) {
            return ScreenCaptureData(
                base64Jpeg = "",
                width = 0,
                height = 0,
                packageName = fgPackage,
                blocked = true
            )
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return null
        }

        val latch = CountDownLatch(1)
        var captured: ScreenCaptureData? = null

        runCatching {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        var hwBitmap: Bitmap? = null
                        var softBitmap: Bitmap? = null
                        var scaledBitmap: Bitmap? = null
                        try {
                            val hwBuffer = screenshot.hardwareBuffer
                            try {
                                hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                            } finally {
                                hwBuffer.close()
                            }
                            val wrapped = hwBitmap ?: return
                            softBitmap = wrapped.copy(Bitmap.Config.ARGB_8888, false) ?: return
                            wrapped.recycle()
                            hwBitmap = null

                            val origW = softBitmap.width
                            val origH = softBitmap.height
                            val longest = max(origW, origH)
                            val finalBmp: Bitmap
                            if (longest > maxDim && longest > 0) {
                                val scale = maxDim.toFloat() / longest.toFloat()
                                val targetW = (origW * scale).roundToInt().coerceAtLeast(1)
                                val targetH = (origH * scale).roundToInt().coerceAtLeast(1)
                                scaledBitmap = Bitmap.createScaledBitmap(softBitmap, targetW, targetH, true)
                                softBitmap.recycle()
                                softBitmap = null
                                finalBmp = scaledBitmap
                            } else {
                                finalBmp = softBitmap
                            }

                            val out = ByteArrayOutputStream()
                            if (finalBmp.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(30, 95), out)) {
                                val jpegBytes = out.toByteArray()
                                val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
                                captured = ScreenCaptureData(
                                    base64Jpeg = b64,
                                    width = finalBmp.width,
                                    height = finalBmp.height,
                                    packageName = fgPackage,
                                    blocked = false,
                                    frameHash = computeFastHash(jpegBytes)
                                )
                            }
                        } catch (_: Throwable) {
                            // Ignore screenshot conversion errors safely.
                        } finally {
                            runCatching { hwBitmap?.recycle() }
                            runCatching { softBitmap?.recycle() }
                            runCatching { scaledBitmap?.recycle() }
                            latch.countDown()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        latch.countDown()
                    }
                }
            )
        }.onFailure {
            latch.countDown()
        }

        latch.await(3, TimeUnit.SECONDS)
        return captured
    }

    /**
     * Captures a scaled software ARGB_8888 bitmap for Set-of-Mark annotation.
     * Caller MUST recycle the returned Bitmap inside a finally block.
     */
    fun captureScreenBitmap(maxDim: Int = 720): Bitmap? {
        val fgPackage = runCatching { rootInActiveWindow?.packageName?.toString().orEmpty() }.getOrDefault("")
        if (BlockedApps.isBlockedAppOrPackage(fgPackage, null)) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null

        val latch = CountDownLatch(1)
        var resultBitmap: Bitmap? = null

        runCatching {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        var hwBitmap: Bitmap? = null
                        var softBitmap: Bitmap? = null
                        try {
                            val hwBuffer = screenshot.hardwareBuffer
                            try {
                                hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                            } finally {
                                hwBuffer.close()
                            }
                            val wrapped = hwBitmap ?: return
                            softBitmap = wrapped.copy(Bitmap.Config.ARGB_8888, false) ?: return
                            wrapped.recycle()
                            hwBitmap = null

                            val origW = softBitmap.width
                            val origH = softBitmap.height
                            val longest = max(origW, origH)
                            if (longest > maxDim && longest > 0) {
                                val scale = maxDim.toFloat() / longest.toFloat()
                                val targetW = (origW * scale).roundToInt().coerceAtLeast(1)
                                val targetH = (origH * scale).roundToInt().coerceAtLeast(1)
                                val scaled = Bitmap.createScaledBitmap(softBitmap, targetW, targetH, true)
                                softBitmap.recycle()
                                softBitmap = null
                                resultBitmap = scaled
                            } else {
                                resultBitmap = softBitmap
                                softBitmap = null
                            }
                        } catch (_: Throwable) {
                            // Ignore screenshot conversion errors safely.
                        } finally {
                            runCatching { hwBitmap?.recycle() }
                            runCatching { softBitmap?.recycle() }
                            latch.countDown()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        latch.countDown()
                    }
                }
            )
        }.onFailure {
            latch.countDown()
        }

        latch.await(3, TimeUnit.SECONDS)
        return resultBitmap
    }

    private fun computeFastHash(bytes: ByteArray): Long {
        val len = bytes.size
        var h = len.toLong() * -7046029254386353131L
        val step = (len / 128).coerceAtLeast(1)
        var i = 0
        while (i < len) {
            h = (h xor (bytes[i].toLong() and 0xffL)) * 1099511628211L
            i += step
        }
        val tailStart = (len - 32).coerceAtLeast(0)
        var j = tailStart
        while (j < len) {
            h = (h xor (bytes[j].toLong() and 0xffL)) * 1099511628211L
            j++
        }
        return h
    }

    companion object {
        @Volatile
        var instance: JarvisAccessibilityService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val expected = ComponentName(context, JarvisAccessibilityService::class.java).flattenToString()
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
        }
    }
}
