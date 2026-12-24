// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import gg.neighbor.musedive.AppStatus
import gg.neighbor.musedive.Finish
import gg.neighbor.musedive.core.DeviceProfile
import gg.neighbor.musedive.core.command.ApprovalRequest
import gg.neighbor.musedive.core.command.AuditEntry
import gg.neighbor.musedive.link.MuseLinkService
import gg.neighbor.musedive.museDive
import gg.neighbor.musedive.ui.home.HomeInputs
import gg.neighbor.musedive.ui.home.HomeModel
import gg.neighbor.musedive.ui.home.HomeTone
import gg.neighbor.musedive.ui.home.Primary
import gg.neighbor.musedive.ui.theme.DeviceHeaderBar
import gg.neighbor.musedive.ui.theme.FlatAlertBox
import gg.neighbor.musedive.ui.theme.FlatDangerButton
import gg.neighbor.musedive.ui.theme.FlatDivider
import gg.neighbor.musedive.ui.theme.FlatOutlinedButton
import gg.neighbor.musedive.ui.theme.FlatPrimaryButton
import gg.neighbor.musedive.ui.theme.FlatStatusLine
import gg.neighbor.musedive.ui.theme.LocalPalette
import gg.neighbor.musedive.ui.theme.MuseType
import gg.neighbor.musedive.ui.theme.Space
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    setup: SetupState,
    onSettings: () -> Unit,
    onSetup: () -> Unit,
    onPair: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.museDive
    val profile by app.prefs.deviceProfile.collectAsState()
    val link by app.status.link.collectAsState()
    val banner by app.status.banner.collectAsState()
    val working by app.status.working.collectAsState()
    val policy by app.prefs.policy.collectAsState()
    val running by MuseLinkService.running.collectAsState()
    val pending by app.approvals.pending.collectAsState()
    val auditEntries by app.auditLog.entries.collectAsState()
    val remainingSteps = listOf(setup.notifications, setup.battery).count { !it }

    val home = HomeModel.of(
        HomeInputs(
            essentials = setup.essentials,
            stepsLeft = remainingSteps,
            link = link,
            paused = policy.paused,
            running = running,
            working = working,
            readOnly = policy.readOnly,
            blockedCount = policy.blockedPackages.size,
            accessibility = setup.accessibility,
        ),
    )

    LaunchedEffect(banner) {
        val shown = banner ?: return@LaunchedEffect
        delay(3_000)
        app.status.banner.compareAndSet(shown, null)
    }

    var remainingSeconds by remember(pending?.id) {
        mutableIntStateOf(pending?.let { (it.timeoutMs / 1000L).toInt().coerceAtLeast(1) } ?: 0)
    }
    LaunchedEffect(pending?.id) {
        val req = pending ?: return@LaunchedEffect
        while (true) {
            val elapsed = System.currentTimeMillis() - req.createdAtMs
            val left = ((req.timeoutMs - elapsed + 999L) / 1000L).toInt().coerceAtLeast(0)
            remainingSeconds = left
            if (left <= 0) break
            delay(1_000)
        }
    }

    HomePanel(
        profile = profile,
        home = home,
        link = link,
        accessibilityOn = setup.accessibility,
        blockedCount = policy.blockedPackages.size,
        readOnly = policy.readOnly,
        lastAudit = auditEntries.firstOrNull(),
        pendingApproval = pending,
        remainingSeconds = remainingSeconds,
        banner = banner,
        onDismissBanner = { app.status.banner.value = null },
        onSettings = onSettings,
        onOpenAccessibility = { SettingsLinks.open(context, SettingsLinks.accessibility()) },
        onOpenSetup = onSetup,
        onApprove = { reqId -> app.approvals.respond(reqId, approved = true) },
        onDeny = { reqId -> app.approvals.respond(reqId, approved = false) },
        onPrimary = {
            when (home.primary) {
                Primary.PAUSE -> {
                    app.prefs.setPaused(true)
                    app.approvals.cancelAll()
                }
                Primary.RESUME -> app.prefs.setPaused(false)
                Primary.STOP -> {
                    app.approvals.cancelAll()
                    context.startService(Intent(context, MuseLinkService::class.java).setAction(MuseLinkService.ACTION_STOP_WORK))
                }
                Primary.START -> MuseLinkService.start(context, withMicrophone = true)
                Primary.SETUP -> onSetup()
                Primary.PAIR -> onPair()
            }
        },
        onQuit = { MuseLinkService.quit(context) },
    )
}

@Composable
internal fun HomePanel(
    profile: DeviceProfile,
    home: HomeModel,
    link: AppStatus.Link,
    accessibilityOn: Boolean,
    blockedCount: Int,
    readOnly: Boolean,
    lastAudit: AuditEntry? = null,
    pendingApproval: ApprovalRequest? = null,
    remainingSeconds: Int = 90,
    banner: Finish? = null,
    onDismissBanner: () -> Unit = {},
    onSettings: () -> Unit = {},
    onOpenAccessibility: () -> Unit = {},
    onOpenSetup: () -> Unit = {},
    onApprove: (String) -> Unit = {},
    onDeny: (String) -> Unit = {},
    onPrimary: () -> Unit = {},
    onQuit: () -> Unit = {},
) {
    val palette = LocalPalette.current
    val toneColor = when (home.tone) {
        HomeTone.OK -> palette.ok
        HomeTone.WARN -> palette.warn
        HomeTone.ERROR -> palette.error
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
            DeviceHeaderBar(profile = profile, trailingLabel = "設定", onTrailing = onSettings)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Space.side, vertical = Space.l),
                verticalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                if (pendingApproval != null) {
                    ApprovalAlert(
                        request = pendingApproval,
                        remainingSeconds = remainingSeconds,
                        onApprove = { onApprove(pendingApproval.id) },
                        onDeny = { onDeny(pendingApproval.id) },
                    )
                    Spacer(Modifier.height(Space.xs))
                }

                // 大きな1行状態表示
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Space.s).semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(Space.s),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
                        Box(Modifier.size(14.dp).clip(CircleShape).background(toneColor))
                        Text(home.headline, style = MuseType.statusLarge, color = palette.ink)
                    }
                    home.rawProblem?.let { raw ->
                        val (reason, hint) = UiMessages.errorGuide(raw)
                        Text(reason, style = MuseType.note, color = palette.error)
                        if (!hint.isNullOrBlank()) {
                            Text(hint, style = MuseType.small, color = palette.ink2)
                        }
                    }
                }

                FlatDivider()

                // 状態の内訳（3行）
                val linkLabel = when (link) {
                    AppStatus.Link.Ready -> "接続済み"
                    AppStatus.Link.Connecting -> "接続中"
                    is AppStatus.Link.Retrying -> "再接続中"
                    AppStatus.Link.PairAgain -> "要再登録"
                    AppStatus.Link.NotPaired -> "未登録"
                    AppStatus.Link.Off -> "停止中"
                }
                val linkColor = when (link) {
                    AppStatus.Link.Ready -> palette.ok
                    AppStatus.Link.Connecting, is AppStatus.Link.Retrying -> palette.warn
                    else -> palette.error
                }
                val safetyText = "除外 ${blockedCount}件 · ${if (readOnly) "読み取り専用" else "通常操作"}"
                val safetyColor = if (readOnly) palette.warn else palette.ok

                Column(Modifier.fillMaxWidth()) {
                    FlatStatusLine(label = "接続", value = linkLabel, toneColor = linkColor)
                    FlatStatusLine(
                        label = "ユーザー補助",
                        value = if (accessibilityOn) "オン" else "オフ",
                        toneColor = if (accessibilityOn) palette.ok else palette.error,
                        actionLabel = if (!accessibilityOn) "開く" else null,
                        onAction = if (!accessibilityOn) onOpenAccessibility else null,
                    )
                    FlatStatusLine(
                        label = "安全設定",
                        value = safetyText,
                        toneColor = safetyColor,
                        actionLabel = "変更",
                        onAction = onSettings,
                    )
                }

                FlatDivider()

                // 最後の操作と結果
                Column(Modifier.fillMaxWidth().padding(vertical = Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text("最後の操作", style = MuseType.small, color = palette.ink2)
                    if (lastAudit == null) {
                        Text("まだ操作の記録はありません", style = MuseType.note, color = palette.ink2)
                    } else {
                        val timeText = formatShortTime(lastAudit.atEpochMs)
                        val appLabel = lastAudit.appName ?: lastAudit.packageName ?: "端末"
                        val opLabel = UiMessages.commandLabel(lastAudit.command)
                        val statusText = if (lastAudit.ok) "成功" else "失敗"
                        val statusColor = if (lastAudit.ok) palette.ok else palette.error
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                            Text("$timeText · $appLabel · $opLabel（$statusText）", style = MuseType.note, color = palette.ink)
                        }
                        if (!lastAudit.ok) {
                            val (reason, hint) = UiMessages.errorGuide(lastAudit.errorCode)
                            Text(reason, style = MuseType.small, color = palette.error)
                            if (!hint.isNullOrBlank()) {
                                Text(hint, style = MuseType.small, color = palette.ink2)
                            }
                        }
                    }
                }

                if (home.stepsLeft != null && home.stepsLeft > 0) {
                    FlatDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenSetup).padding(vertical = Space.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("未完了の設定が ${home.stepsLeft}件 あります", style = MuseType.note, color = palette.warn, modifier = Modifier.weight(1f))
                        Text("設定の手順 ›", style = MuseType.small, color = palette.deviceBlue)
                    }
                }
            }

            FlatDivider()

            // 下部の主な操作
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.side, vertical = Space.l),
                verticalArrangement = Arrangement.spacedBy(Space.s),
            ) {
                if (home.primary == Primary.STOP) {
                    FlatDangerButton(text = home.primary.label, onClick = onPrimary)
                } else {
                    FlatPrimaryButton(text = home.primary.label, onClick = onPrimary)
                }
                if (home.primary == Primary.PAUSE) {
                    TextButton(
                        onClick = onQuit,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text("接続を止める", style = MuseType.small, color = palette.ink2)
                    }
                }
            }
        }

        if (banner != null) {
            Row(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .background(palette.surface)
                    .clickable(onClick = onDismissBanner)
                    .padding(horizontal = Space.l, vertical = Space.m)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (banner.ok) palette.ok else palette.error))
                Column(Modifier.weight(1f)) {
                    Text(banner.title, style = MuseType.headline, color = palette.ink)
                    Text(banner.body, style = MuseType.small, color = palette.ink2, maxLines = 2)
                }
                Text("閉じる", style = MuseType.small, color = palette.ink2)
            }
        }
    }
}

@Composable
private fun ApprovalAlert(
    request: ApprovalRequest,
    remainingSeconds: Int,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
) {
    val palette = LocalPalette.current
    val appLabel = request.appName?.takeIf { it.isNotBlank() } ?: "現在の画面"
    val reasonLabel = UiMessages.approvalReasonLabel(request.reason)
    FlatAlertBox(
        title = "操作の確認（残り ${remainingSeconds}秒）",
        body = "$appLabel で「${UiMessages.commandLabel(request.command)}」を実行しようとしています。\n理由: $reasonLabel\n${request.summary}",
        accentColor = palette.warn,
    ) {
        Text("応答がない場合は自動で中止します。", style = MuseType.small, color = palette.ink2)
        Row(Modifier.fillMaxWidth().padding(top = Space.xs), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            FlatOutlinedButton(
                text = "拒否（中止）",
                onClick = onDeny,
                borderColor = palette.error,
                contentColor = palette.error,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Space.xs))
            FlatPrimaryButton(
                text = "許可して実行",
                onClick = onApprove,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun formatShortTime(epochMs: Long): String {
    val fmt = SimpleDateFormat("HH:mm", Locale.JAPAN)
    return fmt.format(Date(epochMs))
}
