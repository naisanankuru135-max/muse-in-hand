// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.ui

import gg.neighbor.musedive.core.command.ApprovalOutcome
import gg.neighbor.musedive.core.command.ApprovalReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiMessagesTest {
    @Test fun commandLabelsAreJapanese() {
        assertEquals("画面の読み取り", UiMessages.commandLabel("phone.screen"))
        assertEquals("タップ", UiMessages.commandLabel("phone.tap"))
        assertEquals("文字入力", UiMessages.commandLabel("phone.type"))
        assertEquals("アプリ起動", UiMessages.commandLabel("phone.open"))
        assertEquals("手順実行", UiMessages.commandLabel("phone.run"))
    }

    @Test fun errorGuidesProvideReasonAndNextStep() {
        val (blockedReason, blockedHint) = UiMessages.errorGuide("blocked_app")
        assertTrue(blockedReason.contains("読ませない"))
        assertNotNull(blockedHint)

        val (roReason, roHint) = UiMessages.errorGuide("read-only mode is enabled")
        assertTrue(roReason.contains("読み取り専用"))
        assertNotNull(roHint)

        val (lockedReason, lockedHint) = UiMessages.errorGuide("device is locked")
        assertTrue(lockedReason.contains("ロック"))
        assertNotNull(lockedHint)

        assertEquals("許可", UiMessages.approvalOutcomeLabel(ApprovalOutcome.APPROVED.wire))
        assertEquals("注意が必要な言葉を含む操作", UiMessages.approvalReasonLabel(ApprovalReason.DANGER_WORD))
    }

    @Test fun bluetoothNameCheckEnforcesPrefixAnd29Bytes() {
        assertTrue(BluetoothNameCheck.evaluate("MG-pixel") is BluetoothNameCheck.Result.Ok)
        assertTrue(BluetoothNameCheck.evaluate("Pixel 6a") is BluetoothNameCheck.Result.MissingPrefix)
        assertTrue(BluetoothNameCheck.evaluate("") is BluetoothNameCheck.Result.Unknown)
        assertTrue(BluetoothNameCheck.evaluate(null) is BluetoothNameCheck.Result.Unknown)
        val tooLongAscii = "MG-" + "a".repeat(27) // 30 bytes
        assertTrue(BluetoothNameCheck.evaluate(tooLongAscii) is BluetoothNameCheck.Result.TooLong)
        val tooLongJp = "MG-あいうえおかきくけ" // 3 + 27 = 30 bytes
        assertTrue(BluetoothNameCheck.evaluate(tooLongJp) is BluetoothNameCheck.Result.TooLong)
    }
}
