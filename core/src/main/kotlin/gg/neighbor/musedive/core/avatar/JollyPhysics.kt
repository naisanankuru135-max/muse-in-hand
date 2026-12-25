// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.avatar

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Calm, airy, outfit-persistent physics & state machine for Option-A Jolly.
 * Walks along rounded icon rims AND free mid-screen sky bands, hops gently,
 * sleeps rarely, and plays a spin-and-sparkle dress-up emote when swapping outfits.
 */
class JollyPhysics(
    private val spriteSize: Float,
    private val rng: Random = Random.Default,
) {
    var x: Float = 0f
        private set
    var y: Float = 0f
        private set
    var facingRight: Boolean = true
        private set
    var state: JollyState = JollyState.IDLE
        private set
    var wornOutfit: JollyOutfit = JollyOutfit.NONE
        private set

    private var screenW = 1080f; private var screenH = 2400f
    private var floorY = 2060f; private var skyMinY = 300f
    private var platforms: List<Platform> = emptyList()
    private var currentPlatform: Platform? = null
    private var airCruiseY: Float? = null
    private var vx = 0f; private var vy = 0f
    private var stateTimer = 3.2f; private var landTimer = 0f
    private var jumpCooldown = 8.5f; private var outfitTimer = 42f
    private var dressTimer = 0f; private var pendingOutfit: JollyOutfit? = null
    private var lastRequestedMode: JollyOutfit = JollyOutfit.AUTO
    private var scaleX = 1f; private var scaleY = 1f
    private var idleSeconds = 0f; private var onHomeScreen = false; private var targetX = 0f

    fun configure(width: Float, height: Float, bottomInset: Float, topInset: Float = spriteSize * 0.9f) {
        screenW = width.coerceAtLeast(spriteSize); screenH = height.coerceAtLeast(spriteSize)
        floorY = (screenH - bottomInset - spriteSize).coerceAtLeast(0f)
        skyMinY = topInset.coerceIn(0f, floorY * 0.5f)
        if (x == 0f && y == 0f) { x = screenW - spriteSize - 28f; y = (floorY * 0.45f).coerceIn(skyMinY, floorY); airCruiseY = y }
        else { x = x.coerceIn(0f, screenW - spriteSize); y = y.coerceIn(skyMinY, floorY) }
    }

    fun setPlatforms(newPlatforms: List<Platform>, homeScreen: Boolean) {
        onHomeScreen = homeScreen
        platforms = if (homeScreen) newPlatforms.filter { it.width >= spriteSize * 0.65f && it.top >= skyMinY + spriteSize * 0.3f && it.top <= floorY + spriteSize } else emptyList()
        if (currentPlatform != null && currentPlatform !in platforms) { currentPlatform = null; airCruiseY = y }
    }

    fun placeAt(newX: Float, newY: Float) {
        x = newX.coerceIn(0f, screenW - spriteSize); y = newY.coerceIn(skyMinY, floorY)
        vx = 0f; vy = 0f; currentPlatform = null; airCruiseY = y; idleSeconds = 0f
    }

    fun beginDrag() { state = JollyState.DRAG; vx = 0f; vy = 0f; scaleX = 1.04f; scaleY = 0.96f; idleSeconds = 0f }

    fun endDrag() {
        idleSeconds = 0f
        // Snap onto nearest rounded icon rim directly below feet, otherwise stay strolling in the air!
        val footX = x + spriteSize * 0.5f
        val snap = platforms
            .filter { footX in it.left..it.right && abs((it.top - spriteSize) - y) < spriteSize * 0.9f }
            .minByOrNull { abs((it.top - spriteSize) - y) }
        if (snap != null) {
            currentPlatform = snap
            airCruiseY = null
            y = (snap.top - spriteSize).coerceIn(skyMinY, floorY)
            state = JollyState.LAND
            landTimer = 0.20f
        } else {
            currentPlatform = null
            airCruiseY = y
            state = JollyState.IDLE
            stateTimer = 2.4f
        }
        scaleX = 1.10f
        scaleY = 0.90f
    }

    fun triggerHappy() {
        state = JollyState.HAPPY
        stateTimer = 1.0f
        idleSeconds = 0f
        vy = -210f
        scaleX = 0.94f
        scaleY = 1.07f
    }

    fun startDressUp(next: JollyOutfit) {
        if (next == wornOutfit && state != JollyState.DRESS_UP) return
        pendingOutfit = next
        state = JollyState.DRESS_UP
        dressTimer = DRESS_DURATION
        vx = 0f
        vy = -190f
        idleSeconds = 0f
    }

    fun step(
        dtSec: Float,
        working: Boolean,
        hasError: Boolean,
        peeking: Boolean,
        outfitMode: JollyOutfit,
        hourOfDay: Int,
        monthOfYear: Int,
    ): JollyFrame {
        val dt = dtSec.coerceIn(0.001f, 0.08f)
        if (peeking) return makeFrame(airborne = false, forceState = JollyState.PEEK)
        if (state == JollyState.DRAG) return makeFrame(airborne = true)
        if (working) {
            idleSeconds = 0f
            easeScale(dt)
            return makeFrame(airborne = false, forceState = JollyState.THINKING, sparkle = true)
        }
        if (hasError) {
            idleSeconds = 0f
            easeScale(dt)
            return makeFrame(airborne = false, forceState = JollyState.ERROR)
        }

        // Handle explicit manual outfit switch with a spin emote!
        if (outfitMode != lastRequestedMode) {
            lastRequestedMode = outfitMode
            if (outfitMode != JollyOutfit.AUTO) {
                startDressUp(outfitMode)
                outfitTimer = 60f
            }
        }

        // Active dress-up spin animation (swaps outfit cleanly halfway through spin!)
        if (state == JollyState.DRESS_UP) {
            dressTimer -= dt
            val prog = (1f - dressTimer / DRESS_DURATION).coerceIn(0f, 1f)
            if (prog >= 0.5f && pendingOutfit != null) {
                wornOutfit = pendingOutfit!!
                pendingOutfit = null
            }
            val hop = -sin(prog * PI).toFloat() * spriteSize * 0.24f
            val spin = abs(cos(prog.toDouble() * PI * 2.0)).toFloat().coerceAtLeast(0.18f)
            if (dressTimer <= 0f) {
                y = supportY()
                pickNextBehavior(hourOfDay)
            }
            return makeFrame(
                airborne = prog < 0.9f,
                yOverride = (supportY() + hop).coerceIn(skyMinY, floorY),
                spinScaleX = spin,
                dressBurst = true,
                sparkle = true,
            )
        }

        // Gentle parabolic jump between icon rims / sky bands
        if (state == JollyState.JUMP_UP || state == JollyState.FALL) {
            vy += GRAVITY * dt
            x = (x + vx * dt).coerceIn(0f, screenW - spriteSize)
            y = (y + vy * dt).coerceAtLeast(skyMinY)
            if (vy > 0f) state = JollyState.FALL
            val landing = supportY()
            if (y >= landing) {
                y = landing
                vy = 0f
                vx = 0f
                state = JollyState.LAND
                landTimer = 0.22f
                scaleX = 1.12f
                scaleY = 0.87f
            } else {
                scaleX = 0.96f
                scaleY = 1.05f
            }
            return makeFrame(airborne = state != JollyState.LAND)
        }

        if (state == JollyState.LAND) {
            landTimer -= dt
            easeScale(dt)
            if (landTimer <= 0f) pickNextBehavior(hourOfDay)
            return makeFrame(airborne = false)
        }

        if (state == JollyState.HAPPY) {
            stateTimer -= dt
            if (y < supportY() || vy < 0f) {
                vy += GRAVITY * dt
                y = min(supportY(), y + vy * dt)
            }
            easeScale(dt)
            if (stateTimer <= 0f) {
                y = supportY()
                vy = 0f
                pickNextBehavior(hourOfDay)
            }
            return makeFrame(airborne = y < supportY() - 2f, sparkle = true)
        }

        // Grounded / sky-cruise calm actions
        idleSeconds += dt
        jumpCooldown -= dt
        stateTimer -= dt
        if (outfitMode == JollyOutfit.AUTO) outfitTimer -= dt
        easeScale(dt)

        if (state == JollyState.WALK || state == JollyState.ROLL) {
            val speed = if (state == JollyState.ROLL) 145f else 82f
            val dir = if (targetX >= x) 1f else -1f
            facingRight = dir > 0f
            val stepPx = dir * speed * dt
            val nextX = x + stepPx
            val minX = currentPlatform?.let { it.left.coerceAtLeast(0f) } ?: 0f
            val maxX = currentPlatform?.let { (it.right - spriteSize).coerceAtLeast(minX) } ?: (screenW - spriteSize)
            if (abs(targetX - x) <= abs(stepPx) || nextX <= minX || nextX >= maxX) {
                x = nextX.coerceIn(minX, maxX)
                stateTimer = 0f
            } else x = nextX
            y = supportY()
        }

        // Auto wardrobe swap every ~40–75 seconds (keeps outfits ON while walking & hopping!)
        if (outfitMode == JollyOutfit.AUTO && outfitTimer <= 0f) {
            outfitTimer = 42f + rng.nextFloat() * 34f
            val next = pickAutoOutfit(hourOfDay, monthOfYear)
            if (next != wornOutfit) {
                startDressUp(next)
                return makeFrame(airborne = true, dressBurst = true, sparkle = true)
            }
        }

        // Calm, infrequent hops (every 7–14s) to icon rims OR open sky lanes!
        if (jumpCooldown <= 0f && state != JollyState.SLEEP && state != JollyState.LOUNGE) {
            if (tryHop()) return makeFrame(airborne = true)
        }

        if (stateTimer <= 0f) pickNextBehavior(hourOfDay)
        return makeFrame(
            airborne = currentPlatform == null && airCruiseY != null && airCruiseY!! < floorY - 12f,
            zzz = state == JollyState.SLEEP || state == JollyState.YAWN,
            sparkle = state == JollyState.DANCE || state == JollyState.SHY_HAPPY || wornOutfit == JollyOutfit.SUNGLASSES,
        )
    }

    private fun tryHop(): Boolean {
        jumpCooldown = 7.0f + rng.nextFloat() * 7.0f
        val wantIcon = onHomeScreen && platforms.isNotEmpty() && rng.nextFloat() < 0.65f
        val destX: Float
        val destY: Float
        if (wantIcon) {
            val dest = platforms.filter { abs(it.centerX - spriteSize * 0.5f - x) in (spriteSize * 0.5f)..(screenW * 0.72f) }
                .randomOrNull(rng) ?: return false
            destX = (dest.centerX - spriteSize * 0.5f).coerceIn(0f, screenW - spriteSize)
            destY = (dest.top - spriteSize).coerceIn(skyMinY, floorY)
            currentPlatform = dest
            airCruiseY = null
        } else {
            destX = rng.nextFloat() * (screenW - spriteSize).coerceAtLeast(1f)
            destY = skyMinY + rng.nextFloat() * (floorY - skyMinY).coerceAtLeast(1f)
            currentPlatform = null
            airCruiseY = destY
        }
        val peakY = max(skyMinY, min(y, destY) - spriteSize * 0.78f)
        val dyUp = (y - peakY).coerceAtLeast(45f)
        val vy0 = -sqrt(2f * GRAVITY * dyUp)
        val tTotal = ((-vy0 / GRAVITY) + sqrt(2f * GRAVITY * (destY - peakY).coerceAtLeast(30f)) / GRAVITY).coerceAtLeast(0.42f)
        vx = (destX - x) / tTotal
        vy = vy0
        facingRight = vx >= 0f
        state = JollyState.JUMP_UP
        return true
    }

    private fun pickAutoOutfit(hour: Int, month: Int): JollyOutfit =
        JollyBehavior.pickAutoOutfit(hour, month, rng)

    private fun pickNextBehavior(hourOfDay: Int) {
        val (next, dur) = JollyBehavior.pickNextAction(hourOfDay, idleSeconds, rng)
        state = next
        stateTimer = dur
        if (next == JollyState.WALK || next == JollyState.ROLL) pickWalkTarget()
    }

    private fun pickWalkTarget() {
        val p = currentPlatform
        targetX = if (p != null && p.width > spriteSize * 1.1f) {
            p.left + rng.nextFloat() * (p.width - spriteSize)
        } else rng.nextFloat() * (screenW - spriteSize).coerceAtLeast(1f)
    }

    private fun supportY(): Float =
        currentPlatform?.let { (it.top - spriteSize).coerceIn(skyMinY, floorY) }
            ?: airCruiseY?.coerceIn(skyMinY, floorY) ?: floorY

    private fun easeScale(dt: Float) {
        val k = min(1f, dt * 8f)
        scaleX += (1f - scaleX) * k
        scaleY += (1f - scaleY) * k
    }

    private fun makeFrame(
        airborne: Boolean,
        zzz: Boolean = false,
        sparkle: Boolean = false,
        dressBurst: Boolean = false,
        spinScaleX: Float = 1f,
        yOverride: Float? = null,
        forceState: JollyState? = null,
    ): JollyFrame {
        val dy = yOverride ?: y
        val sy = supportY()
        val shadowScale = (1f - max(0f, sy - dy) / (spriteSize * 3.0f)).coerceIn(0.35f, 1f)
        return JollyFrame(x, dy, scaleX, scaleY, facingRight, forceState ?: state, wornOutfit, airborne, shadowScale, zzz, sparkle, dressBurst, spinScaleX)
    }

    companion object {
        private const val GRAVITY = 1200f
        private const val DRESS_DURATION = 0.85f
        fun breathScale(timeSec: Double): Float = 1f + 0.022f * sin(timeSec * PI * 0.85).toFloat()
    }
}
