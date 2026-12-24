// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import gg.neighbor.musedive.core.DeviceColor
import gg.neighbor.musedive.core.DeviceProfile
import gg.neighbor.musedive.ui.theme.DeviceHeaderBar
import gg.neighbor.musedive.ui.theme.FlatAlertBox
import gg.neighbor.musedive.ui.theme.FlatDivider
import gg.neighbor.musedive.ui.theme.FlatNavRow
import gg.neighbor.musedive.ui.theme.FlatOutlinedButton
import gg.neighbor.musedive.ui.theme.FlatPrimaryButton
import gg.neighbor.musedive.ui.theme.FlatSectionHeading
import gg.neighbor.musedive.ui.theme.FlatStatusLine
import gg.neighbor.musedive.ui.theme.FlatToggleRow
import gg.neighbor.musedive.ui.theme.LocalPalette
import gg.neighbor.musedive.ui.theme.Space
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = Shots.PHONE)
class ThemeShots {
    @get:Rule val compose = createComposeRule()

    @Config(qualifiers = "+ja")
    @Test fun partsLight() = compose.shoot("theme_parts_light") { Parts() }

    @Config(qualifiers = "+ja-night")
    @Test fun partsDark() = compose.shoot("theme_parts_dark") { Parts() }

    @Composable
    private fun Parts() {
        val palette = LocalPalette.current
        Column(Modifier.padding(Space.side), verticalArrangement = Arrangement.spacedBy(Space.m)) {
            DeviceHeaderBar(DeviceProfile("Pixel用", "Pixel 6a", DeviceColor.BLUE), "設定") {}
            FlatSectionHeading("安全")
            FlatStatusLine("接続", "接続済み", palette.ok)
            FlatDivider()
            FlatToggleRow("読み取り専用モード", checked = true, onCheckedChange = {}, subtitle = "画面の読み取りだけ許可します")
            FlatNavRow("読ませないアプリ", value = "5件", onClick = {})
            FlatAlertBox("注意", "確認が必要です", palette.warn)
            FlatPrimaryButton("一時停止", {})
            FlatOutlinedButton("戻る", {})
        }
    }
}
