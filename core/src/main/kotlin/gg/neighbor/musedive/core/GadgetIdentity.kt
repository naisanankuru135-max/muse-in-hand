// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.core

/** How this phone introduces itself to Muse in `link.register`. */
object GadgetIdentity {
    const val DISPLAY_NAME = "Muse in Hand"
    const val MODEL_ID = "muse-in-hand"
}

/** Device accent colors kept distinct from status colors (green/amber/red). */
enum class DeviceColor(val wire: String) {
    BLUE("blue"),
    PURPLE("purple"),
    TEAL("teal");

    companion object {
        fun fromWire(value: String?): DeviceColor = entries.firstOrNull { it.wire == value } ?: BLUE
    }
}

/** Owner-configured identity for distinguishing multiple Android devices. */
data class DeviceProfile(
    val displayName: String = GadgetIdentity.DISPLAY_NAME,
    val modelName: String = "Android",
    val color: DeviceColor = DeviceColor.BLUE,
    val icon: String = "phone",
) {
    /** Stable ASCII slug used for per-device screenshot upload paths on the Muse VM. */
    fun slug(): String {
        val raw = displayName.trim().lowercase()
        val cleaned = raw.replace(Regex("[^a-z0-9]+"), "-").trim('-')
        if (cleaned.isNotEmpty() && cleaned.any { it in 'a'..'z' || it in '0'..'9' } && raw.all { it.code < 0x80 }) {
            return cleaned.take(32).trim('-')
        }
        val hash = fnv1a32(displayName.trim().ifEmpty { modelName })
        return "device-${hash.toUInt().toString(16).padStart(8, '0')}"
    }

    fun screenUploadPath(): String = "gadget-data/${slug()}-screen.jpg"

    private companion object {
        fun fnv1a32(text: String): Int {
            var h = 0x811c9dc5.toInt()
            for (b in text.encodeToByteArray()) {
                h = h xor (b.toInt() and 0xff)
                h *= 0x01000193
            }
            return h
        }
    }
}
