// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.ui

import gg.neighbor.musedive.core.command.ApprovalOutcome
import gg.neighbor.musedive.core.command.ApprovalReason

/** Centralized plain-Japanese labels and actionable recovery hints (DESIGN.md 3.6). */
object UiMessages {
    fun commandLabel(command: String): String = when (command) {
        "phone.screen" -> "画面の読み取り"
        "camera.capture" -> "画面撮影"
        "phone.tap" -> "タップ"
        "phone.type" -> "文字入力"
        "phone.key" -> "キー操作"
        "phone.swipe" -> "スワイプ"
        "phone.back" -> "戻る"
        "phone.home" -> "ホーム"
        "phone.open" -> "アプリ起動"
        "phone.run" -> "手順実行"
        "device.health" -> "状態確認"
        "device.guide" -> "ガイド取得"
        "link.connected" -> "Muse へ接続"
        "link.disconnected" -> "Muse から切断"
        else -> command
    }

    fun approvalReasonLabel(reason: ApprovalReason): String = when (reason) {
        ApprovalReason.DANGER_WORD -> "注意が必要な言葉を含む操作"
        ApprovalReason.ENTER_TYPE -> "Enter で確定・送信する入力"
        ApprovalReason.PROTECTED_APP -> "保護対象アプリ内の操作"
    }

    fun approvalOutcomeLabel(wire: String?): String? = when (wire) {
        ApprovalOutcome.APPROVED.wire -> "許可"
        ApprovalOutcome.DENIED.wire -> "拒否"
        ApprovalOutcome.TIMED_OUT.wire -> "時間切れ（自動中止）"
        else -> null
    }

    /** Returns Pair(reasonInJapanese, optionalNextStepHint). */
    fun errorGuide(codeOrRaw: String?): Pair<String, String?> {
        val raw = codeOrRaw?.trim().orEmpty()
        val lower = raw.lowercase()
        return when {
            lower.isEmpty() -> "接続が切れました" to "通信状態を確認し、しばらくしてからもう一度試してください"
            "blocked" in lower -> "読ませないアプリが開いています" to "ホームに戻るか、設定の「読ませないアプリ」を確認してください"
            "paused" in lower -> "一時停止中です" to "ホームの「再開する」を押すと再び使えます"
            "read-only" in lower || "read_only" in lower ->
                "読み取り専用モードのため操作を止めました" to "操作を許すには、設定 → 安全 で読み取り専用をオフにしてください"
            "locked" in lower -> "端末がロック中です" to "ロックを解除してからもう一度試してください"
            "screen is off" in lower || "screen_off" in lower ->
                "画面が消えています" to "画面を点けるか、設定 → 端末 で「画面起こし」をオンにしてください"
            "not ready" in lower || "accessibility" in lower ->
                "ユーザー補助がオフです" to "Android の設定 → ユーザー補助 で Muse in Hand をオンにしてください"
            "action denied" in lower -> "操作を拒否しました" to null
            "confirmation timed out" in lower -> "確認の時間切れで中止しました" to "必要に応じて再度指示してください"
            "timed out" in lower || "timeout" in lower || "network" in lower ->
                "時間切れまたは通信エラーで止まりました" to "Wi-Fi やモバイル通信を確認し、もう一度試してください"
            "rate_limited" in lower -> "画面撮影が短時間に重なりました" to "数秒おいてもう一度試してください"
            "secure_window" in lower -> "保護された画面のため撮影できませんでした" to null
            "stopped by" in lower -> "操作を止めました" to null
            "queue timeout" in lower -> "前の操作が続いていたため見送りました" to "少し待ってからもう一度試してください"
            "token refresh" in lower || "refused" in lower || "auth" in lower ->
                "Muse との認証が切れました" to "設定 → Bluetooth でペアリング から登録し直してください"
            else -> "エラーが発生しました（$raw）" to "通信状態や設定を確認し、続く場合は再接続してください"
        }
    }
}

/** Pre-check for Android Bluetooth adapter name before starting BLE pairing (DESIGN.md 3.4). */
object BluetoothNameCheck {
    const val PREFIX = "MG-"
    const val MAX_UTF8_BYTES = 29

    sealed class Result {
        data class Ok(val name: String) : Result()
        data object Unknown : Result()
        data class MissingPrefix(val name: String) : Result()
        data class TooLong(val name: String, val byteLength: Int) : Result()
    }

    fun evaluate(rawName: String?): Result {
        val name = rawName?.trim().orEmpty()
        if (name.isEmpty()) return Result.Unknown
        val bytes = name.toByteArray(Charsets.UTF_8).size
        if (bytes > MAX_UTF8_BYTES) return Result.TooLong(name, bytes)
        if (!name.startsWith(PREFIX)) return Result.MissingPrefix(name)
        return Result.Ok(name)
    }
}
