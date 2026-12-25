// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.a11y

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import gg.neighbor.musedive.link.LinkReviveActivity
import gg.neighbor.musedive.link.MuseLinkService
import gg.neighbor.musedive.museDive
import gg.neighbor.musedive.ui.MainActivity

/**
 * MuseDive's hands and eyes on Android. It watches for payment windows, times the settle wait and answers the
 * accessibility button; reading and acting happen in [AccessibilityPhone] when a Muse command asks for it.
 */
class PilotAccessibilityService : AccessibilityService() {
    val cursor = MuseCursor(this)
    private var companionFace: MuseCompanion? = null
    @Volatile var lastEventMs: Long = 0
        private set
    @Volatile private var lastReviveAttemptMs: Long = 0

    private val buttonCallback = object : AccessibilityButtonController.AccessibilityButtonCallback() {
        override fun onClicked(controller: AccessibilityButtonController) {
            runCatching {
                startActivity(Intent(this@PilotAccessibilityService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        PaymentStop.dismiss(this)
        current = this
        companionFace?.stop()
        companionFace = MuseCompanion(this).also { it.start() }
        lastEventMs = SystemClock.uptimeMillis()
        accessibilityButtonController.registerAccessibilityButtonCallback(buttonCallback)
        // Accessibility services are started by the system after a reboot and may start the link from the background.
        ensureLinkRunning(force = true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        lastEventMs = SystemClock.uptimeMillis()
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event?.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
        ) {
            companionFace?.onWindowChanged(event.packageName?.toString())
        }
        ensureLinkRunning(force = false)
        val forceStop = museDive.prefs.policy.value.forceStopPackages
        if (current !== this || event == null || !PaymentStop.matches(event.eventType, event.packageName, forceStop)) return
        // Preserve shouldRun so the owner can restart the link by re-enabling accessibility.
        disableSelf()
        clear()
        stopService(Intent(this, MuseLinkService::class.java))
        runCatching { PaymentStop.remind(this) }
    }

    private fun ensureLinkRunning(force: Boolean) {
        val prefs = museDive.prefs
        if (!prefs.agreed.value || !prefs.shouldRun || MuseLinkService.running.value) return
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastReviveAttemptMs < REVIVE_THROTTLE_MS) return
        lastReviveAttemptMs = now
        if (!MuseLinkService.start(this)) {
            runCatching {
                startActivity(Intent(this, LinkReviveActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    override fun onInterrupt() = cursor.clear()

    override fun onUnbind(intent: Intent?): Boolean {
        clear()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        clear()
        super.onDestroy()
    }

    private fun clear() {
        companionFace?.stop()
        companionFace = null
        cursor.clear()
        runCatching { accessibilityButtonController.unregisterAccessibilityButtonCallback(buttonCallback) }
        if (current === this) current = null
    }

    companion object {
        private const val REVIVE_THROTTLE_MS = 15_000L
        /** The connected service, or null while the owner has it turned off. */
        @Volatile var current: PilotAccessibilityService? = null
            private set
    }
}
