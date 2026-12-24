// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import gg.neighbor.musedive.AppPrefs
import gg.neighbor.musedive.core.DeviceColor
import gg.neighbor.musedive.core.command.SafetyPresets
import gg.neighbor.musedive.core.command.SecurityLevel
import gg.neighbor.musedive.link.MuseLinkService
import gg.neighbor.musedive.museDive
import gg.neighbor.musedive.ui.theme.FlatAlertBox
import gg.neighbor.musedive.ui.theme.FlatDivider
import gg.neighbor.musedive.ui.theme.FlatOutlinedButton
import gg.neighbor.musedive.ui.theme.FlatPageColumn
import gg.neighbor.musedive.ui.theme.FlatPrimaryButton
import gg.neighbor.musedive.ui.theme.FlatTopBar
import gg.neighbor.musedive.ui.theme.LocalPalette
import gg.neighbor.musedive.ui.theme.MuseType
import gg.neighbor.musedive.ui.theme.Space

internal enum class Step(val label: String, val title: String, val body: String) {
    WELCOME(
        "はじめに",
        "Muse in Hand へようこそ",
        "Muse 本体アプリから頼んだときに、このスマホの画面を読み、タップや入力などを代わりに行います。音声や文字の指示はいつも通り Muse アプリから送ります。",
    ),
    DEVICE(
        "端末",
        "この端末の見分け方と安全水準",
        "Pixel と OPPO の両方に入れたとき、名前と色で一目で区別できるようにします。",
    ),
    DISCLOSURE(
        "同意",
        "読むものと、その理由",
        "Muse in Hand は、あなたの指示を実行するために Android のユーザー補助を使います。\n\n• 読むもの: 画面の文字と位置、必要時のスクリーンショット\n• 送り先: あなた自身の Muse だけ（必要な指示のときのみ）\n• 読まないもの: パスワード欄の中身、読ませないアプリ\n• 止め方: ホームや通知の一時停止、操作中の「今すぐ止める」、またはユーザー補助をオフ",
    ),
    ACCESSIBILITY(
        "ユーザー補助",
        "ユーザー補助をオンにする",
        "Android の「設定 → ユーザー補助」から Muse in Hand を選び、「Muse in Hand を使用」をオンにしてください。",
    ),
    NOTIFICATIONS(
        "通知",
        "通知を許可する",
        "Muse の操作状態や、確認が必要な操作の「許可／拒否」を受け取るために通知を使います。",
    ),
    BATTERY(
        "電池",
        "裏でも止まらないようにする",
        "画面を消しても接続を保てるよう、電池の最適化を「制限なし」または「最適化しない」に設定してください。",
    ),
    PAIRING(
        "接続登録",
        "Bluetooth でペアリング",
        "SDK トークンと別端末の Muse アプリを使って、Bluetooth で直接登録します。",
    ),
    START(
        "開始",
        "準備が整いました",
        "接続を始めると、Muse からこの端末を確認・操作できるようになります。",
    ),
}

internal enum class SetupAction {
    BACK, NEXT, AGREE, DECLINE, ACCESSIBILITY, APP_INFO, NOTIFY, BATTERY, PAIR, START, HOME,
}

@Composable
fun Onboarding(resumes: Int, onPair: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.museDive.prefs
    val profile by prefs.deviceProfile.collectAsState()
    val policy by prefs.policy.collectAsState()
    var index by rememberSaveable {
        mutableIntStateOf(Step.entries.firstOrNull { it.name == prefs.setupStep }?.ordinal ?: 0)
    }
    fun move(to: Int) {
        index = to.coerceIn(0, Step.entries.lastIndex)
        prefs.setupStep = Step.entries[index].name
    }
    var refresh by remember { mutableIntStateOf(0) }
    val state = remember(resumes, refresh) { SetupState.read(context) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    BackHandler(index > 0) { move(if (state.agreed) index - 1 else 0) }

    SetupPage(
        requested = Step.entries[index],
        state = state,
        deviceName = profile.displayName,
        deviceColor = profile.color,
        securityLevel = policy.securityLevel,
        isOppo = AppPrefs.isOppoFamilyManufacturer(Build.MANUFACTURER),
        onDeviceNameChange = { prefs.setDeviceName(it) },
        onDeviceColorChange = { prefs.setDeviceColor(it) },
        onSecurityLevelChange = { level ->
            prefs.setSecurityLevel(level)
            if (level == SecurityLevel.MAIN) {
                prefs.setReadOnly(true)
            }
        },
        onApplyPresets = {
            prefs.setBlocked(policy.blockedPackages + SafetyPresets.suggestedBlockedPackages)
            prefs.setForceStopPackages(policy.forceStopPackages + SafetyPresets.defaultForceStopPackages)
        },
    ) { action ->
        when (action) {
            SetupAction.BACK -> move(if (state.agreed) index - 1 else 0)
            SetupAction.NEXT -> move(index + 1)
            SetupAction.AGREE -> {
                prefs.setAgreed(true)
                refresh++
                move(Step.ACCESSIBILITY.ordinal)
            }
            SetupAction.DECLINE -> {
                prefs.setAgreed(false)
                if (MuseLinkService.running.value) MuseLinkService.quit(context) else prefs.shouldRun = false
                onDone()
            }
            SetupAction.ACCESSIBILITY -> SettingsLinks.open(context, SettingsLinks.accessibility())
            SetupAction.APP_INFO -> SettingsLinks.open(context, SettingsLinks.appInfo(context))
            SetupAction.NOTIFY -> if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            SetupAction.BATTERY -> SettingsLinks.open(context, SettingsLinks.battery())
            SetupAction.PAIR -> onPair()
            SetupAction.START -> {
                if (state.essentials) MuseLinkService.start(context, withMicrophone = true)
                onDone()
            }
            SetupAction.HOME -> onDone()
        }
    }
}

@Composable
internal fun SetupPage(
    requested: Step,
    state: SetupState,
    deviceName: String = "Pixel用",
    deviceColor: DeviceColor = DeviceColor.BLUE,
    securityLevel: SecurityLevel = SecurityLevel.BACKUP,
    isOppo: Boolean = false,
    onDeviceNameChange: (String) -> Unit = {},
    onDeviceColorChange: (DeviceColor) -> Unit = {},
    onSecurityLevelChange: (SecurityLevel) -> Unit = {},
    onApplyPresets: () -> Unit = {},
    act: (SetupAction) -> Unit,
) {
    val palette = LocalPalette.current
    val step = if (!state.agreed && requested > Step.DISCLOSURE) Step.DISCLOSURE else requested
    val granted = when (step) {
        Step.ACCESSIBILITY -> state.accessibility
        Step.NOTIFICATIONS -> state.notifications
        Step.BATTERY -> state.battery
        Step.PAIRING -> state.paired
        else -> null
    }
    val incomplete = step == Step.START && !state.essentials
    var nameInput by remember(deviceName) { mutableStateOf(deviceName) }

    key(step) {
        FlatPageColumn {
            FlatTopBar(
                title = if (incomplete) "残りの設定はあとから" else step.title,
                onBack = if (step == Step.WELCOME) null else ({ act(SetupAction.BACK) }),
                trailing = {
                    Text("${step.ordinal + 1} / ${Step.entries.size}", style = MuseType.small, color = palette.ink2)
                },
            )

            // 段階の一覧（完了・現在・残り）
            Column(Modifier.fillMaxWidth().padding(vertical = Space.m), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                val row1 = Step.entries.take(4)
                val row2 = Step.entries.drop(4)
                StepChipRow(row1, step)
                StepChipRow(row2, step)
            }
            FlatDivider()
            Spacer(Modifier.height(Space.l))

            if (granted == true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(palette.ok))
                    Text("この段階は完了しています", style = MuseType.headline, color = palette.ok)
                }
                Spacer(Modifier.height(Space.l))
            } else {
                Text(
                    if (incomplete) "Muse がこの端末を操作するには、ユーザー補助とペアリングが必要です。未完了の項目はホーム画面に残して案内します。"
                    else step.body,
                    style = MuseType.body,
                    color = palette.ink,
                )
                Spacer(Modifier.height(Space.l))
            }

            when (step) {
                Step.DEVICE -> {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = {
                            nameInput = it
                            onDeviceNameChange(it)
                        },
                        label = { Text("端末の表示名（例: Pixel用 / OPPO用）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(Space.l))
                    Text("端末の色（状態の色と別系統）", style = MuseType.small, color = palette.ink2)
                    Spacer(Modifier.height(Space.s))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                        for ((color, label) in listOf(
                            DeviceColor.BLUE to "青",
                            DeviceColor.PURPLE to "紫",
                            DeviceColor.TEAL to "ティール",
                        )) {
                            val selected = deviceColor == color
                            val accent = palette.deviceAccent(color)
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onDeviceColorChange(color) }
                                    .background(if (selected) palette.surface else palette.paper)
                                    .padding(vertical = Space.m, horizontal = Space.s),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
                                Spacer(Modifier.width(Space.s))
                                Text(
                                    label,
                                    style = MuseType.note.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                                    color = if (selected) palette.ink else palette.ink2,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(Space.l))
                    Text("安全の水準", style = MuseType.small, color = palette.ink2)
                    Spacer(Modifier.height(Space.s))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                        val isBackup = securityLevel == SecurityLevel.BACKUP
                        FlatOutlinedButton(
                            text = if (isBackup) "✓ 予備端末" else "予備端末",
                            onClick = { onSecurityLevelChange(SecurityLevel.BACKUP) },
                            borderColor = if (isBackup) palette.deviceBlue else palette.hairline,
                            modifier = Modifier.weight(1f),
                        )
                        FlatOutlinedButton(
                            text = if (!isBackup) "✓ 本命端末" else "本命端末",
                            onClick = { onSecurityLevelChange(SecurityLevel.MAIN) },
                            borderColor = if (!isBackup) palette.warn else palette.hairline,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (securityLevel == SecurityLevel.MAIN) {
                        Spacer(Modifier.height(Space.m))
                        FlatAlertBox(
                            title = "本命端末向けのおすすめ設定",
                            body = "最初は読み取り専用モードで様子を見ます。下のボタンで代表的な銀行・決済・パスワード管理・認証アプリを除外リストへ一括追加できます。",
                            accentColor = palette.warn,
                        ) {
                            FlatOutlinedButton("除外候補を一括追加", onApplyPresets)
                        }
                    }
                }
                Step.ACCESSIBILITY -> if (granted == false) {
                    FlatPrimaryButton("ユーザー補助を開く", { act(SetupAction.ACCESSIBILITY) })
                    if (Build.VERSION.SDK_INT >= 33) {
                        Spacer(Modifier.height(Space.l))
                        FlatAlertBox(
                            title = "スイッチが押せないとき（制限付き設定）",
                            body = "Android 13 以降では順番が大切です。\n① まず上の「ユーザー補助を開く」でグレーの Muse in Hand を1回タップして案内を出します。\n② そのあと下の「アプリ情報を開く」の右上 ⋮ から「制限付き設定を許可」を選びます。\n③ もう一度ユーザー補助に戻ってオンにします。",
                            accentColor = palette.warn,
                        ) {
                            FlatOutlinedButton("アプリ情報を開く", { act(SetupAction.APP_INFO) })
                        }
                    }
                }
                Step.NOTIFICATIONS -> if (granted == false) {
                    if (Build.VERSION.SDK_INT >= 33) {
                        FlatPrimaryButton("通知を許可する", { act(SetupAction.NOTIFY) })
                        Spacer(Modifier.height(Space.m))
                    }
                    Text("確認画面が出ないときは、アプリ情報から通知をオンにしてください。", style = MuseType.small, color = palette.ink2)
                    Spacer(Modifier.height(Space.s))
                    FlatOutlinedButton("アプリ情報を開く", { act(SetupAction.APP_INFO) })
                }
                Step.BATTERY -> if (granted == false) {
                    FlatPrimaryButton("電池の設定を開く", { act(SetupAction.BATTERY) })
                    if (isOppo) {
                        Spacer(Modifier.height(Space.l))
                        FlatAlertBox(
                            title = "OPPO（ColorOS）向けの追加確認",
                            body = "裏で止められないよう、アプリ情報で「自動起動」を許可し、最近使ったアプリ画面で Muse in Hand を固定してください。",
                            accentColor = palette.warn,
                        ) {
                            FlatOutlinedButton("アプリ情報を開く", { act(SetupAction.APP_INFO) })
                        }
                    }
                }
                Step.PAIRING -> if (granted == false) {
                    FlatPrimaryButton("Bluetooth でペアリング", { act(SetupAction.PAIR) })
                }
                else -> Unit
            }

            Spacer(Modifier.height(Space.xxl))
            when (step) {
                Step.DISCLOSURE -> Row(horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                    FlatOutlinedButton("今はしない", { act(SetupAction.DECLINE) }, modifier = Modifier.weight(1f))
                    FlatPrimaryButton("同意する", { act(SetupAction.AGREE) }, modifier = Modifier.weight(1f))
                }
                Step.START -> if (incomplete) {
                    FlatPrimaryButton("ホームへ", { act(SetupAction.HOME) })
                } else {
                    FlatPrimaryButton("接続を始める", { act(SetupAction.START) })
                }
                else -> if (granted == false) {
                    FlatOutlinedButton("あとで設定して次へ", { act(SetupAction.NEXT) })
                } else {
                    FlatPrimaryButton("次へ", { act(SetupAction.NEXT) })
                }
            }
        }
    }
}

@Composable
private fun StepChipRow(items: List<Step>, current: Step) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        for (item in items) {
            val done = item.ordinal < current.ordinal
            val active = item == current
            val mark = when {
                done -> "✓"
                active -> "●"
                else -> "○"
            }
            val color = when {
                done -> palette.ok
                active -> palette.deviceBlue
                else -> palette.ink2
            }
            Text(
                "$mark ${item.label}",
                style = MuseType.small.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Normal),
                color = color,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
        }
    }
}
