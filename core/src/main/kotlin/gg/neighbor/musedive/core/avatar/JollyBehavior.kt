// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.avatar

import kotlin.random.Random

/** Calm, varied behavior, clip resolver, and wardrobe selector for [JollyPhysics]. */
object JollyBehavior {
    /**
     * Resolves a sprite clip name while preserving [worn] across every [JollyState] (B-03).
     * Drops to bare clips only when [worn] is [JollyOutfit.NONE] or [JollyOutfit.AUTO].
     */
    fun resolveClipKey(state: JollyState, worn: JollyOutfit, available: Set<String>): String {
        if (worn != JollyOutfit.NONE && worn != JollyOutfit.AUTO) {
            val prefix = worn.wire
            val candidates = when (state) {
                JollyState.WALK, JollyState.ROLL -> listOf("${prefix}_walk", prefix, "${prefix}_happy")
                JollyState.HAPPY, JollyState.JUMP_UP, JollyState.DANCE, JollyState.SHY_HAPPY ->
                    listOf("${prefix}_happy", prefix, "${prefix}_walk")
                JollyState.SLEEP -> listOf("${prefix}_sleep", prefix, "${prefix}_walk")
                JollyState.DRESS_UP -> listOf(prefix, "${prefix}_happy", "${prefix}_walk")
                else -> listOf(prefix, "${prefix}_walk", "${prefix}_happy")
            }
            candidates.firstOrNull { it in available }?.let { return it }
        }
        return state.wire.takeIf { it in available } ?: JollyState.IDLE.wire
    }

    /** Non-overlapping weighted wardrobe selector so every outfit stays reachable in all seasons (B-09). */
    fun pickAutoOutfit(hour: Int, month: Int, rng: Random): JollyOutfit {
        val lateNight = hour in 1..4
        val winter = month in listOf(12, 1, 2)
        val weights = when {
            winter && lateNight -> listOf(
                JollyOutfit.SUNGLASSES to 6,
                JollyOutfit.BEANIE to 26,
                JollyOutfit.RAINCOAT to 8,
                JollyOutfit.NIGHTCAP to 30,
                JollyOutfit.NONE to 30,
            )
            winter -> listOf(
                JollyOutfit.SUNGLASSES to 12,
                JollyOutfit.BEANIE to 36,
                JollyOutfit.RAINCOAT to 14,
                JollyOutfit.NIGHTCAP to 10,
                JollyOutfit.NONE to 28,
            )
            lateNight -> listOf(
                JollyOutfit.SUNGLASSES to 8,
                JollyOutfit.BEANIE to 14,
                JollyOutfit.RAINCOAT to 8,
                JollyOutfit.NIGHTCAP to 36,
                JollyOutfit.NONE to 34,
            )
            else -> listOf(
                JollyOutfit.SUNGLASSES to 20,
                JollyOutfit.BEANIE to 18,
                JollyOutfit.RAINCOAT to 18,
                JollyOutfit.NIGHTCAP to 10,
                JollyOutfit.NONE to 34,
            )
        }
        val total = weights.sumOf { it.second }
        var pick = rng.nextInt(total)
        for ((outfit, w) in weights) {
            pick -= w
            if (pick < 0) return outfit
        }
        return JollyOutfit.NONE
    }

    /**
     * Returns (nextState, durationSec). Sleep is drawn independently so it never eats WALK (B-08).
     * Liveliness shifts walking ratio & stroll length (A-01 / A-03).
     */
    fun pickNextAction(
        hourOfDay: Int,
        idleSeconds: Float,
        rng: Random,
        liveliness: JollyLiveliness = JollyLiveliness.NORMAL,
    ): Pair<JollyState, Float> {
        val veryLate = hourOfDay in 1..4
        val sleepChance = when {
            veryLate -> 0.10f
            idleSeconds > 600f -> 0.08f
            else -> 0f
        }
        if (sleepChance > 0f && rng.nextFloat() < sleepChance) {
            return JollyState.SLEEP to (5.5f + rng.nextFloat() * 3.5f)
        }
        val walkThreshold = (0.42f + liveliness.walkBoost).coerceIn(0.30f, 0.56f)
        val r = rng.nextFloat()
        return when {
            r < walkThreshold -> JollyState.WALK to (4.2f + rng.nextFloat() * 4.4f)
            r < walkThreshold + 0.09f -> JollyState.ROLL to (1.8f + rng.nextFloat() * 1.6f)
            r < walkThreshold + 0.18f -> JollyState.DANCE to (2.4f + rng.nextFloat() * 1.8f)
            r < walkThreshold + 0.26f -> JollyState.WAVE to (2.0f + rng.nextFloat() * 1.4f)
            r < walkThreshold + 0.33f -> JollyState.SIT to (3.0f + rng.nextFloat() * 2.5f)
            r < walkThreshold + 0.39f -> JollyState.SHY_HAPPY to (2.0f + rng.nextFloat() * 1.4f)
            r < walkThreshold + 0.45f -> JollyState.LOUNGE to (3.0f + rng.nextFloat() * 2.4f)
            r < walkThreshold + 0.49f -> JollyState.TRIP to (1.3f + rng.nextFloat() * 0.7f)
            r < walkThreshold + 0.52f -> JollyState.YAWN to (1.8f + rng.nextFloat() * 0.9f)
            else -> JollyState.IDLE to (2.2f + rng.nextFloat() * 2.4f)
        }
    }
}
