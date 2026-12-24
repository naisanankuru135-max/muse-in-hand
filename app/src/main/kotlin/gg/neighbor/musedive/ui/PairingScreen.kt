// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.PasswordVisualTransformation
import gg.neighbor.musedive.core.pairing.PairingStart
import gg.neighbor.musedive.pairing.BlePairingPeripheral
import gg.neighbor.musedive.ui.theme.FlatAlertBox
import gg.neighbor.musedive.ui.theme.FlatDivider
import gg.neighbor.musedive.ui.theme.FlatOutlinedButton
import gg.neighbor.musedive.ui.theme.FlatPageColumn
import gg.neighbor.musedive.ui.theme.FlatPrimaryButton
import gg.neighbor.musedive.ui.theme.FlatSectionHeading
import gg.neighbor.musedive.ui.theme.FlatTopBar
import gg.neighbor.musedive.ui.theme.LocalPalette
import gg.neighbor.musedive.ui.theme.MuseType
import gg.neighbor.musedive.ui.theme.Space

private const val SDK_PAGE = "https://gadgets.muse.ai/settings/sdk-tokens"

@Composable
fun PairingScreen(resumes: Int = 0, onBack: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    var token by remember { mutableStateOf("") }
    var peripheral by remember { mutableStateOf<BlePairingPeripheral?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var btNameCheck by remember { mutableStateOf(readBluetoothNameCheck(context)) }
    val focus = LocalFocusManager.current
    val view = LocalView.current

    LaunchedEffect(resumes) { btNameCheck = readBluetoothNameCheck(context) }
    DisposableEffect(Unit) { onDispose { peripheral?.stop() } }
    BackHandler { onBack() }

    fun start(afterRequest: Boolean, request: (Array<String>) -> Unit) {
        focus.clearFocus()
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
                .filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        } else emptyList()
        when (PairingStart.decide(token, needed.isEmpty(), afterRequest)) {
            PairingStart.INVALID -> problem = "SDK トークンではないようです（mgst_ で始まります）。"
            PairingStart.DENIED -> problem = "Bluetooth ペアリングには「付近のデバイス」の許可が必要です。"
            PairingStart.REQUEST -> request(needed.toTypedArray())
            PairingStart.START -> {
                btNameCheck = readBluetoothNameCheck(context)
                problem = null
                peripheral?.stop()
                val next = BlePairingPeripheral(context, token.trim())
                peripheral = next
                try {
                    next.start()
                    if (next.state.value !is BlePairingPeripheral.State.Failed) token = ""
                } catch (_: SecurityException) {
                    next.stop()
                    problem = "Bluetooth ペアリングには「付近のデバイス」の許可が必要です。"
                }
            }
        }
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        btNameCheck = readBluetoothNameCheck(context)
        start(afterRequest = true) {}
    }

    val current = peripheral
    val state = current?.state?.collectAsState()?.value
    val keepAwake = state is BlePairingPeripheral.State.Advertising || state is BlePairingPeripheral.State.Connected
    DisposableEffect(view, keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }

    FlatPageColumn {
        FlatTopBar(title = "Bluetooth でペアリング", onBack = onBack)

        FlatSectionHeading("1. SDK トークンを貼り付ける")
        Text(
            "gadgets.muse.ai で発行した SDK トークン（mgst_…）を入力します。開始すると入力欄から自動で消去されます。コピー元のクリップボードに残らないようご注意ください。",
            style = MuseType.note,
            color = palette.ink2,
        )
        Spacer(Modifier.height(Space.s))
        FlatOutlinedButton("gadgets.muse.ai を開く", {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SDK_PAGE)))
            } catch (_: ActivityNotFoundException) {
                problem = SDK_PAGE
            }
        })
        Spacer(Modifier.height(Space.m))
        OutlinedTextField(
            value = token,
            onValueChange = { token = it; problem = null },
            label = { Text("SDK トークン（mgst_…）") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(Space.m))
        FlatDivider()

        FlatSectionHeading("2. Bluetooth 名を確認する")
        when (val check = btNameCheck) {
            is BluetoothNameCheck.Result.Ok -> {
                Text("現在の Bluetooth 名: ${check.name}（問題ありません）", style = MuseType.note, color = palette.ok)
            }
            is BluetoothNameCheck.Result.MissingPrefix -> {
                FlatAlertBox(
                    title = "Bluetooth 名の変更が必要です",
                    body = "現在の名前は「${check.name}」です。Muse アプリの一覧に出すため、MG- で始まる短い英数字（例: MG-pixel）に変えてから開始してください。",
                    accentColor = palette.warn,
                ) {
                    FlatOutlinedButton("Bluetooth 設定を開く", { SettingsLinks.open(context, SettingsLinks.bluetooth()) })
                }
            }
            is BluetoothNameCheck.Result.TooLong -> {
                FlatAlertBox(
                    title = "Bluetooth 名が長すぎます",
                    body = "現在の名前（${check.name}）は ${check.byteLength} バイトあり、上限（29 バイト）を超えています。MG-pixel のような短い英数字にしてください。",
                    accentColor = palette.warn,
                ) {
                    FlatOutlinedButton("Bluetooth 設定を開く", { SettingsLinks.open(context, SettingsLinks.bluetooth()) })
                }
            }
            BluetoothNameCheck.Result.Unknown -> {
                Text(
                    "権限許可後に現在の Bluetooth 名を確認します。Muse アプリの一覧に出ない場合は、端末名を MG-pixel のような短い英数字に変えてください。",
                    style = MuseType.note,
                    color = palette.ink2,
                )
            }
        }

        Spacer(Modifier.height(Space.m))
        FlatDivider()

        FlatSectionHeading("3. ペアリングを開始する")
        problem?.let {
            Text(it, style = MuseType.note, color = palette.error, modifier = Modifier.padding(bottom = Space.s))
        }
        if (current == null || state is BlePairingPeripheral.State.Failed || state is BlePairingPeripheral.State.Idle) {
            FlatPrimaryButton(
                text = if (token.isBlank()) "貼り付けて開始" else "Bluetooth ペアリングを開始",
                onClick = {
                    if (token.isBlank()) {
                        val pasted = try {
                            val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                            PairingStart.pasted(clip?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.text)
                        } catch (_: SecurityException) {
                            null
                        }
                        if (pasted == null) {
                            problem = "SDK トークンではないようです（mgst_ で始まります）。"
                            return@FlatPrimaryButton
                        }
                        token = pasted
                    }
                    start(afterRequest = false) { permissions.launch(it) }
                },
            )
        } else if (state !is BlePairingPeripheral.State.Paired) {
            FlatOutlinedButton("やめる", { current.stop() })
        }

        val statusMessage = when (state) {
            BlePairingPeripheral.State.Advertising -> "この画面を開いたまま、別の端末の Muse アプリで「ガジェットを追加」を選んでください。"
            is BlePairingPeripheral.State.Connected -> when (state.stage) {
                BlePairingPeripheral.Stage.CONNECTED -> "Muse アプリとつながりました。情報のやり取りを待っています…"
                BlePairingPeripheral.Stage.HANDSHAKE -> "Muse アプリと暗号化の確認をしています…"
                BlePairingPeripheral.Stage.PROVISIONING -> "トークンを受け取りました。Muse サーバーで確認中…"
                BlePairingPeripheral.Stage.FINALIZING -> "認証が完了しました。接続を開始しています…"
            }
            is BlePairingPeripheral.State.Paired -> "ペアリングが完了し、接続を開始しました（${state.vmName}）"
            is BlePairingPeripheral.State.Failed -> if (problem == null) {
                val hint = when {
                    state.reason.startsWith("muse_auth_") -> "Muse サーバーが認証を拒否しました。SDK トークンが最新か確認してもう一度試してください"
                    state.reason.startsWith("muse_network_") || state.reason == "muse_check_timeout" ->
                        "Muse サーバーへ接続できませんでした。この端末の Wi-Fi / モバイル通信を確認してください"
                    state.reason == "storage_failed" -> "トークンの保存に失敗しました。アプリを再起動してもう一度試してください"
                    else -> null
                }
                if (hint != null) "$hint（${state.reason}）" else "ペアリングが止まりました（${state.reason}）"
            } else null
            else -> null
        }
        if (statusMessage != null) {
            Spacer(Modifier.height(Space.m))
            val color = when (state) {
                is BlePairingPeripheral.State.Paired -> palette.ok
                is BlePairingPeripheral.State.Failed -> palette.error
                else -> palette.ink
            }
            Text(statusMessage, style = MuseType.note, color = color)
        }

        Spacer(Modifier.height(Space.m))
        FlatDivider()

        FlatSectionHeading("4. 別の端末の Muse アプリで追加する")
        Text(
            "Muse アプリのデバイス追加画面で、MG- から始まる端末を選んでください。\nOPPO A5 5G 自身を登録する場合は、Pixel 6a 側に一時的に Muse アプリを入れて追加してください。",
            style = MuseType.note,
            color = palette.ink2,
        )

        FlatSectionHeading("5. 完了したら Bluetooth 名を戻す")
        Text(
            "登録が終わったら、変更した Bluetooth 名は元の名前に戻して構いません。",
            style = MuseType.note,
            color = palette.ink2,
        )
    }
}

@SuppressLint("MissingPermission")
private fun readBluetoothNameCheck(context: Context): BluetoothNameCheck.Result {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
    ) {
        return BluetoothNameCheck.Result.Unknown
    }
    val name = runCatching {
        context.getSystemService(BluetoothManager::class.java)?.adapter?.name
    }.getOrNull()
    return BluetoothNameCheck.evaluate(name)
}
