// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand (STEP 2 3D Jolly engine). See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.a11y

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.WindowManager.LayoutParams as Params
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import gg.neighbor.musedive.AppStatus
import gg.neighbor.musedive.R
import gg.neighbor.musedive.avatar.MuseClock
import gg.neighbor.musedive.avatar.MuseLook
import gg.neighbor.musedive.avatar.MuseMode
import gg.neighbor.musedive.avatar.MusePixel
import gg.neighbor.musedive.core.avatar.JollyFrame
import gg.neighbor.musedive.core.avatar.JollyOutfit
import gg.neighbor.musedive.core.avatar.JollyPhysics
import gg.neighbor.musedive.core.avatar.JollyState
import gg.neighbor.musedive.core.avatar.JollyWeather
import gg.neighbor.musedive.core.avatar.Platform
import gg.neighbor.musedive.link.MuseLinkService
import gg.neighbor.musedive.museDive
import gg.neighbor.musedive.ui.MainActivity
import gg.neighbor.musedive.weather.JollyWeatherSync
import gg.neighbor.musedive.widget.JollyWidgetProvider
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Energetic 3D Jolly overlay (with optional classic pixel-art fallback).
 * Hops across home-screen icons/widgets, plays roll/lounge/cool/sleep animations,
 * and opens the official Muse app (`com.facebook.aura`) on tap.
 */
internal class MuseCompanion(private val service: PilotAccessibilityService) : View(service) {
    private val app = service.museDive
    private val wm = service.getSystemService(WindowManager::class.java)
    private val display = DisplayInfo(service)
    private val launcher = AppLauncher(service)
    private val position = service.getSharedPreferences("avatar_position", Context.MODE_PRIVATE)
    private val sprites = JollySpriteStore(service)
    private var spriteSizeDp = app.prefs.jollySizeDp.value
    private var spriteSidePx = dp(spriteSizeDp).toFloat()
    private val physics = JollyPhysics(spriteSize = spriteSidePx)

    private var fx = position.getFloat("x", 1f)
    private var fy = position.getFloat("y", .23f)
    private var tucked = position.getBoolean("tucked", false)
    private var peeking = false
    private var suppressed = false
    private var use3dActive = false
    private var lastFrameMs = 0L
    private var lastLayoutPushMs = 0L
    private var lastTapMs = 0L
    private var lastSyncedOutfit = JollyOutfit.NONE
    private var isAllowed = false
    private var isWorking = false
    private var lastError = false
    private var onHomeScreen = false
    private var lastPlatformScanMs = 0L
    private val launchMuse = Runnable { openMuseOrSelf() }

    private fun overlayY(physicsY: Float): Int = (physicsY - dp(2)).toInt()

    private val flagsBase = Params.FLAG_NOT_FOCUSABLE or Params.FLAG_NOT_TOUCH_MODAL
    private val params = Params(0, 0, Params.TYPE_ACCESSIBILITY_OVERLAY, flagsBase, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        title = "Muse in Hand avatar"
    }
    private val scope = MainScope()
    private val screen = MutableStateFlow(true)
    private fun syncScreenState() {
        val awake = service.getSystemService(PowerManager::class.java).isInteractive &&
            !service.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (screen.value != awake) screen.value = awake
    }
    private val recheckScreen = Runnable { syncScreenState() }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                removeCallbacks(recheckScreen)
                screen.value = false
            } else {
                syncScreenState()
                // ColorOS/Android 16 can broadcast SCREEN_ON before keyguard clears or swallow USER_PRESENT.
                removeCallbacks(recheckScreen)
                postDelayed(recheckScreen, 500L)
                postDelayed(recheckScreen, 1_500L)
            }
        }
    }

    fun start() {
        val size = display.sizePx()
        physics.configure(size.x.toFloat(), size.y.toFloat(), dp(OVERLAY_BOTTOM_INSET_DP).toFloat(), topInset = dp(OVERLAY_TOP_INSET_DP).toFloat())
        screen.value = service.getSystemService(PowerManager::class.java).isInteractive &&
            !service.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        service.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        val allowed = combine(
            app.prefs.agreed,
            app.pairing.paired,
            MuseLinkService.running,
            app.status.appInFront,
            app.prefs.policy,
        ) { agreed, paired, running, front, policy ->
            agreed && paired && running && !front && !policy.paused
        }
        // B-11: wire AppStatus.link into ERROR mood; A-03: reflect live size changes.
        val visual = combine(app.prefs.showAvatar, app.status.working, app.prefs.use3dJolly, app.status.link, app.prefs.jollySizeDp) {
            resident, working, want3d, link, sizeDp ->
            VisualState(resident, working, want3d, link is AppStatus.Link.Retrying || link == AppStatus.Link.PairAgain, sizeDp)
        }
        scope.launch {
            combine(allowed, screen, visual) { ok, awake, v ->
                lastError = v.hasError
                if (v.sizeDp != spriteSizeDp) {
                    spriteSizeDp = v.sizeDp
                    spriteSidePx = dp(v.sizeDp).toFloat()
                    physics.setSpriteSize(spriteSidePx)
                }
                update(ok && awake, v.resident, v.working, v.want3d)
            }.collect()
        }
        // F-03: react to allowlisted notifications (content-free pulse only).
        scope.launch {
            app.status.notifyPulseSeq.drop(1).collect {
                physics.triggerNotifyReaction()
                if (parent != null) invalidate()
            }
        }
        // F-02: optional coarse weather fetch (zero GPS; runs off main thread when opted in).
        scope.launch {
            combine(app.prefs.weatherAutoFetch, app.prefs.jollyWeather) { autoFetch, manual -> autoFetch to manual }.collect { (autoFetch, manual) ->
                if (manual != JollyWeather.UNKNOWN) {
                    app.status.weatherHint.value = manual
                } else if (autoFetch) {
                    val fetched = withContext(Dispatchers.IO) { JollyWeatherSync.fetchIfStale() }
                    app.status.weatherHint.value = fetched
                } else {
                    app.status.weatherHint.value = JollyWeather.UNKNOWN
                }
            }
        }
    }

    private data class VisualState(val resident: Boolean, val working: Boolean, val want3d: Boolean, val hasError: Boolean, val sizeDp: Int)

    fun stop() {
        scope.cancel()
        removeCallbacks(recheckScreen)
        removeCallbacks(launchMuse)
        runCatching { service.unregisterReceiver(receiver) }
        hide()
        sprites.release()
    }

    fun hide() {
        removeCallbacks(longPress)
        removeCallbacks(launchMuse)
        if (parent != null) wm.removeViewImmediate(this)
    }

    fun onWindowChanged(packageName: String?) {
        syncScreenState()
        val homes = launcher.homePackages()
        val nowHome = packageName != null && packageName in homes
        if (nowHome != onHomeScreen) {
            onHomeScreen = nowHome
            if (!nowHome) physics.setPlatforms(emptyList(), homeScreen = false)
        }
        if (nowHome && use3dActive && parent != null) {
            val now = SystemClock.uptimeMillis()
            if (now - lastPlatformScanMs > 1_200L) {
                lastPlatformScanMs = now
                refreshPlatforms()
            }
        }
    }

    private fun refreshPlatforms() {
        val root = service.rootInActiveWindow ?: return
        val size = display.sizePx()
        val maxW = size.x * 0.90f
        val minW = dp(52).toFloat()
        val found = mutableListOf<Platform>()
        fun walk(node: AccessibilityNodeInfo, budget: IntArray) {
            if (budget[0]-- <= 0 || found.size >= 28) return
            if (node.isVisibleToUser && (node.isClickable || node.isLongClickable)) {
                val r = Rect().also(node::getBoundsInScreen)
                val w = r.width().toFloat()
                val h = r.height().toFloat()
                val isAppIcon = node.className?.toString() == "android.widget.TextView" &&
                    node.isLongClickable && h in dp(60).toFloat()..dp(150).toFloat()
                val isWidget = !isAppIcon && w >= dp(140) && h in dp(56).toFloat()..dp(260).toFloat()
                if ((isAppIcon || isWidget) && w in minW..maxW && r.top > dp(90)) {
                    // Align platform top directly onto the rounded app icon frame rim (zero overlap!).
                    val rimTop = if (isAppIcon && h >= dp(90)) r.top + dp(8).toFloat() else r.top.toFloat()
                    val rimLeft = if (isAppIcon) r.left + dp(6).toFloat() else r.left.toFloat()
                    val rimRight = if (isAppIcon) r.right - dp(6).toFloat() else r.right.toFloat()
                    found += Platform(rimLeft, rimTop, rimRight, r.bottom.toFloat())
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { walk(it, budget) }
            }
        }
        runCatching { walk(root, intArrayOf(280)) }
        physics.setPlatforms(found, homeScreen = true)
    }

    private var look = MuseLook(MuseMode.IDLE)
    fun update(allowed: Boolean, resident: Boolean, working: Boolean, want3d: Boolean) {
        isAllowed = allowed
        isWorking = working
        if (!resident && tucked) setTucked(false)
        if (resident) suppressed = false
        val can3d = want3d && sprites.available
        val canClassic = MusePixel.available
        if (!allowed || suppressed || !resident || (!can3d && !canClassic)) return hide()
        use3dActive = can3d
        peeking = tucked
        look = MuseLook(if (working) MuseMode.THINKING else MuseMode.IDLE, working)
        contentDescription = service.getString(if (peeking) R.string.avatar_show else R.string.app_name)
        params.flags = flagsBase or if (working) Params.FLAG_NOT_TOUCHABLE else 0
        val sz = dp(if (peeking) 52 else if (use3dActive) spriteSizeDp else 84)
        params.width = sz
        params.height = sz + if (use3dActive && !peeking) dp(8) else 0
        if (use3dActive) {
            val size = display.sizePx()
            physics.configure(size.x.toFloat(), size.y.toFloat(), dp(OVERLAY_BOTTOM_INSET_DP).toFloat(), topInset = dp(OVERLAY_TOP_INSET_DP).toFloat())
            params.x = if (peeking) (if (fx < .5f) 0 else size.x - params.width) else physics.x.toInt()
            params.y = if (peeking) (dp(8) + (fy * (size.y - params.height - dp(112)).coerceAtLeast(1))).toInt() else overlayY(physics.y)
            if (parent != null) wm.updateViewLayout(this, params)
        } else {
            placeClassic()
        }
        if (parent == null) {
            try {
                wm.addView(this, params)
            } catch (_: WindowManager.BadTokenException) {
                return
            }
        }
        lastFrameMs = SystemClock.uptimeMillis()
        invalidate()
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun placeClassic(dx: Float = 0f, dy: Float = 0f) {
        val size = display.sizePx()
        val w = (size.x - params.width - dp(16)).coerceAtLeast(1)
        val h = (size.y - params.height - dp(112)).coerceAtLeast(1)
        fx = (fx + dx / w).coerceIn(0f, 1f)
        fy = (fy + dy / h).coerceIn(0f, 1f)
        params.x = if (peeking) {
            if (fx < .5f) 0 else size.x - params.width
        } else dp(8) + (fx * w).toInt()
        params.y = dp(8) + (fy * h).toInt()
        if (parent != null) wm.updateViewLayout(this, params)
    }

    override fun onConfigurationChanged(config: android.content.res.Configuration) {
        super.onConfigurationChanged(config)
        val size = display.sizePx()
        // B-13: keep topInset & bottomInset identical to start()/update().
        physics.configure(size.x.toFloat(), size.y.toFloat(), dp(OVERLAY_BOTTOM_INSET_DP).toFloat(), topInset = dp(OVERLAY_TOP_INSET_DP).toFloat())
        if (!use3dActive) placeClassic()
    }

    private var x0 = 0f
    private var y0 = 0f
    private var moving = false
    private val slop = ViewConfiguration.get(service).scaledTouchSlop
    private var held = false
    private val longPress = Runnable { if (!moving && isAttachedToWindow) performLongClick() }

    private fun setTucked(value: Boolean) {
        tucked = value
        position.edit().putBoolean("tucked", value).putFloat("x", fx).putFloat("y", fy).apply()
    }

    private fun refresh() {
        update(isAllowed, app.prefs.showAvatar.value, isWorking, app.prefs.use3dJolly.value)
    }

    private fun openMuseOrSelf() {
        val pm = service.packageManager
        val museIntent = pm.getLaunchIntentForPackage(MUSE_PACKAGE)
            ?: launcher.apps().firstOrNull { it.label.equals("Muse", ignoreCase = true) }
                ?.let { pm.getLaunchIntentForPackage(it.packageName) }
        val target = museIntent ?: Intent(service, MainActivity::class.java)
        runCatching { service.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    init {
        setOnClickListener {
            if (peeking) {
                setTucked(false)
                refresh()
            } else {
                // A-04: double-tap pets Jolly (heart); single-tap opens official Muse app.
                val now = SystemClock.uptimeMillis()
                if (use3dActive && now - lastTapMs <= DOUBLE_TAP_MS) {
                    removeCallbacks(launchMuse)
                    lastTapMs = 0L
                    physics.triggerPet()
                } else {
                    lastTapMs = now
                    if (use3dActive) physics.triggerHappy()
                    removeCallbacks(launchMuse)
                    postDelayed(launchMuse, DOUBLE_TAP_MS)
                }
            }
        }
        setOnLongClickListener {
            held = true
            suppressed = true
            removeCallbacks(launchMuse)
            setTucked(false)
            app.prefs.setAvatar(false)
            hide()
            // A-06: tell user where to bring Jolly back.
            Toast.makeText(service, "ジョリーを非表示にしました（設定 → 画面と音 で戻せます）", Toast.LENGTH_SHORT).show()
            true
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = event.rawX
                y0 = event.rawY
                moving = false
                held = false
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (held) return true
                val dx = event.rawX - x0
                val dy = event.rawY - y0
                if (moving || dx * dx + dy * dy > slop * slop) {
                    removeCallbacks(longPress)
                    if (!moving) {
                        if (peeking) {
                            setTucked(false)
                            refresh()
                        }
                        if (use3dActive) physics.beginDrag()
                    }
                    moving = true
                    if (use3dActive) {
                        physics.placeAt(physics.x + dx, physics.y + dy)
                        params.x = physics.x.toInt()
                        params.y = overlayY(physics.y) // B-12: unified offset
                        if (parent != null) wm.updateViewLayout(this, params)
                    } else {
                        placeClassic(dx, dy)
                    }
                    x0 = event.rawX
                    y0 = event.rawY
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    removeCallbacks(longPress)
                    if (moving) {
                        val edge = event.rawX <= dp(28) || event.rawX >= display.sizePx().x - dp(28)
                        fx = if (event.rawX < display.sizePx().x / 2f) 0f else 1f
                        setTucked(edge && !isWorking)
                        if (use3dActive) physics.endDrag()
                        refresh()
                    } else performClick()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                held = true
            }
        }
        return true
    }

    private val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
    private val pixels = IntArray(4096)
    private val clock = MuseClock()
    private val paintPixel = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = false }
    private val paint3d = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(46, 20, 20, 32) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 124, 96, 230)
        textSize = 26f
        isFakeBoldText = true
    }
    private val lamp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dest = Rect()
    private val shadowRect = RectF()

    override fun onDraw(canvas: Canvas) {
        val nowMs = SystemClock.uptimeMillis()
        val elapsedSec = nowMs / 1000.0
        if (use3dActive && sprites.available) {
            draw3d(canvas, nowMs, elapsedSec)
        } else {
            drawClassic(canvas, elapsedSec)
        }
    }

    private fun draw3d(canvas: Canvas, nowMs: Long, elapsedSec: Double) {
        val dt = ((nowMs - lastFrameMs).coerceIn(16L, 80L)) / 1000f
        lastFrameMs = nowMs
        val cal = Calendar.getInstance()
        val frame: JollyFrame = physics.step(
            dtSec = dt,
            working = isWorking,
            hasError = lastError,
            peeking = peeking,
            outfitMode = app.prefs.jollyOutfit.value,
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            monthOfYear = cal.get(Calendar.MONTH) + 1,
            liveliness = app.prefs.jollyLiveliness.value,
            weather = app.status.weatherHint.value,
        )
        // F-01: keep home-screen widget outfit synced with what Jolly is currently wearing.
        if (frame.wornOutfit != lastSyncedOutfit) {
            lastSyncedOutfit = frame.wornOutfit
            app.status.wornOutfit.value = frame.wornOutfit
            JollyWidgetProvider.updateAll(service)
        }
        if (!peeking && parent != null) {
            val nx = frame.x.toInt()
            val ny = overlayY(frame.y)
            // B-14: throttle Binder IPC layout pushes on tiny sub-2px drift.
            val movedEnough = abs(nx - params.x) >= 2 || abs(ny - params.y) >= 2
            val staleEnough = (nx != params.x || ny != params.y) && (nowMs - lastLayoutPushMs >= 50L)
            if (movedEnough || staleEnough) {
                params.x = nx
                params.y = ny
                lastLayoutPushMs = nowMs
                wm.updateViewLayout(this, params)
            }
        }
        val bm = sprites.frame(frame.state, elapsedSec, frame.wornOutfit)
        val w = width.toFloat()
        val h = height.toFloat()
        // Subtle contact shadow only when perched/grounded (lighter when strolling in air)
        if (!peeking) {
            val alphaMul = if (frame.airborne) 0.45f else 1f
            shadowPaint.alpha = (44 * alphaMul).toInt()
            val sw = w * 0.50f * frame.shadowScale
            val sh = dp(6).toFloat() * frame.shadowScale
            val sy = (h - dp(4)).coerceAtLeast(0f)
            shadowRect.set((w - sw) * 0.5f, sy - sh * 0.5f, (w + sw) * 0.5f, sy + sh * 0.5f)
            canvas.drawOval(shadowRect, shadowPaint)
        }
        if (bm != null) {
            val breath = if (frame.state == JollyState.IDLE || frame.state == JollyState.SLEEP || frame.state == JollyState.SIT) {
                JollyPhysics.breathScale(elapsedSec)
            } else 1f
            // A-02: smooth procedural motion per state (eliminates need for mixed-pose strobing!)
            var bobY = 0f; var extraTilt = 0f; var procSx = 1f; var procSy = 1f
            when (frame.state) {
                JollyState.WALK -> {
                    bobY = -abs(sin(elapsedSec * 7.5)).toFloat() * dp(3)
                    extraTilt = sin(elapsedSec * 7.5).toFloat() * 3.2f
                }
                JollyState.ROLL -> {
                    bobY = -abs(sin(elapsedSec * 10.0)).toFloat() * dp(2)
                    extraTilt = sin(elapsedSec * 10.0).toFloat() * 9.5f
                }
                JollyState.DANCE -> {
                    val b = abs(sin(elapsedSec * 6.5)).toFloat()
                    bobY = -b * dp(5)
                    extraTilt = sin(elapsedSec * 3.25).toFloat() * 7.0f
                    procSx = 1f + b * 0.04f; procSy = 1f - b * 0.04f
                }
                JollyState.WAVE -> extraTilt = sin(elapsedSec * 5.5).toFloat() * 5.5f
                JollyState.YAWN -> {
                    val yw = max(0.0, sin(elapsedSec * 2.6)).toFloat()
                    procSx = 1f - yw * 0.03f; procSy = 1f + yw * 0.06f
                }
                JollyState.TRIP -> {
                    bobY = abs(sin(elapsedSec * 7.0)).toFloat() * dp(2)
                    extraTilt = sin(elapsedSec * 14.0).toFloat() * 9.0f
                }
                JollyState.SIT -> { bobY = dp(2).toFloat(); procSx = 1.04f; procSy = 0.94f }
                JollyState.SHY_HAPPY -> {
                    bobY = -abs(sin(elapsedSec * 4.5)).toFloat() * dp(2)
                    extraTilt = sin(elapsedSec * 4.5).toFloat() * 4.5f
                }
                else -> {}
            }
            canvas.save()
            val pivotX = w * 0.5f
            val pivotY = h - dp(4)
            // B-10: mirror direction for JUMP_UP and FALL as well as WALK/ROLL.
            val flip = if (!frame.facingRight && (frame.state == JollyState.WALK || frame.state == JollyState.ROLL || frame.state == JollyState.JUMP_UP || frame.state == JollyState.FALL)) -1f else 1f
            if (!peeking && bobY != 0f) canvas.translate(0f, bobY)
            if (!peeking && (frame.tiltDeg != 0f || extraTilt != 0f)) {
                canvas.rotate(frame.tiltDeg + extraTilt, pivotX, pivotY)
            }
            canvas.scale(frame.scaleX * frame.spinScaleX * procSx * flip, frame.scaleY * breath * procSy, pivotX, pivotY)
            // Keep feet flush at canvas bottom edge (sprite has 5% bottom pad -> shift down slightly).
            val drawSize = (w * 0.98f).toInt()
            val left = ((w - drawSize) * 0.5f).toInt()
            val top = (h - drawSize + drawSize * 0.04f).toInt().coerceAtLeast(0)
            dest.set(left, top, left + drawSize, top + drawSize)
            if (peeking) {
                val px = if (fx < .5f) -width / 3 else width / 6
                dest.set(px, 0, px + width, width)
            }
            canvas.drawBitmap(bm, null, dest, paint3d)
            // F-04: soft seasonal accessory overlay when no dedicated WebP clip is packed yet.
            if (!peeking && sprites.needsAccessoryOverlay(frame.wornOutfit)) {
                drawSeasonalAccessory(canvas, frame.wornOutfit, dest)
            }
            canvas.restore()
        }
        if (frame.showDressBurst && !peeking) {
            val t = elapsedSec * 9.0
            val cx = w * 0.5f
            val cy = h * 0.45f
            val r = w * 0.36f
            val colors = intArrayOf(Color.rgb(255, 168, 200), Color.rgb(168, 198, 255), Color.rgb(255, 224, 130))
            for (i in 0 until 6) {
                val ang = t + i * (Math.PI / 3.0)
                textPaint.color = colors[i % colors.size]
                textPaint.alpha = 230
                textPaint.textSize = dp(12).toFloat()
                canvas.drawText("✦", cx + (r * cos(ang)).toFloat(), cy + (r * sin(ang)).toFloat(), textPaint)
            }
        } else if (frame.showNotify && !peeking) {
            // F-03: tiny pastel envelope/sparkle badge for allowlisted notifications (no text).
            textPaint.color = Color.argb(235, 110, 152, 255)
            textPaint.textSize = dp(12).toFloat()
            val drift = ((elapsedSec * 14) % 10).toFloat()
            textPaint.alpha = (235 - drift * 8).toInt().coerceIn(120, 240)
            canvas.drawText("✉✦", w * 0.56f, dp(17) - drift * 0.5f, textPaint)
        } else if (frame.showHeart && !peeking) {
            // A-04: affectionate floating heart on double-tap pet.
            textPaint.color = Color.argb(235, 255, 118, 168)
            textPaint.textSize = dp(14).toFloat()
            val drift = ((elapsedSec * 18) % 18).toFloat()
            textPaint.alpha = (240 - drift * 8).toInt().coerceIn(90, 240)
            canvas.drawText("♥", w * 0.66f, dp(20) - drift * 0.7f, textPaint)
        } else if (frame.showZzz && !peeking) {
            textPaint.color = Color.argb(210, 124, 96, 230)
            textPaint.textSize = dp(11).toFloat()
            val drift = ((elapsedSec * 12) % 16).toFloat()
            textPaint.alpha = (220 - drift * 8).toInt().coerceIn(80, 220)
            canvas.drawText("zZ", w * 0.68f, dp(18) - drift * 0.6f, textPaint)
        } else if (frame.showSparkle && !peeking) {
            textPaint.color = Color.argb(220, 150, 122, 240)
            textPaint.textSize = dp(12).toFloat()
            textPaint.alpha = (160 + (60 * kotlin.math.sin(elapsedSec * 6)).toInt()).coerceIn(90, 255)
            canvas.drawText("✦", w * 0.72f, dp(18).toFloat(), textPaint)
        }
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            val delay = when (frame.state) {
                JollyState.SLEEP -> 180L
                JollyState.IDLE, JollyState.LOUNGE, JollyState.SIT -> 90L
                else -> 33L
            }
            postInvalidateDelayed(delay)
        }
    }

    private fun drawSeasonalAccessory(canvas: Canvas, outfit: JollyOutfit, bounds: Rect) {
        val bw = bounds.width().toFloat()
        val bh = bounds.height().toFloat()
        val cx = bounds.centerX().toFloat()
        when (outfit) {
            JollyOutfit.SCARF -> {
                val top = bounds.top + bh * 0.58f
                val h = bh * 0.11f
                lamp.color = Color.rgb(218, 92, 84)
                shadowRect.set(cx - bw * 0.28f, top, cx + bw * 0.28f, top + h)
                canvas.drawRoundRect(shadowRect, h * 0.45f, h * 0.45f, lamp)
                // Cozy scarf tail + subtle cream stripe
                shadowRect.set(cx + bw * 0.06f, top + h * 0.65f, cx + bw * 0.19f, top + h * 2.15f)
                canvas.drawRoundRect(shadowRect, h * 0.30f, h * 0.30f, lamp)
                lamp.color = Color.argb(180, 255, 240, 220)
                shadowRect.set(cx - bw * 0.24f, top + h * 0.40f, cx + bw * 0.24f, top + h * 0.60f)
                canvas.drawRoundRect(shadowRect, h * 0.15f, h * 0.15f, lamp)
            }
            JollyOutfit.RIBBON -> {
                val ry = bounds.top + bh * 0.14f
                val rw = bw * 0.12f
                val rh = bh * 0.065f
                lamp.color = Color.rgb(142, 186, 252)
                shadowRect.set(cx - rw * 1.45f, ry - rh, cx - rw * 0.12f, ry + rh)
                canvas.drawOval(shadowRect, lamp)
                shadowRect.set(cx + rw * 0.12f, ry - rh, cx + rw * 1.45f, ry + rh)
                canvas.drawOval(shadowRect, lamp)
                lamp.color = Color.rgb(208, 228, 255)
                canvas.drawCircle(cx, ry, rh * 0.65f, lamp)
            }
            else -> {}
        }
    }

    private fun drawClassic(canvas: Canvas, elapsedSec: Double) {
        val side = width.toFloat()
        val pose = clock.pose(look, elapsedSec)
        if (MusePixel.render(MusePixel.Renderer.OVERLAY, pose, pixels)) {
            bitmap.setPixels(pixels, 0, 64, 0, 0, 64, 64)
            val inset = width / 12
            dest.set(inset, inset, width - inset, width - inset)
            if (peeking) {
                val left = if (fx < .5f) -width * 2 / 3 else 0
                dest.set(left, -width / 4, left + width * 5 / 3, width * 17 / 12)
            }
            canvas.drawBitmap(bitmap, null, dest, paintPixel)
        }
        lamp.color = Color.BLACK or (MusePixel.accent(look.mode, look.working) ?: Color.WHITE)
        if (!peeking) canvas.drawCircle(side / 2, side * .93f, side * .025f, lamp)
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            postInvalidateDelayed(if (look.mode == MuseMode.IDLE) 150L else 40L)
        }
    }

    companion object {
        const val MUSE_PACKAGE = "com.facebook.aura"
        private const val OVERLAY_TOP_INSET_DP = 72
        private const val OVERLAY_BOTTOM_INSET_DP = 92
        private const val DOUBLE_TAP_MS = 220L
    }
}
