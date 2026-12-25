// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.avatar

/** High-level 3D Jolly animation state. */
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
    BEANIE("beanie"),
    RAINCOAT("raincoat"),
}

/** Optional outfit override or auto dress-up mode. */
enum class JollyOutfit(val wire: String) {
    AUTO("auto"),
    NONE("none"),
    BEANIE("beanie"),
    RAINCOAT("raincoat"),
    NIGHTCAP("nightcap"),
}

/** A walkable rectangle in screen px (home-screen icon, widget, dock, or bottom floor). */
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
    val airborne: Boolean,
    val shadowY: Float,
    val shadowScale: Float,
    val showZzz: Boolean,
    val showSparkle: Boolean,
)
