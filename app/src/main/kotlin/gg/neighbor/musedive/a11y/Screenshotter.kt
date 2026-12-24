// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.a11y

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import androidx.annotation.RequiresApi
import gg.neighbor.musedive.core.command.CropRect
import gg.neighbor.musedive.core.command.Screenshot
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Screenshots through the accessibility service (Android 11+), with optional full-resolution dp cropping. */
class Screenshotter(private val service: AccessibilityService) {
    private val executor = Executors.newSingleThreadExecutor()

    suspend fun jpeg(maxSide: Int, quality: Double, crop: CropRect? = null, density: Float = 1f): Screenshot {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return Screenshot.Unavailable("api_level")
        var shot = take()
        // The system allows about three screenshots a second.
        if (shot is Shot.Failed && shot.code == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
            delay(RETRY_MS)
            shot = take()
        }
        return when (shot) {
            is Shot.Taken -> encode(shot.bitmap, maxSide, quality, crop, density)
            is Shot.Failed -> Screenshot.Unavailable(reason(shot.code))
        }
    }

    private sealed class Shot {
        class Taken(val bitmap: Bitmap) : Shot()
        class Failed(val code: Int) : Shot()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun take(): Shot = withTimeoutOrNull(TAKE_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            service.takeScreenshot(Display.DEFAULT_DISPLAY, executor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                    val software = hardware?.copy(Bitmap.Config.ARGB_8888, false)
                    hardware?.recycle()
                    buffer.close()
                    if (cont.isActive) cont.resume(if (software != null) Shot.Taken(software) else Shot.Failed(-1))
                }

                override fun onFailure(errorCode: Int) {
                    if (cont.isActive) cont.resume(Shot.Failed(errorCode))
                }
            })
        }
    } ?: Shot.Failed(TIMEOUT_CODE)

    private fun encode(bitmap: Bitmap, maxSide: Int, quality: Double, crop: CropRect?, density: Float): Screenshot {
        val working = if (crop != null) {
            val d = density.toDouble().coerceAtLeast(0.5)
            val left = (crop.x * d).roundToInt().coerceIn(0, (bitmap.width - 1).coerceAtLeast(0))
            val top = (crop.y * d).roundToInt().coerceIn(0, (bitmap.height - 1).coerceAtLeast(0))
            val right = ((crop.x + crop.w) * d).roundToInt().coerceIn(left + 1, bitmap.width)
            val bottom = ((crop.y + crop.h) * d).roundToInt().coerceIn(top + 1, bitmap.height)
            Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
        } else {
            bitmap
        }

        val scale = minOf(1.0, maxSide.toDouble() / maxOf(working.width, working.height))
        val scaled = if (scale < 1.0) {
            Bitmap.createScaledBitmap(
                working,
                (working.width * scale).roundToInt().coerceAtLeast(1),
                (working.height * scale).roundToInt().coerceAtLeast(1),
                true,
            )
        } else {
            working
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, (quality * 100).toInt().coerceIn(1, 100), out)
        val result = Screenshot.Jpeg(out.toByteArray(), scaled.width, scaled.height)
        if (scaled !== working) scaled.recycle()
        if (working !== bitmap) working.recycle()
        bitmap.recycle()
        return result
    }

    private fun reason(code: Int): String = when (code) {
        AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "rate_limited"
        SECURE_WINDOW -> "secure_window"
        TIMEOUT_CODE -> "timeout"
        else -> "failed"
    }

    private companion object {
        const val RETRY_MS = 400L
        const val TAKE_TIMEOUT_MS = 8_000L
        const val TIMEOUT_CODE = -2
        /** `ERROR_TAKE_SCREENSHOT_SECURE_WINDOW` (Android 14); a FLAG_SECURE window refuses screenshots. */
        const val SECURE_WINDOW = 6
    }
}
