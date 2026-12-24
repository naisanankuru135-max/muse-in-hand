// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.system

import android.content.Context
import android.os.PowerManager

/**
 * Temporarily wakes the screen without mutating `Settings.System.SCREEN_OFF_TIMEOUT` (SPEC 4.3).
 * Always released in a `finally` block and bounded by a hard timeout so a crash cannot keep the screen on.
 */
class ScreenWaker(context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val lock = Any()
    private var wakeLock: PowerManager.WakeLock? = null

    fun wake(): Boolean = synchronized(lock) {
        runCatching {
            val current = wakeLock ?: createWakeLock().also { wakeLock = it }
            if (!current.isHeld) {
                current.acquire(MAX_HOLD_MS)
            }
            power?.isInteractive == true || current.isHeld
        }.getOrDefault(false)
    }

    fun release() {
        synchronized(lock) {
            runCatching {
                wakeLock?.let { if (it.isHeld) it.release() }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun createWakeLock(): PowerManager.WakeLock {
        val flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
            PowerManager.ACQUIRE_CAUSES_WAKEUP or
            PowerManager.ON_AFTER_RELEASE
        return power.newWakeLock(flags, "museinhand:wake_screen").apply {
            setReferenceCounted(false)
        }
    }

    private companion object {
        const val MAX_HOLD_MS = 120_000L
    }
}
