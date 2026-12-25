// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.avatar

import kotlin.random.Random

/** Calm, varied behavior, clip resolver, and wardrobe selector for [JollyPhysics]. */
object JollyBehavior {
    /**
     * Resolves a sprite clip name while preserving [worn] across every [JollyState] (B-03).
     * For overlay-only seasonal accessories ([JollyOutfit.SCARF], [JollyOutfit.RIBBON]) without
     * dedicated WebPs yet, returns the matching base clip so Android draws the accessory overlay.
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

    /** Returns true if [worn] has no dedicated WebP clip in [available] and needs an accessory overlay (F-04). */
    fun needsAccessoryOverlay(worn: JollyOutfit, available: Set<String>): Boolean =
        (worn == JollyOutfit.SCARF || worn == JollyOutfit.RIBBON) && worn.wire !in available

    /**
     * Non-overlapping weighted wardrobe selector (B-09, F-02, F-04).
     * Every outfit stays reachable while adapting softly to season, hour, and coarse weather.
     */
    fun pickAutoOutfit(
        hour: Int,
        month: Int,
        rng: Random,
        weather: JollyWeather = JollyWeather.UNKNOWN,
    ): JollyOutfit {
        val lateNight = hour in 1..4
        val winter = month in listOf(12, 1, 2)
        val springAutumn = month in listOf(3, 4, 5, 10, 11)
        val daytime = hour in 7..17
        val weights = when {
            weather == JollyWeather.RAIN -> listOf(
                JollyOutfit.RAINCOAT to 56,
                JollyOutfit.BEANIE to 8,
                JollyOutfit.SCARF to 8,
                JollyOutfit.RIBBON to 6,
                JollyOutfit.SUNGLASSES to 4,
                JollyOutfit.NIGHTCAP to 4,
                JollyOutfit.NONE to 14,
            )
            weather == JollyWeather.SNOW -> listOf(
                JollyOutfit.SCARF to 32,
                JollyOutfit.BEANIE to 30,
                JollyOutfit.RAINCOAT to 8,
                JollyOutfit.NIGHTCAP to (if (lateNight) 16 else 6),
                JollyOutfit.RIBBON to 4,
                JollyOutfit.SUNGLASSES to 4,
                JollyOutfit.NONE to 12,
            )
            weather == JollyWeather.CLEAR && daytime -> listOf(
                JollyOutfit.SUNGLASSES to 30,
                JollyOutfit.RIBBON to (if (springAutumn) 16 else 10),
                JollyOutfit.BEANIE to (if (winter) 18 else 8),
                JollyOutfit.SCARF to (if (winter) 16 else 4),
                JollyOutfit.RAINCOAT to 6,
                JollyOutfit.NIGHTCAP to 4,
                JollyOutfit.NONE to 22,
            )
            winter && lateNight -> listOf(
                JollyOutfit.NIGHTCAP to 28,
                JollyOutfit.BEANIE to 22,
                JollyOutfit.SCARF to 18,
                JollyOutfit.SUNGLASSES to 4,
                JollyOutfit.RAINCOAT to 6,
                JollyOutfit.RIBBON to 4,
                JollyOutfit.NONE to 18,
            )
            winter -> listOf(
                JollyOutfit.BEANIE to 28,
                JollyOutfit.SCARF to 22,
                JollyOutfit.SUNGLASSES to 8,
                JollyOutfit.RAINCOAT to 10,
                JollyOutfit.NIGHTCAP to 6,
                JollyOutfit.RIBBON to 6,
                JollyOutfit.NONE to 20,
            )
            lateNight -> listOf(
                JollyOutfit.NIGHTCAP to 34,
                JollyOutfit.BEANIE to 10,
                JollyOutfit.SCARF to 8,
                JollyOutfit.SUNGLASSES to 6,
                JollyOutfit.RAINCOAT to 6,
                JollyOutfit.RIBBON to 8,
                JollyOutfit.NONE to 28,
            )
            else -> listOf(
                JollyOutfit.SUNGLASSES to 16,
                JollyOutfit.BEANIE to 14,
                JollyOutfit.RAINCOAT to 14,
                JollyOutfit.NIGHTCAP to 8,
                JollyOutfit.SCARF to 8,
                JollyOutfit.RIBBON to (if (springAutumn) 14 else 10),
                JollyOutfit.NONE to 26,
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
