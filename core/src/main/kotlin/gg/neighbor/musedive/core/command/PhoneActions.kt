// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.command

/** Time for commands; tests use a virtual one. Milliseconds on a monotonic clock. */
interface Clock {
    fun nowMs(): Long
    suspend fun sleep(ms: Long)
}

/** What the phone can do right now, for `device.health` and the not-ready guard. */
data class Readiness(
    val accessibility: Boolean,
    val sdkInt: Int,
    val screenshotSupported: Boolean,
    val imeAccess: Boolean,
)

/** OPPO / ColorOS background survival checks (SPEC 6). */
data class OppoCheckStatus(
    val isOppoFamily: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val autoStartChecked: Boolean = false,
    val recentsLockedChecked: Boolean = false,
)

/** Extended device telemetry returned by `device.health` (SPEC 4.2). */
data class PhoneStatus(
    val androidVersion: String = "",
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val chargeType: String? = null,
    val screenOn: Boolean = true,
    val locked: Boolean = false,
    val foregroundPackage: String? = null,
    val foregroundAppName: String? = null,
    val storageFreeBytes: Long? = null,
    val storageTotalBytes: Long? = null,
    val wifiConnected: Boolean? = null,
    val wifiSsid: String? = null,
    val uptimeMs: Long? = null,
    val oppo: OppoCheckStatus = OppoCheckStatus(),
    val accessibilityResponsive: Boolean = true,
    val lastProcessExitReason: String? = null,
    val lastProcessExitAtMs: Long? = null,
)

enum class GlobalAction { BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, POWER_DIALOG, LOCK_SCREEN, TAKE_SCREENSHOT }

sealed class TapKind {
    data object Single : TapKind()
    data object Double : TapKind()
    data class Long(val ms: Int) : TapKind()
}

/** An installed app as its launcher icon shows it. */
data class LauncherApp(val label: String, val packageName: String)

sealed class Screenshot {
    class Jpeg(val bytes: ByteArray, val width: Int, val height: Int) : Screenshot()
    /** [reason]: `api_level`, `secure_window`, `rate_limited`, `failed`. */
    data class Unavailable(val reason: String) : Screenshot()
}

/** The field that has input focus. [text] is "" while it shows its hint; a selection of -1 means unknown. */
data class TextField(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int,
    val password: Boolean = false,
    val ref: Any? = null,
)

/**
 * The Android side of every command, in dp. Implemented by the app over its accessibility service, and by fakes
 * in tests. Every call returns false or null instead of throwing when the phone cannot do it.
 */
interface PhoneActions {
    fun readiness(): Readiness

    /** Monotonic time of the latest window, content or scroll event: the settle wait watches it. */
    fun lastEventMs(): Long

    /** The whole display in dp, without reading any window. */
    fun displaySizeDp(): Point

    /** The app of the active window, without reading its content. */
    fun activePackage(): String?

    /** The apps of every window on the screen (split screen, dialogs over an app), without reading their content. */
    fun visiblePackages(): Set<String>

    suspend fun snapshot(): ScreenSnapshot?

    /** Returns how the tap went out (`click_action` or `gesture`), or null when it could not be delivered. */
    suspend fun tap(x: Double, y: Double, kind: TapKind, target: ScreenItem?): String?

    suspend fun swipe(fromX: Double, fromY: Double, toX: Double, toY: Double, durationMs: Long): Boolean

    /** Curved multi-point swipe through [points] in dp (STEP 2). */
    suspend fun swipeCurve(points: List<Point>, durationMs: Long): Boolean =
        if (points.size >= 2) swipe(points.first().x, points.first().y, points.last().x, points.last().y, durationMs) else false

    /** Two-finger pinch/spread gesture (STEP 2). */
    suspend fun pinch(
        s1From: Point,
        s1To: Point,
        s2From: Point,
        s2To: Point,
        durationMs: Long,
    ): Boolean = false

    /** Allowlisted notification digest (STEP 2). */
    fun notifications(limit: Int = 20): List<NotificationItem> = emptyList()
    fun notificationListenerEnabled(): Boolean = false
    fun notificationAllowCount(): Int = 0

    suspend fun global(action: GlobalAction): Boolean

    /** Scrolls the largest scrollable view; false when there is none or it would not move. */
    suspend fun scroll(forward: Boolean): Boolean

    suspend fun launcherApps(): List<LauncherApp>

    suspend fun launch(app: LauncherApp): Boolean

    /** Packages of the default launcher (Home). */
    fun homePackages(): Set<String>

    suspend fun screenshot(maxSide: Int, quality: Double): Screenshot

    /** Optional cropped screenshot in dp coordinates (SPEC 4.6). */
    suspend fun screenshot(maxSide: Int, quality: Double, crop: CropRect?): Screenshot = screenshot(maxSide, quality)

    /** Extended device status for `device.health` and pre-command guards (SPEC 4.2). */
    fun deviceStatus(): PhoneStatus = PhoneStatus(foregroundPackage = activePackage())

    /** Temporarily wakes the screen when wake-screen is enabled in settings (SPEC 4.3). */
    suspend fun wakeScreen(): Boolean = true

    /** Releases any temporary wake lock held for the current command. */
    fun releaseWake() {}

    suspend fun focusedField(): TextField?

    /** The same field read again, or null when it went away. */
    suspend fun reread(field: TextField): TextField?

    suspend fun setText(field: TextField, value: String, caret: Int): Boolean

    suspend fun paste(field: TextField, text: String, replaceAll: Boolean): Boolean

    /** Through the accessibility input method (Android 13+). */
    suspend fun imeCommit(field: TextField, text: String, replaceAll: Boolean): Boolean

    /** Returns how Enter went out, or null when the field takes no Enter. */
    suspend fun enter(field: TextField): String?

    /** Returns how the key went out, or null when this phone cannot press it. */
    suspend fun key(action: KeyAction, field: TextField?): String?
}
