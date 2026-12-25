// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.avatar

import kotlin.random.Random

/** Calm, varied behavior & wardrobe selector for [JollyPhysics]. */
internal object JollyBehavior {
    fun pickAutoOutfit(hour: Int, month: Int, rng: Random): JollyOutfit {
        val lateNight = hour in 1..4
        val winter = month in listOf(12, 1, 2)
        val r = rng.nextFloat()
        return when {
            lateNight && r < 0.35f -> JollyOutfit.NIGHTCAP
            winter && r < 0.34f -> JollyOutfit.BEANIE
            r < 0.22f -> JollyOutfit.SUNGLASSES
            r < 0.44f -> JollyOutfit.BEANIE
            r < 0.62f -> JollyOutfit.RAINCOAT
            r < 0.72f -> JollyOutfit.NIGHTCAP
            else -> JollyOutfit.NONE
        }
    }

    /** Returns (nextState, durationSec). Sleep is rare unless idle for 10+ minutes. */
    fun pickNextAction(hourOfDay: Int, idleSeconds: Float, rng: Random): Pair<JollyState, Float> {
        val r = rng.nextFloat()
        val veryLate = hourOfDay in 1..4
        val sleepyAllowed = idleSeconds > 600f || (veryLate && r < 0.16f)
        return when {
            sleepyAllowed && r < 0.18f -> JollyState.SLEEP to (6f + rng.nextFloat() * 4f)
            r < 0.30f -> JollyState.WALK to (3.0f + rng.nextFloat() * 3.8f)
            r < 0.40f -> JollyState.ROLL to (1.6f + rng.nextFloat() * 1.4f)
            r < 0.49f -> JollyState.WAVE to (2.0f + rng.nextFloat() * 1.4f)
            r < 0.58f -> JollyState.DANCE to (2.6f + rng.nextFloat() * 1.8f)
            r < 0.66f -> JollyState.SIT to (3.5f + rng.nextFloat() * 3.0f)
            r < 0.73f -> JollyState.SHY_HAPPY to (2.2f + rng.nextFloat() * 1.4f)
            r < 0.80f -> JollyState.LOUNGE to (3.6f + rng.nextFloat() * 2.8f)
            r < 0.85f -> JollyState.TRIP to (1.5f + rng.nextFloat() * 0.8f)
            r < 0.90f -> JollyState.YAWN to (1.8f + rng.nextFloat() * 1.0f)
            else -> JollyState.IDLE to (2.8f + rng.nextFloat() * 3.0f)
        }
    }
}
