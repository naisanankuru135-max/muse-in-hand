// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = Shots.PHONE + "-ja", sdk = [35])
class SetupShots {
    @get:Rule val compose = createComposeRule()
    private val initial = SetupState(false, false, false, false, false)

    @Test fun welcome() {
        compose.shoot("setup_welcome") { SetupPage(Step.WELCOME, initial) {} }
        compose.onNodeWithText("Muse in Hand へようこそ").assertIsDisplayed()
    }

    @Test fun deviceStepShowsColorsAndLevels() {
        compose.shoot("setup_device") { SetupPage(Step.DEVICE, initial) {} }
        compose.onNodeWithText("予備端末").assertIsDisplayed()
        compose.onNodeWithText("本命端末").assertIsDisplayed()
    }

    @Test fun consentBeforeSettings() {
        var action: SetupAction? = null
        compose.shoot("setup_disclosure") { SetupPage(Step.DISCLOSURE, initial) { action = it } }
        compose.onNodeWithText("ユーザー補助を開く").assertDoesNotExist()
        compose.onNodeWithText("今はしない").performClick()
        assertEquals(SetupAction.DECLINE, action)
    }

    @Test fun restoredStepStillNeedsConsent() {
        compose.shoot("setup_guard") { SetupPage(Step.ACCESSIBILITY, initial) {} }
        compose.onNodeWithText("ユーザー補助を開く").assertDoesNotExist()
        compose.onNodeWithText("同意する").assertExists()
    }

    @Test fun restrictedShowsOrderedSteps() {
        compose.shoot("setup_accessibility_ja") { SetupPage(Step.ACCESSIBILITY, initial.copy(agreed = true)) {} }
        compose.onNodeWithText("制限付き設定", substring = true).assertIsDisplayed()
        compose.onNodeWithText("アプリ情報を開く").assertIsDisplayed()
    }

    @Test fun oppoBatteryNotice() {
        compose.shoot("setup_battery_oppo") {
            SetupPage(Step.BATTERY, initial.copy(agreed = true), isOppo = true) {}
        }
        compose.onNodeWithText("OPPO（ColorOS）", substring = true).assertIsDisplayed()
    }

    @Test fun blePairingOnly() {
        compose.shoot("pairing") { PairingScreen {} }
        compose.onNodeWithText("Bluetooth でペアリング").assertIsDisplayed()
        compose.onNodeWithText("1. SDK トークンを貼り付ける").assertIsDisplayed()
        compose.onNodeWithText("2. Bluetooth 名を確認する").assertIsDisplayed()
        compose.onNodeWithText("Mac").assertDoesNotExist()
        compose.onNodeWithText("QR コードを読み取る").assertDoesNotExist()
    }

    @Test fun skippedEssentials() {
        compose.shoot("setup_skipped") { SetupPage(Step.START, initial.copy(agreed = true)) {} }
        compose.onNodeWithText("ホームへ").assertIsDisplayed()
    }
}
