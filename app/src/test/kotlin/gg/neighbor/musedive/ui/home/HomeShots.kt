// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.ui.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import gg.neighbor.musedive.AppStatus.Link
import gg.neighbor.musedive.core.DeviceColor
import gg.neighbor.musedive.core.DeviceProfile
import gg.neighbor.musedive.core.command.ApprovalReason
import gg.neighbor.musedive.core.command.ApprovalRequest
import gg.neighbor.musedive.core.command.AuditEntry
import gg.neighbor.musedive.ui.HomePanel
import gg.neighbor.musedive.ui.Shots
import gg.neighbor.musedive.ui.shoot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = Shots.PHONE)
class HomeShots {
    @get:Rule val compose = createComposeRule()
    private val pixel = DeviceProfile("Pixel用", "Pixel 6a", DeviceColor.BLUE)
    private val ready = HomeInputs(true, 0, Link.Ready, false, true, false, readOnly = false, blockedCount = 5, accessibility = true)

    @Test fun readyHomeShowsDeviceSafetyAndActions() {
        var paused = 0
        var settings = 0
        var stopped = 0
        compose.shoot("home") {
            HomePanel(
                profile = pixel,
                home = HomeModel.of(ready),
                link = Link.Ready,
                accessibilityOn = true,
                blockedCount = 5,
                readOnly = false,
                lastAudit = AuditEntry(1_700_000_000_000L, "Pixel用", "com.android.chrome", "Chrome", "phone.screen", "screen(img=false)", true, null, null, 120),
                onSettings = { settings++ },
                onPrimary = { paused++ },
                onQuit = { stopped++ },
            )
        }
        compose.onNodeWithText("Pixel用").assertIsDisplayed()
        compose.onNodeWithText("使えます").assertIsDisplayed()
        compose.onNodeWithText("除外 5件 · 通常操作").assertIsDisplayed()
        compose.onNodeWithText("設定").performClick()
        assertEquals(1, settings)
        compose.onNodeWithText("一時停止").performClick()
        assertEquals(1, paused)
        compose.onNodeWithText("接続を止める").performClick()
        assertEquals(1, stopped)
    }

    @Test @Config(qualifiers = "+ja-night")
    fun approvalAlertAllowsApproveOrDeny() {
        var approved: Boolean? = null
        val req = ApprovalRequest(
            id = "req-1",
            command = "phone.tap",
            packageName = "com.amazon.mShop.android.shopping",
            appName = "Amazon",
            summary = "画面のボタンをタップ（注意ワード検出）",
            reason = ApprovalReason.DANGER_WORD,
            timeoutMs = 90_000L,
            createdAtMs = 0L,
        )
        compose.shoot("home_approval_dark") {
            HomePanel(
                profile = DeviceProfile("OPPO用", "OPPO A5 5G", DeviceColor.PURPLE),
                home = HomeModel.of(ready.copy(readOnly = false)),
                link = Link.Ready,
                accessibilityOn = true,
                blockedCount = 12,
                readOnly = false,
                pendingApproval = req,
                remainingSeconds = 75,
                onApprove = { approved = true },
                onDeny = { approved = false },
            )
        }
        compose.onNodeWithText("操作の確認（残り 75秒）").assertIsDisplayed()
        compose.onNodeWithText("許可して実行").performClick()
        assertEquals(true, approved)
    }

    @Test @Config(qualifiers = "w320dp-h480dp-mdpi")
    fun workingOffersStop() {
        compose.shoot("home_working_small") {
            HomePanel(
                profile = pixel,
                home = HomeModel.of(ready.copy(working = true)),
                link = Link.Ready,
                accessibilityOn = true,
                blockedCount = 2,
                readOnly = false,
            )
        }
        compose.onNodeWithText("今すぐ止める").assertExists()
    }
}
