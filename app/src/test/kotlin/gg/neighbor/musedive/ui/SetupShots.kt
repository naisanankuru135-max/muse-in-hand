// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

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
@Config(qualifiers = Shots.PHONE, sdk = [35])
class SetupShots {
    @get:Rule val compose = createComposeRule()
    private val initial = SetupState(false, false, false, false, false)

    @Test fun welcome() {
        compose.shoot("setup_welcome") { SetupPage(Step.WELCOME, initial) {} }
        compose.onNodeWithText("English").assertIsDisplayed()
    }

    @Test fun consentBeforeSettings() {
        var action: SetupAction? = null
        compose.shoot("setup_disclosure") { SetupPage(Step.DISCLOSURE, initial) { action = it } }
        compose.onNodeWithText("Open settings").assertDoesNotExist()
        compose.onNodeWithText("Not now").performClick()
        assertEquals(SetupAction.DECLINE, action)
    }

    @Test fun restoredStepStillNeedsConsent() {
        compose.shoot("setup_guard") { SetupPage(Step.ACCESSIBILITY, initial) {} }
        compose.onNodeWithText("Open settings").assertDoesNotExist()
        compose.onNodeWithText("Agree").assertExists()
    }

    @Config(qualifiers = "+ja")
    @Test fun restricted() {
        compose.shoot("setup_accessibility_ja") { SetupPage(Step.ACCESSIBILITY, initial.copy(agreed = true)) {} }
        compose.onNodeWithText("制限付き設定", substring = true).assertIsDisplayed()
    }

    @Config(qualifiers = "+ja-night")
    @Test fun shortcut() = compose.shoot("setup_shortcut_ja") {
        SetupPage(Step.BUTTON, initial.copy(agreed = true)) {}
    }

    @Test fun blockedNotificationsHaveSettingsFallback() {
        var action: SetupAction? = null
        compose.shoot("setup_notifications") {
            SetupPage(Step.NOTIFICATIONS, initial.copy(agreed = true)) { action = it }
        }
        compose.onNodeWithText("Open App info").performClick()
        assertEquals(SetupAction.APP_INFO, action)
    }

    @Test fun blePairingOnly() {
        compose.shoot("pairing") { PairingScreen {} }
        compose.onNodeWithText("Pair over Bluetooth").assertIsDisplayed()
        compose.onNodeWithText("Mac").assertDoesNotExist()
        compose.onNodeWithText("Windows").assertDoesNotExist()
        compose.onNodeWithText("Scan QR code").assertDoesNotExist()
    }

    @Config(qualifiers = "+ja")
    @Test fun blePairingJapanese() {
        compose.shoot("pairing_ja") { PairingScreen {} }
        compose.onNodeWithText("Bluetooth でペアリング").assertIsDisplayed()
        compose.onNodeWithText("Mac").assertDoesNotExist()
    }

    @Test fun skippedEssentials() {
        compose.shoot("setup_skipped") { SetupPage(Step.START, initial.copy(agreed = true)) {} }
        compose.onNodeWithText("Start").assertDoesNotExist()
    }
}
