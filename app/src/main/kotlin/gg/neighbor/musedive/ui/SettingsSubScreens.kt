// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import gg.neighbor.musedive.a11y.AppLauncher
import gg.neighbor.musedive.core.command.SafetyPresets
import gg.neighbor.musedive.link.MuseLinkService
import gg.neighbor.musedive.museDive
import gg.neighbor.musedive.ui.theme.FlatDivider
import gg.neighbor.musedive.ui.theme.FlatOutlinedButton
import gg.neighbor.musedive.ui.theme.FlatPageColumn
import gg.neighbor.musedive.ui.theme.FlatSectionHeading
import gg.neighbor.musedive.ui.theme.FlatStatusLine
import gg.neighbor.musedive.ui.theme.FlatToggleRow
import gg.neighbor.musedive.ui.theme.FlatTopBar
import gg.neighbor.musedive.ui.theme.LocalPalette
import gg.neighbor.musedive.ui.theme.MuseType
import gg.neighbor.musedive.ui.theme.Space
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BlockedAppsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.museDive
    val palette = LocalPalette.current
    val policy by app.prefs.policy.collectAsState()
    var query by remember { mutableStateOf("") }
    val apps = remember {
        AppLauncher(context).apps()
            .filter { it.packageName != context.packageName }
            .sortedBy { it.label.lowercase() }
    }
    val q = query.trim().lowercase()
    val filtered = apps.filter { q.isEmpty() || it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q) }
    val selected = filtered.filter { it.packageName in policy.blockedPackages }
    val unselected = filtered.filter { it.packageName !in policy.blockedPackages }

    FlatPageColumn {
        FlatTopBar(title = "読ませないアプリ", onBack = onBack)
        Spacer(Modifier.height(Space.m))
        Text(
            "通常の除外は、ユーザー補助をオンのまま画面の読み取りと操作だけを止めます。PayPay のようにユーザー補助オンで警告が出るアプリだけ「強制停止」を使います。",
            style = MuseType.note,
            color = palette.ink2,
        )
        Spacer(Modifier.height(Space.m))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("アプリ名・パッケージ名で検索") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.m))
        FlatOutlinedButton("おすすめ候補を一括追加（銀行・決済・認証）", {
            val installed = apps.map { it.packageName }.toSet()
            val toAdd = SafetyPresets.suggestedBlockedPackages.filter { it in installed }.toSet()
            val merged = policy.blockedPackages + if (toAdd.isNotEmpty()) toAdd else SafetyPresets.suggestedBlockedPackages
            app.prefs.setBlocked(merged)
            app.prefs.setForceStopPackages(policy.forceStopPackages + SafetyPresets.defaultForceStopPackages)
        })

        if (selected.isNotEmpty()) {
            FlatSectionHeading("選択済み（${selected.size}件）")
            selected.forEach { launcher ->
                val forceStop = launcher.packageName in policy.forceStopPackages
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(value = true, role = Role.Checkbox) {
                                app.prefs.setBlocked(policy.blockedPackages - launcher.packageName)
                            }
                            .padding(vertical = Space.s),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.m),
                    ) {
                        Checkbox(checked = true, onCheckedChange = null)
                        Column(Modifier.weight(1f)) {
                            Text(launcher.label, style = MuseType.body, color = palette.ink)
                            Text(launcher.packageName, style = MuseType.small, color = palette.ink2)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(value = forceStop, role = Role.Switch) { on ->
                                val next = if (on) policy.forceStopPackages + launcher.packageName
                                else policy.forceStopPackages - launcher.packageName
                                app.prefs.setForceStopPackages(next)
                            }
                            .padding(start = Space.xxl, bottom = Space.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("開いたらユーザー補助も停止", style = MuseType.small, color = palette.ink2, modifier = Modifier.weight(1f))
                        Switch(checked = forceStop, onCheckedChange = null)
                    }
                    FlatDivider()
                }
            }
        }

        FlatSectionHeading("その他のアプリ（${unselected.size}件）")
        if (unselected.isEmpty()) {
            Text("一致するアプリはありません", style = MuseType.note, color = palette.ink2)
        } else {
            unselected.forEach { launcher ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = false, role = Role.Checkbox) {
                            app.prefs.setBlocked(policy.blockedPackages + launcher.packageName)
                        }
                        .padding(vertical = Space.s),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.m),
                ) {
                    Checkbox(checked = false, onCheckedChange = null)
                    Column(Modifier.weight(1f)) {
                        Text(launcher.label, style = MuseType.body, color = palette.ink)
                        Text(launcher.packageName, style = MuseType.small, color = palette.ink2)
                    }
                }
                FlatDivider()
            }
        }
    }
}

@Composable
fun ApprovalSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.museDive
    val palette = LocalPalette.current
    val policy by app.prefs.policy.collectAsState()
    val settings = policy.approval
    var query by remember { mutableStateOf("") }
    val apps = remember {
        AppLauncher(context).apps()
            .filter { it.packageName != context.packageName }
            .sortedBy { it.label.lowercase() }
    }
    val q = query.trim().lowercase()
    val filtered = apps.filter { q.isEmpty() || it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q) }
    val selected = filtered.filter { it.packageName in settings.protectedPackages }
    val unselected = filtered.filter { it.packageName !in settings.protectedPackages }

    FlatPageColumn {
        FlatTopBar(title = "確認必須の操作", onBack = onBack)
        Spacer(Modifier.height(Space.m))
        Text(
            "下の条件に当てはまる操作は、実行前にスマホ画面と通知で確認を出します。最大90秒待ち、応答がない場合は自動で中止します。",
            style = MuseType.note,
            color = palette.ink2,
        )

        FlatSectionHeading("判定の種類")
        FlatToggleRow(
            title = "注意が必要な言葉を含むボタン",
            subtitle = "購入・決済の確定、データの削除、アカウントや安全設定の変更のみ（既定オン）",
            checked = settings.confirmDangerWords,
            onCheckedChange = { app.prefs.setApprovalSettings(settings.copy(confirmDangerWords = it)) },
        )
        FlatDivider()
        FlatToggleRow(
            title = "Enter 付きの文字入力・Enter キー",
            subtitle = "通常は指示そのものを許可として扱うため既定オフ。必要なときだけオンにしてください",
            checked = settings.confirmEnterType,
            onCheckedChange = { app.prefs.setApprovalSettings(settings.copy(confirmEnterType = it)) },
        )
        FlatDivider()
        FlatToggleRow(
            title = "保護対象アプリ内の操作",
            subtitle = "既定オフ。特定アプリ内の全操作を確認したいときだけオンにしてください",
            checked = settings.confirmProtectedApps,
            onCheckedChange = { app.prefs.setApprovalSettings(settings.copy(confirmProtectedApps = it)) },
        )

        FlatSectionHeading("保護対象アプリ（現在 ${settings.protectedPackages.size}件）")
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("アプリ名・パッケージ名で検索") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.s))
        (selected + unselected).forEach { launcher ->
            val checked = launcher.packageName in settings.protectedPackages
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(value = checked, role = Role.Checkbox) { on ->
                        val next = if (on) settings.protectedPackages + launcher.packageName
                        else settings.protectedPackages - launcher.packageName
                        app.prefs.setApprovalSettings(settings.copy(protectedPackages = next))
                    }
                    .padding(vertical = Space.s),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                Checkbox(checked = checked, onCheckedChange = null)
                Column(Modifier.weight(1f)) {
                    Text(launcher.label, style = MuseType.body, color = palette.ink)
                    Text(launcher.packageName, style = MuseType.small, color = palette.ink2)
                }
            }
            FlatDivider()
        }
    }
}

@Composable
fun AuditLogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.museDive
    val palette = LocalPalette.current
    val entries by app.auditLog.entries.collectAsState()
    val retentionDays by app.prefs.auditRetentionDays.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("操作記録をすべて消しますか？") },
            text = { Text("元に戻せません。") },
            confirmButton = {
                TextButton(onClick = {
                    app.auditLog.clear()
                    confirmClear = false
                }) { Text("消去する", color = palette.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("やめる") }
            },
        )
    }

    fun shareText(title: String, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    FlatPageColumn {
        FlatTopBar(title = "操作記録", onBack = onBack)
        Spacer(Modifier.height(Space.m))
        Text(
            "画面の文字、入力した文、タップしたボタンの文字は記録されません。保持期間: ${retentionDays}日。",
            style = MuseType.note,
            color = palette.ink2,
        )
        Spacer(Modifier.height(Space.m))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            FlatOutlinedButton(
                text = "CSV 書き出し",
                onClick = { shareText("Muse in Hand 操作記録 (CSV)", app.auditLog.exportCsv()) },
                enabled = entries.isNotEmpty(),
                modifier = Modifier.weight(1f),
            )
            FlatOutlinedButton(
                text = "JSONL 書き出し",
                onClick = { shareText("Muse in Hand 操作記録 (JSONL)", app.auditLog.exportJsonLines()) },
                enabled = entries.isNotEmpty(),
                modifier = Modifier.weight(1f),
            )
        }
        if (entries.isNotEmpty()) {
            Spacer(Modifier.height(Space.xs))
            TextButton(onClick = { confirmClear = true }) {
                Text("記録をすべて消す", color = palette.error)
            }
        }

        FlatSectionHeading("直近の記録（${entries.size}件）")
        if (entries.isEmpty()) {
            Text("まだ操作の記録はありません", style = MuseType.note, color = palette.ink2)
        } else {
            val fmt = remember { SimpleDateFormat("MM/dd HH:mm:ss", Locale.JAPAN) }
            entries.forEach { e ->
                val appLabel = e.appName ?: e.packageName ?: "端末"
                val opLabel = UiMessages.commandLabel(e.command)
                val statusLabel = if (e.ok) "成功" else "失敗"
                val approvalLabel = UiMessages.approvalOutcomeLabel(e.approval)
                Column(Modifier.fillMaxWidth().padding(vertical = Space.s), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(fmt.format(Date(e.atEpochMs)), style = MuseType.small, color = palette.ink2, modifier = Modifier.weight(1f))
                        Text(statusLabel, style = MuseType.small, color = if (e.ok) palette.ok else palette.error)
                    }
                    Text("${e.deviceName} · $appLabel · $opLabel", style = MuseType.body, color = palette.ink)
                    val metaLine = buildList {
                        add(e.argMeta)
                        add("${e.durationMs}ms")
                        if (approvalLabel != null) add("確認:$approvalLabel")
                    }.joinToString(" · ")
                    Text(metaLine, style = MuseType.small, color = palette.ink2)
                    if (!e.ok) {
                        Text(UiMessages.errorGuide(e.errorCode).first, style = MuseType.small, color = palette.error)
                    }
                }
                FlatDivider()
            }
        }
    }
}

@Composable
fun OppoCheckScreen(setup: SetupState, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.museDive
    val palette = LocalPalette.current
    val autoStart by app.prefs.oppoAutoStartChecked.collectAsState()
    val recentsLocked by app.prefs.oppoRecentsLockedChecked.collectAsState()
    val fgsType by MuseLinkService.foregroundServiceType.collectAsState()
    var micGranted by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        if (granted && MuseLinkService.running.value) {
            MuseLinkService.start(context, withMicrophone = true)
        }
    }

    FlatPageColumn {
        FlatTopBar(title = "常駐点検", onBack = onBack)
        Spacer(Modifier.height(Space.m))
        Text(
            "OPPO（ColorOS）など裏のアプリを止めやすい端末向けの点検です。結果は状態確認（device.health）にも含まれます。",
            style = MuseType.note,
            color = palette.ink2,
        )

        FlatSectionHeading("自動で判定した項目")
        FlatStatusLine(
            label = "電池の制限なし",
            value = if (setup.battery) "済" else "未設定",
            toneColor = if (setup.battery) palette.ok else palette.warn,
            actionLabel = "設定",
            onAction = { SettingsLinks.open(context, SettingsLinks.battery()) },
        )
        FlatDivider()
        FlatStatusLine(
            label = "ユーザー補助",
            value = if (setup.accessibility) "オン" else "オフ",
            toneColor = if (setup.accessibility) palette.ok else palette.error,
            actionLabel = "設定",
            onAction = { SettingsLinks.open(context, SettingsLinks.accessibility()) },
        )
        FlatDivider()
        val fgsLabel = when (fgsType) {
            "special_use+microphone" -> "特別用途＋マイク"
            "special_use" -> "特別用途のみ"
            else -> "停止中"
        }
        FlatStatusLine(
            label = "常駐方式（録音はしません）",
            value = fgsLabel,
            toneColor = if (fgsType == "special_use+microphone") palette.ok else palette.warn,
            actionLabel = if (!micGranted) "許可" else null,
            onAction = if (!micGranted) ({ micPermission.launch(Manifest.permission.RECORD_AUDIO) }) else null,
        )
        Text(
            "接続を保つためだけの常駐指定です（元の作者版 v0.1.2 と同じ方式）。画面表示中かつ権限ありのときのみマイク併用で常駐し、裏起動や未許可時は特別用途のみへ落とします。",
            style = MuseType.small,
            color = palette.ink2,
        )

        FlatSectionHeading("手動で確認する項目（OS から取得不可）")
        FlatToggleRow(
            title = "自動起動の許可を確認した",
            subtitle = "アプリ情報 → 電池使用量 / 自動起動 から許可します",
            checked = autoStart,
            onCheckedChange = app.prefs::setOppoAutoStartChecked,
        )
        FlatDivider()
        FlatToggleRow(
            title = "最近使ったアプリでの固定を確認した",
            subtitle = "最近使ったアプリ画面で Muse in Hand のメニューから「ロック」します",
            checked = recentsLocked,
            onCheckedChange = app.prefs::setOppoRecentsLockedChecked,
        )
        Spacer(Modifier.height(Space.l))
        FlatOutlinedButton("アプリ情報を開く", { SettingsLinks.open(context, SettingsLinks.appInfo(context)) })
    }
}
