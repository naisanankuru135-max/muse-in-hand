// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.avatar

/** High-level Jolly mood/action state (independent of [JollyOutfit]). */
enum class JollyState(val wire: String) {
    IDLE("idle"),
    WALK("walk"),
    ROLL("roll"),
    LOUNGE("lounge"),
    JUMP_UP("jump_up"),
    FALL("fall"),
    LAND("land"),
    HAPPY("happy"),
    COOL("cool"),
    THINKING("thinking"),
    SLEEP("sleep"),
    ERROR("error"),
    DRAG("drag"),
    PEEK("peek"),
    WAVE("wave"),
    SIT("sit"),
    TRIP("trip"),
    DANCE("dance"),
    YAWN("yawn"),
    SHY_HAPPY("shy_happy"),
    DRESS_UP("twirl"),
}

/** Persistent wardrobe outfit worn across walking, jumping, and idle actions. */
enum class JollyOutfit(val wire: String) {
    AUTO("auto"),
    NONE("none"),
    BEANIE("beanie"),
    RAINCOAT("raincoat"),
    NIGHTCAP("nightcap"),
    SUNGLASSES("cool"),
    SCARF("scarf"),
    RIBBON("ribbon"),
}

/** Lightweight weather hint for smart auto dress-up (F-02). */
enum class JollyWeather(val wire: String, val label: String) {
    UNKNOWN("unknown", "自動"),
    CLEAR("clear", "晴れ"),
    CLOUDY("cloudy", "くもり"),
    RAIN("rain", "雨"),
    SNOW("snow", "雪"),
    ;

    companion object {
        fun fromWire(wire: String?): JollyWeather =
            entries.firstOrNull { it.wire == wire } ?: UNKNOWN

        /** Maps Open-Meteo WMO weather_code to a coarse outfit category. */
        fun fromWmoCode(code: Int): JollyWeather = when (code) {
            0, 1 -> CLEAR
            2, 3, 45, 48 -> CLOUDY
            in 51..67, in 80..82, in 95..99 -> RAIN
            in 71..77, 85, 86 -> SNOW
            else -> UNKNOWN
        }
    }
}

/** User-selectable activity level for Jolly (A-03). */
enum class JollyLiveliness(
    val wire: String,
    val label: String,
    val walkSpeedMul: Float,
    val jumpCooldownScale: Float,
    val walkBoost: Float,
) {
    CALM("calm", "控えめ", 0.78f, 1.45f, -0.05f),
    NORMAL("normal", "標準", 1.00f, 1.00f, 0.0f),
    LIVELY("lively", "活発", 1.28f, 0.70f, 0.12f),
    ;

    companion object {
        fun fromWire(wire: String?): JollyLiveliness =
            entries.firstOrNull { it.wire == wire } ?: NORMAL
    }
}

/** A walkable rim in screen px (top edge of a rounded app icon frame, widget, dock, or floor). */
data class Platform(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val centerX: Float get() = (left + right) * 0.5f
}

/** Output frame parameters for the Android overlay renderer. */
data class JollyFrame(
    val x: Float,
    val y: Float,
    val scaleX: Float,
    val scaleY: Float,
    val facingRight: Boolean,
    val state: JollyState,
    val wornOutfit: JollyOutfit,
    val airborne: Boolean,
    val shadowScale: Float,
    val showZzz: Boolean,
    val showSparkle: Boolean,
    val showDressBurst: Boolean,
    val spinScaleX: Float,
    val showHeart: Boolean = false,
    val tiltDeg: Float = 0f,
    val showNotify: Boolean = false,
)
