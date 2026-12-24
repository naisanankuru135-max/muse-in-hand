// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.command

/** Security preset level per device (SPEC 4.4). */
enum class SecurityLevel(val wire: String) {
    BACKUP("backup"),
    MAIN("main");

    companion object {
        fun fromWire(value: String?): SecurityLevel = entries.firstOrNull { it.wire == value } ?: BACKUP
    }
}

/** Configuration for operations requiring explicit owner confirmation (SPEC 4.4). */
data class ApprovalSettings(
    val confirmDangerWords: Boolean = true,
    val confirmEnterType: Boolean = false,
    val confirmProtectedApps: Boolean = false,
    val protectedPackages: Set<String> = DEFAULT_PROTECTED_PACKAGES,
    val dangerWords: Set<String> = DEFAULT_DANGER_WORDS,
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {
    companion object {
        const val DEFAULT_TIMEOUT_MS = 90_000L

        val DEFAULT_DANGER_WORDS: Set<String> = setOf(
            "購入", "購入を確定", "注文を確定", "決済", "支払う", "支払いを確定",
            "buy now", "purchase", "checkout", "pay now",
            "削除", "完全に削除", "消去", "アンインストール", "初期化", "リセット", "退会", "アカウント削除",
            "delete", "uninstall", "erase", "factory reset",
            "ログアウト", "サインアウト", "パスワードを変更", "権限を削除", "二段階認証をオフ",
            "sign out", "log out",
        )

        val DEFAULT_PROTECTED_PACKAGES: Set<String> = setOf(
            "com.android.settings",
            "jp.naver.line.android",
            "com.google.android.gm",
            "com.amazon.mShop.android.shopping",
            "com.android.vending",
            "com.twitter.android",
        )
    }
}

/** Suggested preset apps for blocking on a main device (SPEC 4.4). */
object SafetyPresets {
    data class PresetApp(
        val category: String,
        val label: String,
        val packageName: String,
        val forceStopDefault: Boolean = false,
    )

    val defaultForceStopPackages: Set<String> = setOf("jp.ne.paypay.android.app")

    val suggestions: List<PresetApp> = listOf(
        // 決済
        PresetApp("決済", "PayPay", "jp.ne.paypay.android.app", forceStopDefault = true),
        PresetApp("決済", "楽天ペイ", "jp.co.rakuten.pay"),
        PresetApp("決済", "d払い", "com.nttdocomo.keitai.payment"),
        PresetApp("決済", "au PAY", "jp.auone.wallet"),
        PresetApp("決済", "メルペイ / メルカリ", "com.kouzoh.mercari"),
        PresetApp("決済", "モバイルSuica", "com.mobilesuica.msb.android"),
        // 銀行
        PresetApp("銀行", "三菱UFJ銀行", "jp.mufg.bk.appl"),
        PresetApp("銀行", "三井住友銀行", "jp.co.smbc.direct"),
        PresetApp("銀行", "みずほ銀行", "jp.co.mizuhobank.mizuhoapp"),
        PresetApp("銀行", "ゆうちょ銀行", "jp.japanpost.jp_bank.YuchoDirectapp"),
        PresetApp("銀行", "楽天銀行", "jp.co.rakuten_bank.rakutenbank"),
        PresetApp("銀行", "PayPay銀行", "jp.co.japannetbank.smtapp.balance"),
        PresetApp("銀行", "住信SBIネット銀行", "jp.co.netbk"),
        // パスワード管理
        PresetApp("パスワード管理", "Bitwarden", "com.x8bit.bitwarden"),
        PresetApp("パスワード管理", "1Password", "com.onepassword.android"),
        PresetApp("パスワード管理", "KeePassDX", "com.kunzisoft.keepass.free"),
        // 認証アプリ
        PresetApp("認証アプリ", "Google 認証システム", "com.google.android.apps.authenticator2"),
        PresetApp("認証アプリ", "Microsoft Authenticator", "com.azure.authenticator"),
        PresetApp("認証アプリ", "Authy", "com.authy.authy"),
    )

    val suggestedBlockedPackages: Set<String> = suggestions.map { it.packageName }.toSet()
}
