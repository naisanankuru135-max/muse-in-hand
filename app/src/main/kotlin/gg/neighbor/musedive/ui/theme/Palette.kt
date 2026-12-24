// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import gg.neighbor.musedive.core.DeviceColor

/** Flat Material 3 surface & ink palette for Muse in Hand. */
@Immutable
data class Palette(
    val paper: Color,
    val surface: Color,
    val key: Color,
    val ink: Color,
    val ink2: Color,
    val hairline: Color,
    val ok: Color,
    val warn: Color,
    val error: Color,
    val deviceBlue: Color,
    val devicePurple: Color,
    val deviceTeal: Color,
    val dark: Boolean,
) {
    fun deviceAccent(color: DeviceColor): Color = when (color) {
        DeviceColor.BLUE -> deviceBlue
        DeviceColor.PURPLE -> devicePurple
        DeviceColor.TEAL -> deviceTeal
    }

    companion object {
        val Light = Palette(
            paper = Color(0xFFFAFAFA),
            surface = Color(0xFFF0F2F5),
            key = Color(0xFFF0F2F5),
            ink = Color(0xFF141414),
            ink2 = Color(0xFF555555),
            hairline = Color(0xFFE4E4E4),
            ok = Color(0xFF15803D),
            warn = Color(0xFFC2410C),
            error = Color(0xFFDC2626),
            deviceBlue = Color(0xFF2563EB),
            devicePurple = Color(0xFF7C3AED),
            deviceTeal = Color(0xFF0D9488),
            dark = false,
        )
        val Dark = Palette(
            paper = Color(0xFF101214),
            surface = Color(0xFF1B1F24),
            key = Color(0xFF1B1F24),
            ink = Color(0xFFF3F4F6),
            ink2 = Color(0xFF9CA3AF),
            hairline = Color(0xFF252A30),
            ok = Color(0xFF4ADE80),
            warn = Color(0xFFFB923C),
            error = Color(0xFFF87171),
            deviceBlue = Color(0xFF60A5FA),
            devicePurple = Color(0xFFA78BFA),
            deviceTeal = Color(0xFF2DD4BF),
            dark = true,
        )
    }
}

/** Fixed semantic signal colors kept for compatibility with shared helpers. */
object Signal {
    val hero = Color(0xFF2563EB)
    val stop = Color(0xFFDC2626)
    val warn = Color(0xFFC2410C)
    val socket = Color(0xFF757575)
    val on = Color(0xFF15803D)
    val done = Color(0xFF15803D)
    val night = Color.Black
}

object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val side = 24.dp
}

object Radius {
    val key = 12.dp
    val module = 12.dp
    val display = 16.dp
}

val LocalPalette = staticCompositionLocalOf { Palette.Light }
