// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.a11y

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityWindowInfo
import gg.neighbor.musedive.core.command.Clock
import gg.neighbor.musedive.core.command.CropRect
import gg.neighbor.musedive.core.command.GlobalAction
import gg.neighbor.musedive.core.command.KeyAction
import gg.neighbor.musedive.core.command.LauncherApp
import gg.neighbor.musedive.core.command.PhoneActions
import gg.neighbor.musedive.core.command.PhoneStatus
import gg.neighbor.musedive.core.command.Point
import gg.neighbor.musedive.core.command.Readiness
import gg.neighbor.musedive.core.command.ScreenItem
import gg.neighbor.musedive.core.command.ScreenSnapshot
import gg.neighbor.musedive.core.command.Screenshot
import gg.neighbor.musedive.core.command.ScrollPick
import gg.neighbor.musedive.core.command.TapKind
import gg.neighbor.musedive.core.command.TextField
import gg.neighbor.musedive.museDive
import gg.neighbor.musedive.system.DeviceStatusReader
import gg.neighbor.musedive.system.ScreenWaker
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

object AndroidClock : Clock {
    override fun nowMs() = SystemClock.uptimeMillis()
    override suspend fun sleep(ms: Long) = delay(ms)
}

/**
 * core's [PhoneActions] over the accessibility service. Every call finds the service afresh: the owner may turn it
 * off at any time, and then calls answer "not possible" instead of failing.
 */
class AccessibilityPhone(context: Context) : PhoneActions {
    private val app = context.applicationContext
    private val display = DisplayInfo(app)
    private val launcher = AppLauncher(app)
    private val statusReader = DeviceStatusReader(app, context.museDive.prefs)
    private val waker = ScreenWaker(app)
    private var screenshotter: Pair<AccessibilityService, Screenshotter>? = null

    private val service: PilotAccessibilityService? get() = PilotAccessibilityService.current

    override fun readiness() = Readiness(
        accessibility = service != null,
        sdkInt = Build.VERSION.SDK_INT,
        screenshotSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
        imeAccess = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
    )

    override fun lastEventMs() = service?.lastEventMs ?: 0L
    override fun displaySizeDp(): Point = display.sizeDp()
    override fun activePackage(): String? = service?.rootInActiveWindow?.packageName?.toString()

    override fun visiblePackages(): Set<String> {
        val s = service ?: return emptySet()
        return runCatching {
            CompletableFuture.supplyAsync({
                val windows = runCatching { s.windows }.getOrDefault(emptyList())
                    .filter { it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY && it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD }
                    .mapNotNull { it.root?.packageName?.toString() }
                windows.toSet() + setOfNotNull(s.rootInActiveWindow?.packageName?.toString())
            }, a11yReadExecutor).get(A11Y_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }.getOrDefault(emptySet())
    }

    override suspend fun snapshot(): ScreenSnapshot? = withTimeoutOrNull(SNAPSHOT_TIMEOUT_MS) {
        withContext(Dispatchers.Default) {
            service?.let { runCatching { ScreenTreeReader(it, display).read() }.getOrNull() }
        }
    }

    override suspend fun tap(x: Double, y: Double, kind: TapKind, target: ScreenItem?): String? {
        val s = service ?: return null
        return GestureDriver(s, display).tap(x, y, kind, target?.ref as? AccessibilityNodeInfo)
    }

    override suspend fun swipe(fromX: Double, fromY: Double, toX: Double, toY: Double, durationMs: Long): Boolean {
        val s = service ?: return false
        return GestureDriver(s, display).swipe(fromX, fromY, toX, toY, durationMs)
    }

    override suspend fun swipeCurve(points: List<Point>, durationMs: Long): Boolean {
        val s = service ?: return false
        return GestureDriver(s, display).swipeCurve(points, durationMs)
    }

    override suspend fun pinch(
        s1From: Point,
        s1To: Point,
        s2From: Point,
        s2To: Point,
        durationMs: Long,
    ): Boolean {
        val s = service ?: return false
        return GestureDriver(s, display).pinch(s1From, s1To, s2From, s2To, durationMs)
    }

    override fun notifications(limit: Int) = gg.neighbor.musedive.notify.MuseNotificationListener.snapshot(app, limit)
    override fun notificationListenerEnabled() = gg.neighbor.musedive.notify.MuseNotificationListener.isEnabled(app)
    override fun notificationAllowCount() = app.museDive.prefs.notificationAllowPackages.value.size

    override suspend fun global(action: GlobalAction): Boolean = service?.performGlobalAction(GlobalKeys.id(action) ?: return false) == true

    override suspend fun scroll(forward: Boolean): Boolean = withContext(Dispatchers.Default) {
        val s = service ?: return@withContext false
        val node = verticalScrollable(s) ?: return@withContext false
        val direct = if (forward) AccessibilityAction.ACTION_SCROLL_DOWN else AccessibilityAction.ACTION_SCROLL_UP
        if (node.actionList.any { it.id == direct.id }) return@withContext node.performAction(direct.id)
        node.performAction(if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
    }

    override suspend fun launcherApps(): List<LauncherApp> = withContext(Dispatchers.Default) { launcher.apps() }
    override suspend fun launch(app: LauncherApp): Boolean = AppLauncher(service ?: return false).launch(app)
    override fun homePackages(): Set<String> = launcher.homePackages()

    override suspend fun screenshot(maxSide: Int, quality: Double): Screenshot = screenshot(maxSide, quality, null)

    override suspend fun screenshot(maxSide: Int, quality: Double, crop: CropRect?): Screenshot {
        val s = service ?: return Screenshot.Unavailable("accessibility_off")
        val shooter = screenshotter?.takeIf { it.first === s }?.second ?: Screenshotter(s).also { screenshotter = s to it }
        return shooter.jpeg(maxSide, quality, crop, display.density())
    }

    override fun deviceStatus(): PhoneStatus {
        val s = service ?: return statusReader.read(null, accessibilityResponsive = false)
        val result = runCatching {
            CompletableFuture.supplyAsync({
                runCatching { s.rootInActiveWindow?.packageName?.toString() }.getOrNull()
            }, a11yReadExecutor).get(A11Y_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }
        return statusReader.read(
            foregroundPackage = result.getOrNull(),
            accessibilityResponsive = result.isSuccess,
        )
    }

    override suspend fun wakeScreen(): Boolean = waker.wake()

    override fun releaseWake() {
        waker.release()
    }

    override suspend fun focusedField(): TextField? = service?.let { TextEntry(it).focused() }
    override suspend fun reread(field: TextField): TextField? = service?.let { TextEntry(it).reread(field) }
    override suspend fun setText(field: TextField, value: String, caret: Int) = service?.let { TextEntry(it).setText(field, value, caret) } == true
    override suspend fun paste(field: TextField, text: String, replaceAll: Boolean) = service?.let { TextEntry(it).paste(field, text, replaceAll) } == true
    override suspend fun imeCommit(field: TextField, text: String, replaceAll: Boolean) =
        service?.let { TextEntry(it).imeCommit(field, text, replaceAll) } == true

    override suspend fun enter(field: TextField): String? = service?.let { TextEntry(it).enter(field) }

    override suspend fun key(action: KeyAction, field: TextField?): String? {
        val s = service ?: return null
        return GlobalKeys.press(s, TextEntry(s), action, field)
    }

    private fun verticalScrollable(s: AccessibilityService): AccessibilityNodeInfo? {
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        val candidates = mutableListOf<ScrollPick.Candidate>()
        fun walk(node: AccessibilityNodeInfo, budget: IntArray) {
            if (budget[0]-- <= 0) return
            if (node.isScrollable && node.isVisibleToUser) {
                val r = Rect().also(node::getBoundsInScreen)
                nodes += node
                candidates += ScrollPick.Candidate(r.width() * r.height(), sideways(node), upDown(node))
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { walk(it, budget) }
        }
        s.rootInActiveWindow?.let { walk(it, intArrayOf(4_000)) }
        return ScrollPick.vertical(candidates)?.let(nodes::get)
    }

    private fun upDown(node: AccessibilityNodeInfo): Boolean {
        val ids = node.actionList.map { it.id }
        val paging = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            listOf(AccessibilityAction.ACTION_PAGE_UP.id, AccessibilityAction.ACTION_PAGE_DOWN.id)
        } else {
            emptyList()
        }
        return (listOf(AccessibilityAction.ACTION_SCROLL_UP.id, AccessibilityAction.ACTION_SCROLL_DOWN.id) + paging).any { it in ids }
    }

    private fun sideways(node: AccessibilityNodeInfo): Boolean {
        val ids = node.actionList.map { it.id }
        val paging = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            listOf(AccessibilityAction.ACTION_PAGE_LEFT.id, AccessibilityAction.ACTION_PAGE_RIGHT.id)
        } else {
            emptyList()
        }
        val oneRow = node.collectionInfo?.let { it.rowCount == 1 && it.columnCount > 1 } == true
        return oneRow || (listOf(AccessibilityAction.ACTION_SCROLL_LEFT.id, AccessibilityAction.ACTION_SCROLL_RIGHT.id) + paging).any { it in ids }
    }

    private companion object {
        const val A11Y_READ_TIMEOUT_MS = 1_500L
        const val SNAPSHOT_TIMEOUT_MS = 5_000L
        val a11yReadExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "a11y-read").apply { isDaemon = true }
        }
    }
}
