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
)
