// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.a11y

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import gg.neighbor.musedive.core.avatar.JollyBehavior
import gg.neighbor.musedive.core.avatar.JollyOutfit
import gg.neighbor.musedive.core.avatar.JollyState
import org.json.JSONArray

/** Loads Option-A chroma-matted plush Jolly WebP/PNG animation frames from `assets/jolly/` (B-15). */
internal class JollySpriteStore(private val context: Context) {
    data class Clip(val frames: List<Bitmap>, val fps: Int, val loop: Boolean)

    private val clips = mutableMapOf<String, Clip>()
    var available: Boolean = false
        private set

    init {
        load()
    }

    private fun load() {
        val raw = runCatching {
            context.assets.open("jolly/manifest.json").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
            val count = obj.optInt("count", 0)
            val fps = obj.optInt("fps", 8).coerceAtLeast(1)
            val loop = obj.optBoolean("loop", true)
            val ext = obj.optString("ext", "webp")
            val bitmaps = mutableListOf<Bitmap>()
            for (f in 0 until count) {
                val path = "jolly/$name/%02d.%s".format(f, ext)
                val bm = runCatching {
                    context.assets.open(path).use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
                if (bm != null) bitmaps += bm
            }
            if (bitmaps.isNotEmpty()) {
                clips[name] = Clip(bitmaps, fps, loop)
            }
        }
        available = clips.containsKey(JollyState.IDLE.wire)
    }

    fun frame(state: JollyState, elapsedSec: Double, wornOutfit: JollyOutfit = JollyOutfit.NONE): Bitmap? {
        val clip = resolveClip(state, wornOutfit) ?: return null
        val n = clip.frames.size
        if (n == 1) return clip.frames[0]
        val idx = (elapsedSec * clip.fps).toInt()
        return clip.frames[if (clip.loop) ((idx % n) + n) % n else idx.coerceIn(0, n - 1)]
    }

    /** Returns true if the seasonal accessory should be rendered as a soft Canvas overlay (F-04). */
    fun needsAccessoryOverlay(worn: JollyOutfit): Boolean =
        JollyBehavior.needsAccessoryOverlay(worn, clips.keys)

    private fun resolveClip(state: JollyState, worn: JollyOutfit): Clip? {
        val key = JollyBehavior.resolveClipKey(state, worn, clips.keys)
        return clips[key] ?: clips[JollyState.IDLE.wire]
    }

    fun previewBitmap(state: JollyState): Bitmap? =
        clips[state.wire]?.frames?.firstOrNull() ?: clips[JollyState.IDLE.wire]?.frames?.firstOrNull()

    fun release() {
        clips.values.forEach { clip ->
            clip.frames.forEach { if (!it.isRecycled) it.recycle() }
        }
        clips.clear()
        available = false
    }

    companion object {
        /** Lightweight single-frame decode for home-screen widgets reflecting worn outfit (F-01). */
        fun loadSingle(context: Context, state: JollyState, worn: JollyOutfit = JollyOutfit.NONE): Bitmap? {
            val avail = runCatching {
                val raw = context.assets.open("jolly/manifest.json").bufferedReader().use { it.readText() }
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name")?.takeIf(String::isNotBlank) }.toSet()
            }.getOrDefault(emptySet())
            val resolved = if (avail.isNotEmpty()) JollyBehavior.resolveClipKey(state, worn, avail) else state.wire
            for (name in listOf(resolved, state.wire, JollyState.IDLE.wire).distinct()) {
                for (ext in listOf("webp", "png")) {
                    val bm = runCatching {
                        context.assets.open("jolly/$name/00.$ext").use { BitmapFactory.decodeStream(it) }
                    }.getOrNull()
                    if (bm != null) return bm
                }
            }
            return null
        }
    }
}
