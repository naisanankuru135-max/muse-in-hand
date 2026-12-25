// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.avatar

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Energetic, battery-friendly 2D physics for the 3D Jolly overlay.
 * Walks along home-screen icon/widget platforms and hops between them on parabolic arcs.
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

    private var screenW: Float = 1080f
    private var screenH: Float = 2400f
    private var floorY: Float = 2160f
    private var platforms: List<Platform> = emptyList()
    private var currentPlatform: Platform? = null

    private var vx: Float = 0f
    private var vy: Float = 0f
    private var stateTimer: Float = 2.0f
    private var landTimer: Float = 0f
    private var jumpCooldown: Float = 2.2f
    private var scaleX: Float = 1f
    private var scaleY: Float = 1f
    private var idleSeconds: Float = 0f
    private var onHomeScreen: Boolean = false
    private var targetX: Float = 0f

    fun configure(width: Float, height: Float, bottomInset: Float) {
        screenW = width.coerceAtLeast(spriteSize)
        screenH = height.coerceAtLeast(spriteSize)
        floorY = (screenH - bottomInset - spriteSize).coerceAtLeast(0f)
        if (x == 0f && y == 0f) {
            x = screenW - spriteSize - 24f
            y = floorY
        } else {
            x = x.coerceIn(0f, screenW - spriteSize)
            y = y.coerceIn(0f, floorY)
        }
    }

    fun setPlatforms(newPlatforms: List<Platform>, homeScreen: Boolean) {
        onHomeScreen = homeScreen
        platforms = if (homeScreen) {
            newPlatforms.filter { it.width >= spriteSize * 0.6f && it.top >= spriteSize * 0.8f && it.top <= floorY + spriteSize * 0.5f }
        } else {
            emptyList()
        }
        if (currentPlatform != null && !platforms.contains(currentPlatform)) {
            currentPlatform = null
        }
    }

    fun placeAt(newX: Float, newY: Float) {
        x = newX.coerceIn(0f, screenW - spriteSize)
        y = newY.coerceIn(0f, floorY)
        vx = 0f
        vy = 0f
        currentPlatform = null
        idleSeconds = 0f
    }

    fun beginDrag() {
        state = JollyState.DRAG
        vx = 0f
        vy = 0f
        scaleX = 1.04f
        scaleY = 0.96f
        idleSeconds = 0f
    }

    fun endDrag() {
        idleSeconds = 0f
        state = if (y < supportY() - 8f) JollyState.FALL else JollyState.LAND
        landTimer = 0.18f
        scaleX = 1.12f
        scaleY = 0.88f
    }

    fun triggerHappy() {
        state = JollyState.HAPPY
        stateTimer = 0.95f
        idleSeconds = 0f
        vy = -260f
        scaleX = 0.94f
        scaleY = 1.08f
    }

    fun step(
        dtSec: Float,
        working: Boolean,
        hasError: Boolean,
        peeking: Boolean,
        outfit: JollyOutfit,
        hourOfDay: Int,
        monthOfYear: Int,
    ): JollyFrame {
        val dt = dtSec.coerceIn(0.001f, 0.08f)
        if (peeking) {
            return JollyFrame(x, y, 1f, 1f, facingRight, JollyState.PEEK, false, y + spriteSize, 0.7f, false, false)
        }
        if (state == JollyState.DRAG) {
            return JollyFrame(x, y, scaleX, scaleY, facingRight, JollyState.DRAG, true, supportY() + spriteSize, 0.45f, false, false)
        }
        if (working) {
            idleSeconds = 0f
            easeScale(dt)
            return JollyFrame(x, y, scaleX, scaleY, facingRight, JollyState.THINKING, false, y + spriteSize, 0.9f, false, true)
        }
        if (hasError) {
            idleSeconds = 0f
            easeScale(dt)
            return JollyFrame(x, y, scaleX, scaleY, facingRight, JollyState.ERROR, false, y + spriteSize, 0.9f, false, false)
        }
        // Apply explicit manual outfit immediately when user picks one in Settings.
        val forced = when (outfit) {
            JollyOutfit.NIGHTCAP -> JollyState.SLEEP
            JollyOutfit.BEANIE -> JollyState.BEANIE
            JollyOutfit.RAINCOAT -> JollyState.RAINCOAT
            else -> null
        }
        if (forced != null && state != forced) {
            state = forced
            stateTimer = 8f
        }

        // Handle jumping / falling arc
        if (state == JollyState.JUMP_UP || state == JollyState.FALL) {
            vy += GRAVITY * dt
            x = (x + vx * dt).coerceIn(0f, screenW - spriteSize)
            y += vy * dt
            if (vy > 0f) state = JollyState.FALL
            val landing = findLandingY(y)
            if (y >= landing) {
                y = landing
                vy = 0f
                vx = 0f
                state = JollyState.LAND
                landTimer = 0.22f
                scaleX = 1.15f
                scaleY = 0.84f
            } else {
                scaleX = 0.94f
                scaleY = 1.07f
            }
            return frame(airborne = state != JollyState.LAND)
        }

        if (state == JollyState.LAND) {
            landTimer -= dt
            easeScale(dt)
            if (landTimer <= 0f) pickNextBehavior(outfit, hourOfDay, monthOfYear)
            return frame(airborne = false)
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
                pickNextBehavior(outfit, hourOfDay, monthOfYear)
            }
            return frame(airborne = y < supportY() - 2f, sparkle = true)
        }

        // Grounded movement / idle / roll / lounge / cool / sleep
        idleSeconds += dt
        jumpCooldown -= dt
        stateTimer -= dt
        easeScale(dt)

        if (state == JollyState.WALK || state == JollyState.ROLL) {
            val speed = if (state == JollyState.ROLL) 190f else 115f
            val dir = if (targetX >= x) 1f else -1f
            facingRight = dir > 0f
            val stepPx = dir * speed * dt
            val nextX = x + stepPx
            val minX = currentPlatform?.let { it.left.coerceAtLeast(0f) } ?: 0f
            val maxX = currentPlatform?.let { (it.right - spriteSize).coerceAtLeast(minX) } ?: (screenW - spriteSize)
            if (kotlin.math.abs(targetX - x) <= kotlin.math.abs(stepPx) || nextX <= minX || nextX >= maxX) {
                x = nextX.coerceIn(minX, maxX)
                stateTimer = 0f
            } else {
                x = nextX
            }
            y = supportY()
        }

        // Trigger jump across platforms on home screen!
        if (onHomeScreen && platforms.isNotEmpty() && jumpCooldown <= 0f && state != JollyState.SLEEP) {
            if (tryJumpToPlatform()) return frame(airborne = true)
        }

        if (stateTimer <= 0f) {
            pickNextBehavior(outfit, hourOfDay, monthOfYear)
        }

        return frame(airborne = false, zzz = state == JollyState.SLEEP, sparkle = state == JollyState.COOL)
    }

    private fun tryJumpToPlatform(): Boolean {
        val candidates = platforms.filter {
            val cx = it.centerX - spriteSize * 0.5f
            val dx = kotlin.math.abs(cx - x)
            dx in (spriteSize * 0.6f)..(screenW * 0.72f)
        }
        val dest = candidates.randomOrNull(rng) ?: return false
        val destX = (dest.centerX - spriteSize * 0.5f).coerceIn(0f, screenW - spriteSize)
        val destY = (dest.top - spriteSize).coerceIn(0f, floorY)
        val peakY = min(y, destY) - (spriteSize * 1.15f)
        val dyUp = (y - peakY).coerceAtLeast(60f)
        val vy0 = -kotlin.math.sqrt(2f * GRAVITY * dyUp)
        val tUp = -vy0 / GRAVITY
        val dyDown = (destY - peakY).coerceAtLeast(40f)
        val tDown = kotlin.math.sqrt(2f * GRAVITY * dyDown) / GRAVITY
        val totalT = (tUp + tDown).coerceAtLeast(0.35f)
        vx = (destX - x) / totalT
        vy = vy0
        facingRight = vx >= 0f
        currentPlatform = dest
        state = JollyState.JUMP_UP
        jumpCooldown = 2.6f + rng.nextFloat() * 3.0f
        return true
    }

    private fun pickNextBehavior(outfit: JollyOutfit, hourOfDay: Int, monthOfYear: Int) {
        val night = hourOfDay >= 22 || hourOfDay < 6
        if (outfit == JollyOutfit.NIGHTCAP || (outfit == JollyOutfit.AUTO && (night || idleSeconds > 180f))) {
            state = JollyState.SLEEP
            stateTimer = 8f + rng.nextFloat() * 6f
            return
        }
        if (outfit == JollyOutfit.BEANIE) {
            state = JollyState.BEANIE
            stateTimer = 5f + rng.nextFloat() * 4f
            return
        }
        if (outfit == JollyOutfit.RAINCOAT) {
            state = JollyState.RAINCOAT
            stateTimer = 5f + rng.nextFloat() * 4f
            return
        }
        val roll = rng.nextFloat()
        val winter = monthOfYear in listOf(12, 1, 2)
        when {
            roll < 0.30f -> {
                state = JollyState.WALK
                pickWalkTarget()
                stateTimer = 2.0f + rng.nextFloat() * 2.4f
            }
            roll < 0.46f -> {
                state = JollyState.ROLL
                pickWalkTarget()
                stateTimer = 1.4f + rng.nextFloat() * 1.4f
            }
            roll < 0.58f -> {
                state = JollyState.LOUNGE
                stateTimer = 3.5f + rng.nextFloat() * 3.5f
            }
            roll < 0.70f -> {
                state = JollyState.COOL
                stateTimer = 2.6f + rng.nextFloat() * 2.0f
            }
            outfit == JollyOutfit.AUTO && winter && roll < 0.80f -> {
                state = JollyState.BEANIE
                stateTimer = 4.0f + rng.nextFloat() * 3.0f
            }
            else -> {
                state = JollyState.IDLE
                stateTimer = 2.0f + rng.nextFloat() * 2.8f
            }
        }
    }

    private fun pickWalkTarget() {
        val p = currentPlatform
        if (p != null && p.width > spriteSize * 1.1f) {
            targetX = p.left + rng.nextFloat() * (p.width - spriteSize)
        } else {
            targetX = rng.nextFloat() * (screenW - spriteSize).coerceAtLeast(1f)
        }
    }

    private fun supportY(): Float {
        val p = currentPlatform ?: return floorY
        return (p.top - spriteSize).coerceIn(0f, floorY)
    }

    private fun findLandingY(curY: Float): Float {
        val p = currentPlatform
        if (p != null) {
            val target = (p.top - spriteSize).coerceIn(0f, floorY)
            if (curY >= target && x + spriteSize * 0.5f in p.left..p.right) return target
        }
        return floorY
    }

    private fun easeScale(dt: Float) {
        val k = min(1f, dt * 10f)
        scaleX += (1f - scaleX) * k
        scaleY += (1f - scaleY) * k
    }

    private fun frame(airborne: Boolean, zzz: Boolean = false, sparkle: Boolean = false): JollyFrame {
        val sy = supportY() + spriteSize
        val heightAbove = max(0f, supportY() - y)
        val shadowScale = (1f - heightAbove / (spriteSize * 3.5f)).coerceIn(0.35f, 1.0f)
        return JollyFrame(x, y, scaleX, scaleY, facingRight, state, airborne, sy, shadowScale, zzz, sparkle)
    }

    companion object {
        private const val GRAVITY = 1750f

        /** Helper for gentle breathing pulse in idle/sleep. */
        fun breathScale(timeSec: Double): Float = 1f + 0.025f * sin(timeSec * PI * 0.9).toFloat()
    }
}
