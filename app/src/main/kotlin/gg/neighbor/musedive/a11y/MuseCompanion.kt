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
import gg.neighbor.musedive.R
import gg.neighbor.musedive.avatar.MuseClock
import gg.neighbor.musedive.avatar.MuseLook
import gg.neighbor.musedive.avatar.MuseMode
import gg.neighbor.musedive.avatar.MusePixel
import gg.neighbor.musedive.core.avatar.JollyFrame
import gg.neighbor.musedive.core.avatar.JollyPhysics
import gg.neighbor.musedive.core.avatar.JollyState
import gg.neighbor.musedive.core.avatar.Platform
import gg.neighbor.musedive.link.MuseLinkService
import gg.neighbor.musedive.museDive
import gg.neighbor.musedive.ui.MainActivity
import java.util.Calendar
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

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
    private val physics = JollyPhysics(spriteSize = dp(88).toFloat())

    private var fx = position.getFloat("x", 1f)
    private var fy = position.getFloat("y", .23f)
    private var tucked = position.getBoolean("tucked", false)
    private var peeking = false
    private var suppressed = false
    private var use3dActive = false
    private var lastFrameMs = 0L
    private var isAllowed = false
    private var isWorking = false
    private var lastError = false
    private var onHomeScreen = false
    private var lastPlatformScanMs = 0L

    private val flagsBase = Params.FLAG_NOT_FOCUSABLE or Params.FLAG_NOT_TOUCH_MODAL
    private val params = Params(0, 0, Params.TYPE_ACCESSIBILITY_OVERLAY, flagsBase, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        title = "Muse in Hand avatar"
    }
    private val scope = MainScope()
    private val screen = MutableStateFlow(true)
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screen.value = intent.action != Intent.ACTION_SCREEN_OFF &&
                !service.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        }
    }

    fun start() {
        val size = display.sizePx()
        physics.configure(size.x.toFloat(), size.y.toFloat(), dp(96).toFloat())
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
        scope.launch {
            combine(
                allowed,
                screen,
                app.prefs.showAvatar,
                app.status.working,
                app.prefs.use3dJolly,
            ) { ok, awake, resident, working, want3d ->
                update(ok && awake, resident, working, want3d)
            }.collect()
        }
    }

    fun stop() {
        scope.cancel()
        runCatching { service.unregisterReceiver(receiver) }
        hide()
        sprites.release()
    }

    fun hide() {
        removeCallbacks(longPress)
        if (parent != null) wm.removeViewImmediate(this)
    }

    fun onWindowChanged(packageName: String?) {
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
        val maxW = size.x * 0.92f
        val minW = dp(48).toFloat()
        val found = mutableListOf<Platform>()
        fun walk(node: AccessibilityNodeInfo, budget: IntArray) {
            if (budget[0]-- <= 0 || found.size >= 24) return
            if (node.isVisibleToUser && (node.isClickable || node.isLongClickable)) {
                val r = Rect().also(node::getBoundsInScreen)
                val w = r.width().toFloat()
                val h = r.height().toFloat()
                if (w in minW..maxW && h in dp(44).toFloat()..dp(220).toFloat() && r.top > dp(80)) {
                    found += Platform(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { walk(it, budget) }
            }
        }
        runCatching { walk(root, intArrayOf(240)) }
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
        val sz = dp(if (peeking) 48 else if (use3dActive) 88 else 84)
        params.width = sz
        params.height = sz + if (use3dActive && !peeking) dp(18) else 0
        if (use3dActive) {
            val size = display.sizePx()
            physics.configure(size.x.toFloat(), size.y.toFloat(), dp(96).toFloat())
            params.x = if (peeking) (if (fx < .5f) 0 else size.x - params.width) else physics.x.toInt()
            params.y = if (peeking) (dp(8) + (fy * (size.y - params.height - dp(112)).coerceAtLeast(1))).toInt() else physics.y.toInt()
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
        physics.configure(size.x.toFloat(), size.y.toFloat(), dp(96).toFloat())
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
                physics.triggerHappy()
                postDelayed({ openMuseOrSelf() }, 180L)
            }
        }
        setOnLongClickListener {
            held = true
            suppressed = true
            setTucked(false)
            app.prefs.setAvatar(false)
            hide()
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
                        params.y = physics.y.toInt()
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
            outfit = app.prefs.jollyOutfit.value,
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            monthOfYear = cal.get(Calendar.MONTH) + 1,
        )
        if (!peeking && parent != null) {
            val nx = frame.x.toInt()
            val ny = frame.y.toInt()
            if (nx != params.x || ny != params.y) {
                params.x = nx
                params.y = ny
                wm.updateViewLayout(this, params)
            }
        }
        val bm = sprites.frame(frame.state, elapsedSec)
        val w = width.toFloat()
        val h = height.toFloat()
        // Ground contact shadow
        if (!peeking) {
            val sw = w * 0.56f * frame.shadowScale
            val sh = dp(8).toFloat() * frame.shadowScale
            val sy = (h - dp(8)).coerceAtLeast(0f)
            shadowRect.set((w - sw) * 0.5f, sy - sh * 0.5f, (w + sw) * 0.5f, sy + sh * 0.5f)
            canvas.drawOval(shadowRect, shadowPaint)
        }
        if (bm != null) {
            val breath = if (frame.state == JollyState.IDLE || frame.state == JollyState.SLEEP) {
                JollyPhysics.breathScale(elapsedSec)
            } else 1f
            canvas.save()
            val pivotX = w * 0.5f
            val pivotY = h - dp(10)
            val flip = if (!frame.facingRight && (frame.state == JollyState.WALK || frame.state == JollyState.ROLL)) -1f else 1f
            canvas.scale(frame.scaleX * flip, frame.scaleY * breath, pivotX, pivotY)
            val drawSize = (w * 0.94f).toInt()
            val left = ((w - drawSize) * 0.5f).toInt()
            val top = (h - dp(12) - drawSize).toInt().coerceAtLeast(0)
            dest.set(left, top, left + drawSize, top + drawSize)
            if (peeking) {
                val px = if (fx < .5f) -width / 3 else width / 6
                dest.set(px, 0, px + width, width)
            }
            canvas.drawBitmap(bm, null, dest, paint3d)
            canvas.restore()
        }
        if (frame.showZzz && !peeking) {
            val drift = ((elapsedSec * 14) % 18).toFloat()
            textPaint.alpha = (220 - drift * 8).toInt().coerceIn(80, 220)
            canvas.drawText("zZ", w * 0.68f, dp(22) - drift * 0.6f, textPaint)
        }
        if (frame.showSparkle && !peeking) {
            textPaint.alpha = (160 + (60 * kotlin.math.sin(elapsedSec * 6)).toInt()).coerceIn(90, 255)
            canvas.drawText("✦", w * 0.72f, dp(24).toFloat(), textPaint)
        }
        if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
            val delay = when (frame.state) {
                JollyState.SLEEP -> 160L
                JollyState.IDLE, JollyState.LOUNGE -> 90L
                else -> 33L
            }
            postInvalidateDelayed(delay)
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
    }
}
