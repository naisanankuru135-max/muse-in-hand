// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.command

import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** Screen crop rectangle in dp coordinates (SPEC 4.6). */
data class CropRect(val x: Double, val y: Double, val w: Double, val h: Double) {
    /** Clamps this rectangle into [0..screenW, 0..screenH]. Returns null if the resulting area is empty. */
    fun clamp(screenW: Double, screenH: Double): CropRect? {
        if (screenW <= 0 || screenH <= 0 || w <= 0 || h <= 0) return null
        if (!x.isFinite() || !y.isFinite() || !w.isFinite() || !h.isFinite()) return null
        val left = x.coerceIn(0.0, screenW)
        val top = y.coerceIn(0.0, screenH)
        val right = (x + w).coerceIn(0.0, screenW)
        val bottom = (y + h).coerceIn(0.0, screenH)
        val cw = right - left
        val ch = bottom - top
        if (cw < 1.0 || ch < 1.0) return null
        return CropRect(left, top, cw, ch)
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("x", JsonPrimitive(x.roundToInt()))
        put("y", JsonPrimitive(y.roundToInt()))
        put("w", JsonPrimitive(w.roundToInt()))
        put("h", JsonPrimitive(h.roundToInt()))
    }

    companion object {
        fun fromParams(p: Params): CropRect? {
            p.obj("crop")?.let { c ->
                val x = c.number("x")
                val y = c.number("y")
                val w = c.number("w")
                val h = c.number("h")
                if (x != null && y != null && w != null && h != null) return CropRect(x, y, w, h)
                return null
            }
            val x = p.number("crop_x")
            val y = p.number("crop_y")
            val w = p.number("crop_w")
            val h = p.number("crop_h")
            if (x != null && y != null && w != null && h != null) return CropRect(x, y, w, h)
            return null
        }

        fun isRequested(p: Params): Boolean =
            p.has("crop") || p.has("crop_x") || p.has("crop_y") || p.has("crop_w") || p.has("crop_h")
    }
}
