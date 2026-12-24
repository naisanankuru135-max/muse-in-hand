// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object MuseType {
    val title = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
    val statusLarge = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
    val phase = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
    val headline = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontSize = 16.sp, lineHeight = 24.sp)
    val note = TextStyle(fontSize = 15.sp, lineHeight = 22.sp)
    val small = TextStyle(fontSize = 13.sp, lineHeight = 19.sp)
    val button = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val keySmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    val brand = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
    val caption = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
}

@Composable
fun MuseDiveTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val palette = if (dark) Palette.Dark else Palette.Light
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val colors = base.copy(
        primary = palette.deviceBlue,
        onPrimary = if (dark) Color(0xFF0B1220) else Color.White,
        primaryContainer = palette.surface,
        onPrimaryContainer = palette.ink,
        secondary = palette.ink,
        onSecondary = palette.paper,
        background = palette.paper,
        onBackground = palette.ink,
        surface = palette.paper,
        onSurface = palette.ink,
        surfaceVariant = palette.surface,
        onSurfaceVariant = palette.ink2,
        surfaceContainerLowest = palette.paper,
        surfaceContainerLow = palette.paper,
        surfaceContainer = palette.surface,
        surfaceContainerHigh = palette.surface,
        surfaceContainerHighest = palette.surface,
        outline = palette.ink2,
        outlineVariant = palette.hairline,
        error = palette.error,
        onError = if (dark) Color(0xFF2B0A0A) else Color.White,
    )
    val type = Typography(
        headlineMedium = MuseType.title,
        titleLarge = MuseType.phase,
        titleMedium = MuseType.headline,
        bodyLarge = MuseType.body,
        bodyMedium = MuseType.note,
        bodySmall = MuseType.small,
        labelLarge = MuseType.button,
        labelMedium = MuseType.mono,
    )
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(colorScheme = colors, typography = type) {
            CompositionLocalProvider(LocalContentColor provides palette.ink, content = content)
        }
    }
}
