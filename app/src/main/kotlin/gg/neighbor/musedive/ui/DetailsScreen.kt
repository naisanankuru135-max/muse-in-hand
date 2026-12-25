// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.ui

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import gg.neighbor.musedive.AppPrefs
import gg.neighbor.musedive.AppStatus
import gg.neighbor.musedive.BuildConfig
import gg.neighbor.musedive.R
import gg.neighbor.musedive.core.DeviceColor
import gg.neighbor.musedive.core.avatar.JollyLiveliness
import gg.neighbor.musedive.core.avatar.JollyOutfit
import gg.neighbor.musedive.core.avatar.JollyWeather
import gg.neighbor.musedive.core.command.SecurityLevel
import gg.neighbor.musedive.link.MuseLinkService
import gg.neighbor.musedive.museDive
import gg.neighbor.musedive.notify.MuseNotificationListener
import gg.neighbor.musedive.talk.TalkTileService
import gg.neighbor.musedive.widget.JollyWidgetProvider
import gg.neighbor.musedive.ui.theme.FlatDangerButton
import gg.neighbor.musedive.ui.theme.FlatDivider
import gg.neighbor.musedive.ui.theme.FlatNavRow
import gg.neighbor.musedive.ui.theme.FlatOutlinedButton
import gg.neighbor.musedive.ui.theme.FlatPageColumn
import gg.neighbor.musedive.ui.theme.FlatSectionHeading
import gg.neighbor.musedive.ui.theme.FlatToggleRow
import gg.neighbor.musedive.ui.theme.FlatTopBar
import gg.neighbor.musedive.ui.theme.LocalPalette
import gg.neighbor.musedive.ui.theme.MuseType
import gg.neighbor.musedive.ui.theme.Space

private const val UPSTREAM_REPO_URL = "https://github.com/notef-neighbor/musedive-android"

@Composable
fun DetailsScreen(
    setup: SetupState,
    onBack: () -> Unit,
    onPair: () -> Unit,
    onSetup: () -> Unit,
    onOpenBlockedApps: () -> Unit = {},
    onOpenApprovalSettings: () -> Unit = {},
    onOpenAuditLogs: () -> Unit = {},
    onOpenOppoCheck: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.museDive
    val palette = LocalPalette.current
    val profile by app.prefs.deviceProfile.collectAsState()
    val policy by app.prefs.policy.collectAsState()
    val link by app.status.link.collectAsState()
    val running by MuseLinkService.running.collectAsState()
    val avatarOn by app.prefs.showAvatar.collectAsState()
    val use3dJolly by app.prefs.use3dJolly.collectAsState()
    val jollyOutfit by app.prefs.jollyOutfit.collectAsState()
    val jollySizeDp by app.prefs.jollySizeDp.collectAsState()
    val jollyLiveliness by app.prefs.jollyLiveliness.collectAsState()
    val jollyWeather by app.prefs.jollyWeather.collectAsState()
    val weatherAutoFetch by app.prefs.weatherAutoFetch.collectAsState()
    val notifyAllowed by app.prefs.notificationAllowPackages.collectAsState()
    val wifiSsidEnabled by app.prefs.wifiSsidEnabled.collectAsState()
    val retentionDays by app.prefs.auditRetentionDays.collectAsState()
    val auditEntries by app.auditLog.entries.collectAsState()
    val autoStartChecked by app.prefs.oppoAutoStartChecked.collectAsState()
    val recentsLockedChecked by app.prefs.oppoRecentsLockedChecked.collectAsState()

    var showForgetDialog by remember { mutableStateOf(false) }
    var showNameDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }
    var nameDraft by remember(profile.displayName) { mutableStateOf(profile.displayName) }

    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) app.prefs.setWifiSsidEnabled(true)
    }

    if (showForgetDialog) {
        AlertDialog(
            onDismissRequest = { showForgetDialog = false },
            title = { Text("ペアリングを消しますか？") },
            text = { Text("次に接続するときは、もう一度 Bluetooth でペアリングする必要があります。") },
            confirmButton = {
                TextButton(onClick = {
                    showForgetDialog = false
                    app.pairing.clear()
                    MuseLinkService.instance?.restartLink()
                }) { Text("消去する", color = palette.error) }
            },
            dismissButton = {
                TextButton(onClick = { showForgetDialog = false }) { Text("残す") }
            },
        )
    }

    if (showNameDialog) {
        AlertDialog(
            onDismissRequest = { showNameDialog = false },
            title = { Text("端末の表示名") },
            text = {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    label = { Text("例: Pixel用 / OPPO用") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    app.prefs.setDeviceName(nameDraft)
                    MuseLinkService.instance?.restartLink()
                    showNameDialog = false
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showNameDialog = false }) { Text("キャンセル") }
            },
        )
    }

    if (showLicenseDialog) {
        AlertDialog(
            onDismissRequest = { showLicenseDialog = false },
            title = { Text("ライセンス表記") },
            text = {
                Text(
                    "Muse in Hand は MuseDive for Android (v0.1.2) を土台にした改造版です。\n\n" +
                        "ライセンス: Apache License 2.0\n" +
                        "原著作者表示・NOTICE・THIRD_PARTY_NOTICES.md をリポジトリ内に維持しています。",
                    style = MuseType.note,
                )
            },
            confirmButton = {
                TextButton(onClick = { showLicenseDialog = false }) { Text("閉じる") }
            },
        )
    }

    val linkLabel = when {
        policy.paused -> "一時停止中"
        link == AppStatus.Link.Ready -> "接続済み"
        link == AppStatus.Link.Connecting -> "接続中"
        link is AppStatus.Link.Retrying -> "再接続中"
        link == AppStatus.Link.PairAgain -> "再ペアリングが必要"
        link == AppStatus.Link.NotPaired -> "未登録"
        else -> "停止中"
    }

    val approvalSummary = listOfNotNull(
        if (policy.approval.confirmDangerWords) "言葉" else null,
        if (policy.approval.confirmEnterType) "Enter" else null,
        if (policy.approval.confirmProtectedApps) "アプリ" else null,
    ).joinToString("・").ifEmpty { "なし" }

    val checkOkCount = listOf(setup.battery, setup.accessibility, autoStartChecked, recentsLockedChecked).count { it }

    FlatPageColumn {
        FlatTopBar(title = "設定", onBack = onBack)

        // 1. 端末
        FlatSectionHeading("端末")
        FlatNavRow(
            title = "端末の表示名",
            value = profile.displayName,
            subtitle = "変更すると再接続して Muse 側の表示に反映します",
            onClick = {
                nameDraft = profile.displayName
                showNameDialog = true
            },
        )
        FlatDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = Space.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            Text("端末の色", style = MuseType.body, color = palette.ink, modifier = Modifier.weight(1f))
            for ((color, label) in listOf(
                DeviceColor.BLUE to "青",
                DeviceColor.PURPLE to "紫",
                DeviceColor.TEAL to "ティール",
            )) {
                val selected = profile.color == color
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) palette.surface else palette.paper)
                        .clickable { app.prefs.setDeviceColor(color) }
                        .padding(horizontal = Space.m, vertical = Space.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(palette.deviceAccent(color)))
                    Spacer(Modifier.width(Space.xs))
                    Text(
                        label,
                        style = MuseType.small.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                        color = if (selected) palette.ink else palette.ink2,
                    )
                }
            }
        }
        FlatDivider()
        FlatToggleRow(
            title = "画面起こし",
            subtitle = "操作中だけ画面を点けます（既定オフ）。ロック中は解除せず理由を返します。",
            checked = policy.wakeScreenEnabled,
            onCheckedChange = app.prefs::setWakeScreenEnabled,
        )

        // 2. 安全
        FlatSectionHeading("安全")
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = Space.s),
            horizontalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            val isBackup = policy.securityLevel == SecurityLevel.BACKUP
            FlatOutlinedButton(
                text = if (isBackup) "✓ 予備端末" else "予備端末",
                onClick = { app.prefs.setSecurityLevel(SecurityLevel.BACKUP) },
                borderColor = if (isBackup) palette.deviceBlue else palette.hairline,
                modifier = Modifier.weight(1f),
            )
            FlatOutlinedButton(
                text = if (!isBackup) "✓ 本命端末" else "本命端末",
                onClick = { app.prefs.setSecurityLevel(SecurityLevel.MAIN) },
                borderColor = if (!isBackup) palette.warn else palette.hairline,
                modifier = Modifier.weight(1f),
            )
        }
        FlatDivider()
        FlatNavRow(
            title = "読ませないアプリ",
            value = "${policy.blockedPackages.size}件",
            subtitle = "銀行・決済・パスワード管理・認証アプリなどを保護します",
            onClick = onOpenBlockedApps,
        )
        FlatDivider()
        FlatToggleRow(
            title = "読み取り専用モード",
            subtitle = "画面の読み取りと状態確認だけ許可し、タップや入力を止めます",
            checked = policy.readOnly,
            onCheckedChange = app.prefs::setReadOnly,
        )
        FlatDivider()
        FlatNavRow(
            title = "確認必須の操作",
            value = approvalSummary,
            subtitle = "送信・購入・削除などの実行前に確認を求めます（最大90秒）",
            onClick = onOpenApprovalSettings,
        )
        FlatDivider()
        FlatToggleRow(
            title = "一時停止",
            subtitle = "オンの間はすべての指示を受け付けません",
            checked = policy.paused,
            onCheckedChange = { on ->
                app.prefs.setPaused(on)
                JollyWidgetProvider.updateAll(context)
                if (on) app.approvals.cancelAll()
            },
        )
        FlatDivider()
        val notifyEnabled = remember { MuseNotificationListener.isEnabled(context) }
        FlatNavRow(
            title = "通知の読み取り設定",
            value = if (notifyEnabled) "有効（許可${notifyAllowed.size}件）" else "未許可",
            subtitle = "許可したアプリの通知だけ要約します（認証コード等は伏せます）",
            onClick = {
                runCatching { context.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) }
            },
        )

        // 3. 接続
        FlatSectionHeading("接続")
        Text("状態: $linkLabel", style = MuseType.note, color = palette.ink)
        (link as? AppStatus.Link.Retrying)?.let {
            val (reason, hint) = UiMessages.errorGuide(it.reason)
            Text(reason, style = MuseType.small, color = palette.error)
            if (!hint.isNullOrBlank()) Text(hint, style = MuseType.small, color = palette.ink2)
        }
        Spacer(Modifier.height(Space.s))
        FlatToggleRow(
            title = "接続を続ける",
            checked = running,
            onCheckedChange = { on ->
                when {
                    !on -> MuseLinkService.quit(context)
                    !setup.essentials -> onSetup()
                    else -> MuseLinkService.start(context)
                }
            },
        )
        FlatDivider()
        FlatNavRow(
            title = "初期設定の手順",
            onClick = onSetup,
        )
        FlatDivider()
        FlatNavRow(
            title = "Bluetooth でペアリング",
            onClick = if (setup.agreed) onPair else onSetup,
        )
        FlatDivider()
        FlatToggleRow(
            title = "Wi-Fi 回線名（SSID）を返す",
            subtitle = "状態確認で回線名まで返すときだけオンにします（位置情報権限が必要です）",
            checked = wifiSsidEnabled,
            onCheckedChange = { on ->
                if (!on) {
                    app.prefs.setWifiSsidEnabled(false)
                } else {
                    val granted = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    if (granted) app.prefs.setWifiSsidEnabled(true)
                    else locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                }
            },
        )
        if (setup.paired) {
            Spacer(Modifier.height(Space.s))
            FlatOutlinedButton("再接続する", { MuseLinkService.instance?.restartLink() })
        }

        // 4. 常駐点検
        FlatSectionHeading("常駐点検（OPPO 向け含む）")
        FlatNavRow(
            title = "裏で止まらない設定の点検",
            value = "$checkOkCount / 4",
            subtitle = "自動判定2項目＋手動確認2項目",
            onClick = onOpenOppoCheck,
        )

        // 5. 画面と音
        FlatSectionHeading("画面と音")
        FlatToggleRow(
            title = "フローティングアバターを表示",
            subtitle = "タップで Muse 本体アプリを開きます（未導入時は Muse in Hand）",
            checked = avatarOn,
            onCheckedChange = app.prefs::setAvatar,
        )
        FlatDivider()
        FlatToggleRow(
            title = "3D ジョリーを使う",
            subtitle = "オフにするとクラシックのドット絵表示へ切り替えます",
            checked = use3dJolly,
            onCheckedChange = app.prefs::setUse3dJolly,
        )
        FlatDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = Space.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Text("お着替え", style = MuseType.body, color = palette.ink)
            Spacer(Modifier.width(Space.s))
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                for ((outfit, label) in listOf(
                    JollyOutfit.AUTO to "自動",
                    JollyOutfit.NONE to "素体",
                    JollyOutfit.SUNGLASSES to "鏡",
                    JollyOutfit.BEANIE to "帽",
                    JollyOutfit.RAINCOAT to "雨",
                    JollyOutfit.NIGHTCAP to "夜",
                    JollyOutfit.SCARF to "巻",
                    JollyOutfit.RIBBON to "結",
                )) {
                    val selected = jollyOutfit == outfit
                    Text(
                        label,
                        style = MuseType.small.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                        color = if (selected) palette.deviceBlue else palette.ink2,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) palette.surface else palette.paper)
                            .clickable { app.prefs.setJollyOutfit(outfit) }
                            .padding(horizontal = Space.s, vertical = Space.xs),
                    )
                }
            }
        }
        FlatDivider()
        FlatToggleRow(
            title = "天気で自動お着替え",
            subtitle = "位置情報を使わず東京の概況天気を30分おきに参照します（雨ならレインコート等）",
            checked = weatherAutoFetch,
            onCheckedChange = app.prefs::setWeatherAutoFetch,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = Space.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Text("天気指定", style = MuseType.body, color = palette.ink)
            Spacer(Modifier.width(Space.s))
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                for (w in JollyWeather.entries) {
                    val selected = jollyWeather == w
                    Text(
                        w.label,
                        style = MuseType.small.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                        color = if (selected) palette.deviceBlue else palette.ink2,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) palette.surface else palette.paper)
                            .clickable { app.prefs.setJollyWeather(w) }
                            .padding(horizontal = Space.s, vertical = Space.xs),
                    )
                }
            }
        }
        FlatDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = Space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("ジョリーの大きさ", style = MuseType.body, color = palette.ink, modifier = Modifier.weight(1f))
            Text("${jollySizeDp}dp", style = MuseType.small.copy(fontWeight = FontWeight.Bold), color = palette.deviceBlue)
        }
        Slider(
            value = jollySizeDp.toFloat(),
            onValueChange = { app.prefs.setJollySizeDp(it.toInt()) },
            valueRange = AppPrefs.MIN_JOLLY_SIZE_DP.toFloat()..AppPrefs.MAX_JOLLY_SIZE_DP.toFloat(),
            modifier = Modifier.fillMaxWidth().padding(bottom = Space.xs),
        )
        FlatDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = Space.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Text("元気さ", style = MuseType.body, color = palette.ink, modifier = Modifier.weight(1f))
            for (level in JollyLiveliness.entries) {
                val selected = jollyLiveliness == level
                Text(
                    level.label,
                    style = MuseType.small.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                    color = if (selected) palette.deviceBlue else palette.ink2,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) palette.surface else palette.paper)
                        .clickable { app.prefs.setJollyLiveliness(level) }
                        .padding(horizontal = Space.m, vertical = Space.s),
                )
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            FlatDivider()
            FlatNavRow(
                title = "クイック設定タイルを追加",
                subtitle = "通知バーからアバター表示を切り替えられます",
                onClick = {
                    runCatching {
                        context.getSystemService(StatusBarManager::class.java).requestAddTileService(
                            ComponentName(context, TalkTileService::class.java),
                            context.getString(R.string.tile_label),
                            Icon.createWithResource(context, R.drawable.ic_talk),
                            context.mainExecutor,
                        ) {}
                    }
                },
            )
        }

        // 6. 記録
        FlatSectionHeading("記録")
        FlatNavRow(
            title = "操作記録を見る",
            value = "${auditEntries.size}件",
            subtitle = "画面の文字や入力文は記録しません",
            onClick = onOpenAuditLogs,
        )
        FlatDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = Space.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            Text("保持期間", style = MuseType.body, color = palette.ink, modifier = Modifier.weight(1f))
            for (days in listOf(7, 30, 90)) {
                val selected = retentionDays == days
                Text(
                    "${days}日",
                    style = MuseType.small.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                    color = if (selected) palette.deviceBlue else palette.ink2,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) palette.surface else palette.paper)
                        .clickable {
                            app.prefs.setAuditRetentionDays(days)
                            app.auditLog.reloadAndPrune()
                        }
                        .padding(horizontal = Space.m, vertical = Space.s),
                )
            }
        }

        // 7. このアプリについて
        FlatSectionHeading("このアプリについて")
        Text("Muse in Hand ${BuildConfig.VERSION_NAME}", style = MuseType.note, color = palette.ink)
        Spacer(Modifier.height(Space.xs))
        FlatNavRow(
            title = "公式リポジトリを開く",
            onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(UPSTREAM_REPO_URL))) } },
        )
        FlatDivider()
        FlatNavRow(
            title = "ライセンス表記（Apache License 2.0）",
            onClick = { showLicenseDialog = true },
        )

        if (setup.paired) {
            Spacer(Modifier.height(Space.xxl))
            FlatDivider()
            Spacer(Modifier.height(Space.l))
            FlatDangerButton("ペアリングを消す", { showForgetDialog = true })
        }
    }
}
