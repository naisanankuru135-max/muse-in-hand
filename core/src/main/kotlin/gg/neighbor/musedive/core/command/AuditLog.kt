// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.command

import gg.neighbor.musedive.core.plan.PlanChars
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Persistent audit entry without screen texts, typed text, or tapped labels (SPEC 4.5). */
@Serializable
data class AuditEntry(
    val atEpochMs: Long,
    val deviceName: String,
    val packageName: String?,
    val appName: String?,
    val command: String,
    val argMeta: String,
    val ok: Boolean,
    val errorCode: String?,
    val approval: String? = null,
    val durationMs: Long,
)

/** Builds privacy-safe argument metadata strings for [AuditEntry]. */
object AuditSanitizer {
    fun argMeta(command: String, params: Params): String = when (command) {
        "phone.tap" -> {
            val parts = mutableListOf<String>()
            parts += if (params.label() != null) "label" else "xy"
            if (params.flag("double") == true) parts += "double"
            params.int("long_press_ms")?.takeIf { it >= 100 }?.let { parts += "long=${it.coerceAtMost(2000)}" }
            "tap(${parts.joinToString(",")})"
        }
        "phone.type" -> {
            val len = params.string("text")?.let(PlanChars::length) ?: 0
            val enter = params.flag("enter") == true
            val clear = params.flag("clear") == true
            "type(length=$len,enter=$enter,clear=$clear)"
        }
        "phone.screen" -> {
            val hasCrop = CropRect.fromParams(params) != null || params.has("crop")
            val img = params.flag("include_image") != false
            if (hasCrop) "screen(crop,img=$img)" else "screen(img=$img)"
        }
        "camera.capture" -> "capture"
        "phone.key" -> "key"
        "phone.swipe" -> {
            val dir = params.string("direction")?.lowercase()
            if (dir in setOf("up", "down", "left", "right")) "swipe($dir)" else "swipe(xy)"
        }
        "phone.back" -> "back"
        "phone.home" -> "home"
        "phone.open" -> "open(app)"
        "phone.run" -> "run(plan)"
        "device.health" -> "health"
        "device.guide" -> "guide"
        else -> command
    }
}

object AuditRetention {
    const val DEFAULT_DAYS = 30
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    fun prune(entries: List<AuditEntry>, nowEpochMs: Long, retentionDays: Int): List<AuditEntry> {
        val days = retentionDays.coerceIn(1, 365)
        val cutoff = nowEpochMs - days * DAY_MS
        return entries.filter { it.atEpochMs >= cutoff }
    }
}

object AuditExporter {
    private val json = Json { encodeDefaults = true }

    fun toJsonLines(entries: List<AuditEntry>): String =
        entries.joinToString("\n") { json.encodeToString(it) }

    fun parseJsonLine(line: String): AuditEntry? =
        line.trim().takeIf { it.isNotEmpty() }?.let { runCatching { json.decodeFromString<AuditEntry>(it) }.getOrNull() }

    fun toCsv(entries: List<AuditEntry>): String {
        val header = "at_epoch_ms,device_name,package_name,app_name,command,arg_meta,ok,error_code,approval,duration_ms"
        val rows = entries.map { e ->
            listOf(
                e.atEpochMs.toString(),
                e.deviceName,
                e.packageName.orEmpty(),
                e.appName.orEmpty(),
                e.command,
                e.argMeta,
                e.ok.toString(),
                e.errorCode.orEmpty(),
                e.approval.orEmpty(),
                e.durationMs.toString(),
            ).joinToString(",") { csvCell(it) }
        }
        return (listOf(header) + rows).joinToString("\n")
    }

    private fun csvCell(value: String): String {
        val needsQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuote) "\"" + value.replace("\"", "\"\"") + "\"" else value
    }
}
