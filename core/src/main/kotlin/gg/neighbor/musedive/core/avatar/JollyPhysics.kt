// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.avatar

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Calm, airy, outfit-persistent physics & state machine for Option-A Jolly.
 * Supports 2D diagonal sky strolling, narrow icon-rim safety, smooth easeInOut dress-up spin,
 * double-tap petting hearts, and configurable liveliness.
 */
class JollyPhysics(
    spriteSize: Float,
    private val rng: Random = Random.Default,
) {
    private var spriteSize: Float = spriteSize
    var x: Float = 0f; private set
    var y: Float = 0f; private set
    var facingRight: Boolean = true; private set
    var state: JollyState = JollyState.IDLE; private set
    var wornOutfit: JollyOutfit = JollyOutfit.NONE; private set

    private var screenW = 1080f; private var screenH = 2400f
    private var floorY = 2060f; private var skyMinY = 300f
    private var platforms: List<Platform> = emptyList()
    private var currentPlatform: Platform? = null
    private var airCruiseY: Float? = null
    private var vx = 0f; private var vy = 0f
    private var stateTimer = 2.6f; private var landTimer = 0f; private var heartTimer = 0f; private var notifyTimer = 0f
    private var jumpCooldown = 9.5f; private var outfitTimer = 42f
    private var dressTimer = 0f; private var pendingOutfit: JollyOutfit? = null
    private var lastRequestedMode: JollyOutfit = JollyOutfit.AUTO
    private var outfitInitialized = false
    private var scaleX = 1f; private var scaleY = 1f; private var walkTilt = 0f
    private var idleSeconds = 0f; private var onHomeScreen = false
    private var targetX = 0f; private var targetY = 0f

    fun setSpriteSize(newSize: Float) {
        spriteSize = newSize.coerceAtLeast(32f)
        x = x.coerceIn(0f, (screenW - spriteSize).coerceAtLeast(0f))
        y = y.coerceIn(skyMinY, floorY)
    }

    fun configure(width: Float, height: Float, bottomInset: Float, topInset: Float = spriteSize * 0.9f) {
        screenW = width.coerceAtLeast(spriteSize); screenH = height.coerceAtLeast(spriteSize)
        floorY = (screenH - bottomInset - spriteSize).coerceAtLeast(0f)
        skyMinY = topInset.coerceIn(0f, floorY * 0.5f)
        if (x == 0f && y == 0f) {
            x = (screenW - spriteSize - 28f).coerceAtLeast(0f); y = (floorY * 0.45f).coerceIn(skyMinY, floorY); airCruiseY = y
        } else {
            x = x.coerceIn(0f, (screenW - spriteSize).coerceAtLeast(0f)); y = y.coerceIn(skyMinY, floorY)
            airCruiseY = airCruiseY?.coerceIn(skyMinY, floorY)
        }
    }

    fun setPlatforms(newPlatforms: List<Platform>, homeScreen: Boolean) {
        onHomeScreen = homeScreen
        platforms = if (homeScreen) newPlatforms.filter { it.width >= spriteSize * 0.65f && it.top >= skyMinY + spriteSize * 0.3f && it.top <= floorY + spriteSize } else emptyList()
        if (currentPlatform != null && currentPlatform !in platforms) { currentPlatform = null; airCruiseY = y }
    }

    fun placeAt(newX: Float, newY: Float) {
        x = newX.coerceIn(0f, (screenW - spriteSize).coerceAtLeast(0f)); y = newY.coerceIn(skyMinY, floorY)
        vx = 0f; vy = 0f; walkTilt = 0f; currentPlatform = null; airCruiseY = y; idleSeconds = 0f
    }

    fun beginDrag() { state = JollyState.DRAG; vx = 0f; vy = 0f; walkTilt = 0f; scaleX = 1.04f; scaleY = 0.96f; idleSeconds = 0f }

    fun endDrag() {
        idleSeconds = 0f; walkTilt = 0f
        val footX = x + spriteSize * 0.5f
        val snap = platforms.filter { footX in it.left..it.right && abs((it.top - spriteSize) - y) < spriteSize * 0.9f }
            .minByOrNull { abs((it.top - spriteSize) - y) }
        if (snap != null) {
            currentPlatform = snap; airCruiseY = null; y = (snap.top - spriteSize).coerceIn(skyMinY, floorY)
            state = JollyState.LAND; landTimer = 0.20f
        } else {
            currentPlatform = null; airCruiseY = y; state = JollyState.IDLE; stateTimer = 2.0f
        }
        scaleX = 1.10f; scaleY = 0.90f
    }

    fun triggerHappy() { state = JollyState.HAPPY; stateTimer = 1.0f; idleSeconds = 0f; walkTilt = 0f; vy = -210f; scaleX = 0.94f; scaleY = 1.07f }

    /** Double-tap affectionate pet reaction with floating heart (A-04). */
    fun triggerPet() { state = JollyState.SHY_HAPPY; stateTimer = 1.6f; heartTimer = 1.8f; idleSeconds = 0f; walkTilt = 0f; vy = -150f; scaleX = 1.06f; scaleY = 0.94f }

    /** F-03: subtle envelope/sparkle reaction when an allowlisted notification arrives (no text). */
    fun triggerNotifyReaction() {
        notifyTimer = 2.8f; idleSeconds = 0f
        if (state != JollyState.DRAG && state != JollyState.DRESS_UP && state != JollyState.SLEEP) {
            scaleX = 0.95f; scaleY = 1.06f
        }
    }

    fun startDressUp(next: JollyOutfit) {
        if (next == wornOutfit && state != JollyState.DRESS_UP) return
        pendingOutfit = next; state = JollyState.DRESS_UP; dressTimer = DRESS_DURATION; vx = 0f; vy = -180f; walkTilt = 0f; idleSeconds = 0f
    }

    fun step(
        dtSec: Float, working: Boolean, hasError: Boolean, peeking: Boolean,
        outfitMode: JollyOutfit, hourOfDay: Int, monthOfYear: Int,
        liveliness: JollyLiveliness = JollyLiveliness.NORMAL,
        weather: JollyWeather = JollyWeather.UNKNOWN,
    ): JollyFrame {
        val dt = dtSec.coerceIn(0.001f, 0.08f)
        if (heartTimer > 0f) heartTimer = max(0f, heartTimer - dt)
        if (notifyTimer > 0f) notifyTimer = max(0f, notifyTimer - dt)
        if (!outfitInitialized) {
            outfitInitialized = true; lastRequestedMode = outfitMode
            if (outfitMode != JollyOutfit.AUTO) wornOutfit = outfitMode // B-04: no bare flash on restart
        }
        if (peeking) return makeFrame(airborne = false, forceState = JollyState.PEEK)
        if (state == JollyState.DRAG) return makeFrame(airborne = true)
        if (working) { idleSeconds = 0f; walkTilt = 0f; easeScale(dt); return makeFrame(airborne = false, forceState = JollyState.THINKING, sparkle = true) }
        if (hasError) { idleSeconds = 0f; walkTilt = 0f; easeScale(dt); return makeFrame(airborne = false, forceState = JollyState.ERROR) }

        if (outfitMode != lastRequestedMode) {
            lastRequestedMode = outfitMode
            if (outfitMode != JollyOutfit.AUTO) { startDressUp(outfitMode); outfitTimer = 60f }
            else outfitTimer = 12f + rng.nextFloat() * 10f // B-05: resume auto swap promptly
        }
        if (state == JollyState.DRESS_UP) return stepDressUp(dt, hourOfDay, liveliness)
        if (state == JollyState.JUMP_UP || state == JollyState.FALL) return stepJump(dt, hourOfDay, liveliness)
        if (state == JollyState.LAND) {
            landTimer -= dt; easeScale(dt); if (landTimer <= 0f) pickNextBehavior(hourOfDay, liveliness)
            return makeFrame(airborne = false)
        }
        if (state == JollyState.HAPPY || (state == JollyState.SHY_HAPPY && heartTimer > 0f)) {
            stateTimer -= dt
            if (y < supportY() || vy < 0f) { vy += GRAVITY * dt; y = min(supportY(), y + vy * dt) }
            easeScale(dt)
            if (stateTimer <= 0f) { y = supportY(); vy = 0f; pickNextBehavior(hourOfDay, liveliness) }
            return makeFrame(airborne = y < supportY() - 2f, sparkle = state == JollyState.HAPPY)
        }

        idleSeconds += dt; jumpCooldown -= dt; stateTimer -= dt
        if (outfitMode == JollyOutfit.AUTO) outfitTimer -= dt
        easeScale(dt)
        if (state == JollyState.WALK || state == JollyState.ROLL) stepWalk(dt, liveliness) else walkTilt = 0f
        if (outfitMode == JollyOutfit.AUTO && outfitTimer <= 0f) {
            outfitTimer = 42f + rng.nextFloat() * 34f
            val next = JollyBehavior.pickAutoOutfit(hourOfDay, monthOfYear, rng, weather)
            if (next != wornOutfit) { startDressUp(next); return makeFrame(airborne = true, dressBurst = true, sparkle = true) }
        }
        val canHop = state != JollyState.SLEEP && state != JollyState.LOUNGE && !(state == JollyState.WALK && stateTimer > 1.0f)
        if (jumpCooldown <= 0f && canHop && tryHop(liveliness)) return makeFrame(airborne = true)
        if (stateTimer <= 0f) pickNextBehavior(hourOfDay, liveliness)
        return makeFrame(
            airborne = currentPlatform == null && airCruiseY != null && airCruiseY!! < floorY - 12f,
            zzz = state == JollyState.SLEEP || state == JollyState.YAWN,
            sparkle = state == JollyState.DANCE || state == JollyState.SHY_HAPPY || wornOutfit == JollyOutfit.SUNGLASSES,
        )
    }

    private fun stepDressUp(dt: Float, hourOfDay: Int, liveliness: JollyLiveliness): JollyFrame {
        dressTimer -= dt
        val prog = (1f - dressTimer / DRESS_DURATION).coerceIn(0f, 1f)
        val eased = prog * prog * (3f - 2f * prog) // A-05: easeInOut spin
        if (prog >= 0.5f && pendingOutfit != null) { wornOutfit = pendingOutfit!!; pendingOutfit = null; scaleX = 1.12f; scaleY = 0.88f }
        else easeScale(dt)
        val hop = -sin(prog * PI).toFloat() * spriteSize * 0.22f
        val spin = abs(cos(eased.toDouble() * PI * 2.0)).toFloat().coerceAtLeast(0.18f)
        if (dressTimer <= 0f) { y = supportY(); pickNextBehavior(hourOfDay, liveliness) }
        return makeFrame(airborne = prog < 0.9f, yOverride = (supportY() + hop).coerceIn(skyMinY, floorY), spinScaleX = spin, dressBurst = true, sparkle = true)
    }

    private fun stepJump(dt: Float, hourOfDay: Int, liveliness: JollyLiveliness): JollyFrame {
        vy += GRAVITY * dt
        x = (x + vx * dt).coerceIn(0f, (screenW - spriteSize).coerceAtLeast(0f)); y = (y + vy * dt).coerceAtLeast(skyMinY)
        if (vy > 0f) state = JollyState.FALL
        val landing = supportY()
        if (y >= landing) {
            y = landing; vy = 0f; vx = 0f; walkTilt = 0f
            state = JollyState.LAND; landTimer = 0.22f; scaleX = 1.12f; scaleY = 0.87f
        } else { scaleX = 0.96f; scaleY = 1.05f }
        return makeFrame(airborne = state != JollyState.LAND)
    }

    private fun stepWalk(dt: Float, liveliness: JollyLiveliness) {
        val speed = (if (state == JollyState.ROLL) 148f else 88f) * liveliness.walkSpeedMul
        val maxX = (screenW - spriteSize).coerceAtLeast(0f)
        val p = currentPlatform
        if (p != null) {
            val minX = p.left.coerceAtLeast(0f); val pMaxX = (p.right - spriteSize).coerceAtLeast(minX)
            val dir = if (targetX >= x) 1f else -1f
            facingRight = dir > 0f; walkTilt = 0f
            val stepPx = dir * speed * dt; val nextX = x + stepPx
            if (abs(targetX - x) <= abs(stepPx) || nextX <= minX || nextX >= pMaxX) { x = nextX.coerceIn(minX, pMaxX); stateTimer = 0f }
            else x = nextX
            y = supportY()
        } else {
            val dx = targetX - x; val dy = targetY - y; val dist = hypot(dx, dy); val stepPx = speed * dt
            if (dist <= stepPx || dist < 4f) { x = targetX.coerceIn(0f, maxX); y = targetY.coerceIn(skyMinY, floorY); airCruiseY = y; walkTilt = 0f; stateTimer = 0f }
            else {
                val ux = dx / dist; val uy = dy / dist
                facingRight = ux >= -0.02f
                x = (x + ux * stepPx).coerceIn(0f, maxX); y = (y + uy * stepPx).coerceIn(skyMinY, floorY); airCruiseY = y
                walkTilt = (uy * 8.0f * (if (facingRight) 1f else -1f)).coerceIn(-8f, 8f)
            }
        }
    }

    private fun tryHop(liveliness: JollyLiveliness): Boolean {
        jumpCooldown = (8.5f + rng.nextFloat() * 7.5f) * liveliness.jumpCooldownScale
        val wantIcon = onHomeScreen && platforms.isNotEmpty() && rng.nextFloat() < 0.60f
        val destX: Float; val destY: Float
        if (wantIcon) {
            val dest = platforms.filter { abs(it.centerX - spriteSize * 0.5f - x) in (spriteSize * 0.5f)..(screenW * 0.72f) }.randomOrNull(rng) ?: return false
            destX = (dest.centerX - spriteSize * 0.5f).coerceIn(0f, (screenW - spriteSize).coerceAtLeast(0f))
            destY = (dest.top - spriteSize).coerceIn(skyMinY, floorY); currentPlatform = dest; airCruiseY = null
        } else {
            destX = rng.nextFloat() * (screenW - spriteSize).coerceAtLeast(1f)
            destY = skyMinY + rng.nextFloat() * (floorY - skyMinY).coerceAtLeast(1f); currentPlatform = null; airCruiseY = destY
        }
        val peakY = max(skyMinY, min(y, destY) - spriteSize * 0.74f)
        val vy0 = -sqrt(2f * GRAVITY * (y - peakY).coerceAtLeast(45f))
        val tTotal = ((-vy0 / GRAVITY) + sqrt(2f * GRAVITY * (destY - peakY).coerceAtLeast(30f)) / GRAVITY).coerceAtLeast(0.42f)
        vx = (destX - x) / tTotal; vy = vy0; walkTilt = 0f; facingRight = vx >= 0f; state = JollyState.JUMP_UP
        return true
    }

    private fun pickNextBehavior(hourOfDay: Int, liveliness: JollyLiveliness) {
        val (next, dur) = JollyBehavior.pickNextAction(hourOfDay, idleSeconds, rng, liveliness)
        state = next; stateTimer = dur; walkTilt = 0f
        if ((next == JollyState.WALK || next == JollyState.ROLL) && !pickWalkTarget()) {
            state = if (rng.nextFloat() < 0.5f) JollyState.WAVE else JollyState.DANCE // B-06
            stateTimer = 2.0f + rng.nextFloat() * 1.4f
            if (onHomeScreen && rng.nextFloat() < 0.45f) tryHop(liveliness)
        }
    }

    private fun pickWalkTarget(): Boolean {
        val p = currentPlatform
        if (p != null) {
            val minX = p.left.coerceAtLeast(0f); val maxX = (p.right - spriteSize).coerceAtLeast(minX)
            if (maxX - minX < spriteSize * 0.25f) return false // B-06
            targetX = minX + rng.nextFloat() * (maxX - minX); targetY = (p.top - spriteSize).coerceIn(skyMinY, floorY)
            return true
        }
        targetX = rng.nextFloat() * (screenW - spriteSize).coerceAtLeast(1f)
        val dyRange = (floorY - skyMinY).coerceAtLeast(1f) * 0.42f
        targetY = (y + (rng.nextFloat() * 2f - 1f) * dyRange).coerceIn(skyMinY, floorY)
        return true
    }

    private fun supportY(): Float = currentPlatform?.let { (it.top - spriteSize).coerceIn(skyMinY, floorY) } ?: airCruiseY?.coerceIn(skyMinY, floorY) ?: floorY
    private fun easeScale(dt: Float) { val k = min(1f, dt * 8f); scaleX += (1f - scaleX) * k; scaleY += (1f - scaleY) * k }

    private fun makeFrame(
        airborne: Boolean, zzz: Boolean = false, sparkle: Boolean = false,
        dressBurst: Boolean = false, spinScaleX: Float = 1f, yOverride: Float? = null, forceState: JollyState? = null,
    ): JollyFrame {
        val dy = yOverride ?: y
        val shadowScale = (1f - max(0f, supportY() - dy) / (spriteSize * 3.0f)).coerceIn(0.35f, 1f)
        return JollyFrame(
            x = x, y = dy, scaleX = scaleX, scaleY = scaleY, facingRight = facingRight,
            state = forceState ?: state, wornOutfit = wornOutfit, airborne = airborne,
            shadowScale = shadowScale, showZzz = zzz, showSparkle = sparkle,
            showDressBurst = dressBurst, spinScaleX = spinScaleX, showHeart = heartTimer > 0f, tiltDeg = walkTilt, showNotify = notifyTimer > 0f,
        )
    }

    companion object {
        private const val GRAVITY = 1200f
        private const val DRESS_DURATION = 1.0f
        fun breathScale(timeSec: Double): Float = 1f + 0.022f * sin(timeSec * PI * 0.85).toFloat()
    }
}
