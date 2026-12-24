// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.command

import kotlin.math.abs

enum class ApprovalReason(val wire: String) {
    DANGER_WORD("danger_word"),
    ENTER_TYPE("enter_type"),
    PROTECTED_APP("protected_app"),
}

enum class ApprovalOutcome(val wire: String) {
    APPROVED("approved"),
    DENIED("denied"),
    TIMED_OUT("timed_out"),
}

data class ApprovalRequest(
    val id: String,
    val command: String,
    val packageName: String?,
    val appName: String?,
    val summary: String,
    val reason: ApprovalReason,
    val timeoutMs: Long,
    val createdAtMs: Long,
)

fun interface ApprovalHandler {
    suspend fun request(request: ApprovalRequest): ApprovalOutcome
}

/**
 * Checks whether an incoming command needs explicit owner confirmation (SPEC 4.4).
 * Summaries never embed raw typed text or tapped labels to keep privacy intact.
 */
object ApprovalChecker {
    private val readOnlyCommands = setOf("phone.screen", "camera.capture", "device.health", "device.guide")
    private val leaveCommands = setOf("phone.home", "phone.back")

    fun evaluate(
        command: String,
        params: Params,
        snapshot: ScreenSnapshot?,
        activePackage: String?,
        activeAppName: String?,
        policy: OwnerPolicy,
        nowMs: Long,
        id: String,
    ): ApprovalRequest? {
        if (command in readOnlyCommands) return null
        val settings = policy.approval
        val reason = detectReason(command, params, snapshot, activePackage, settings) ?: return null
        val summary = when (reason) {
            ApprovalReason.DANGER_WORD -> when (command) {
                "phone.run" -> "手順内に注意が必要な操作が含まれています"
                else -> "画面のボタンをタップ（注意ワード検出）"
            }
            ApprovalReason.ENTER_TYPE -> when (command) {
                "phone.type" -> "Enter付きの文字入力を実行します"
                "phone.key" -> "Enterキーを押します"
                else -> "手順内にEnter操作が含まれています"
            }
            ApprovalReason.PROTECTED_APP -> "保護対象アプリ内で操作を実行します"
        }
        return ApprovalRequest(
            id = id,
            command = command,
            packageName = activePackage,
            appName = activeAppName ?: activePackage,
            summary = summary,
            reason = reason,
            timeoutMs = settings.timeoutMs.coerceAtLeast(1_000L),
            createdAtMs = nowMs,
        )
    }

    private fun detectReason(
        command: String,
        params: Params,
        snapshot: ScreenSnapshot?,
        activePackage: String?,
        settings: ApprovalSettings,
    ): ApprovalReason? {
        val dangerLower = settings.dangerWords.map { it.lowercase() }.filter { it.isNotEmpty() }
        when (command) {
            "phone.tap" -> {
                if (settings.confirmDangerWords && hitsDangerWordOnTap(params, snapshot, dangerLower)) {
                    return ApprovalReason.DANGER_WORD
                }
            }
            "phone.type" -> {
                if (settings.confirmEnterType && params.flag("enter") == true) {
                    return ApprovalReason.ENTER_TYPE
                }
            }
            "phone.key" -> {
                val key = params.string("key")?.trim()?.lowercase()
                if (settings.confirmEnterType && (key == "enter" || key == "return")) {
                    return ApprovalReason.ENTER_TYPE
                }
            }
            "phone.run" -> {
                val plan = params.string("plan").orEmpty()
                if (settings.confirmDangerWords && planHasDangerTap(plan, dangerLower)) {
                    return ApprovalReason.DANGER_WORD
                }
                if (settings.confirmEnterType && planHasEnter(plan)) {
                    return ApprovalReason.ENTER_TYPE
                }
            }
        }
        if (settings.confirmProtectedApps && command !in leaveCommands && command != "phone.open") {
            if (activePackage != null && activePackage in settings.protectedPackages) {
                return ApprovalReason.PROTECTED_APP
            }
        }
        return null
    }

    private fun hitsDangerWordOnTap(params: Params, snapshot: ScreenSnapshot?, dangerLower: List<String>): Boolean {
        if (dangerLower.isEmpty()) return false
        val label = params.label()
        if (label != null) {
            val lower = label.lowercase()
            if (dangerLower.any { it in lower }) return true
            val hit = snapshot?.items?.let { ScreenText.matches(it, label) }
                ?.getOrNull((params.int("index") ?: 0).coerceAtLeast(0))
            if (hit != null && dangerLower.any { it in hit.text.lowercase() }) return true
            return false
        }
        val x = params.number("x") ?: return false
        val y = params.number("y") ?: return false
        val items = snapshot?.items ?: return false
        val hit = items.filter { x in it.left..it.right && y in it.top..it.bottom }
            .minByOrNull { abs(it.centerX - x) + abs(it.centerY - y) }
        return hit != null && dangerLower.any { it in hit.text.lowercase() }
    }

    private fun planHasDangerTap(plan: String, dangerLower: List<String>): Boolean {
        if (dangerLower.isEmpty()) return false
        return plan.split('\n', '\r', ';').any { raw ->
            val line = raw.trim().replace(Regex("^\\d+[.):]?\\s+"), "")
            if (!line.startsWith("TAP ", ignoreCase = true)) return@any false
            val arg = line.substring(4).lowercase()
            dangerLower.any { it in arg }
        }
    }

    private fun planHasEnter(plan: String): Boolean =
        plan.split('\n', '\r', ';').any { raw ->
            val line = raw.trim().replace(Regex("^\\d+[.):]?\\s+"), "")
            line.equals("ENTER", ignoreCase = true)
        }
}
