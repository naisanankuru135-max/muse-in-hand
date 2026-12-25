// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.command

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** A sanitized notification entry for `phone.notifications` (allowlisted apps only). */
data class NotificationItem(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val postedAtMs: Long,
    val canReply: Boolean,
)

/** Privacy-safe filtering & formatting for notifications (SPEC 5). */
object NotificationDigest {
    private val SENSITIVE_HINTS = listOf(
        "認証コード", "確認コード", "ワンタイム", "パスワード", "暗証番号",
        "verification code", "one-time", "otp", "passcode", "password", "pin code",
    )

    fun isSensitive(title: String, text: String): Boolean {
        val combined = "$title $text".lowercase()
        return SENSITIVE_HINTS.any { combined.contains(it) }
    }

    fun filterAllowlisted(
        items: List<NotificationItem>,
        allowedPackages: Set<String>,
        blockedPackages: Set<String>,
        limit: Int = 20,
    ): List<NotificationItem> {
        if (allowedPackages.isEmpty()) return emptyList()
        return items
            .asSequence()
            .filter { it.packageName in allowedPackages && it.packageName !in blockedPackages }
            .sortedByDescending { it.postedAtMs }
            .take(limit.coerceIn(1, 50))
            .map { item ->
                if (isSensitive(item.title, item.text)) {
                    item.copy(text = "[redacted sensitive message]", canReply = false)
                } else {
                    item.copy(
                        title = item.title.take(80),
                        text = item.text.take(240),
                    )
                }
            }
            .toList()
    }

    fun toJson(items: List<NotificationItem>, listenerEnabled: Boolean, allowCount: Int): JsonObject = buildJsonObject {
        put("ok", JsonPrimitive(true))
        put("listener_enabled", JsonPrimitive(listenerEnabled))
        put("allowlisted_apps", JsonPrimitive(allowCount))
        put("count", JsonPrimitive(items.size))
        put("notifications", JsonArray(items.map { n ->
            buildJsonObject {
                put("key", JsonPrimitive(n.key))
                put("package", JsonPrimitive(n.packageName))
                put("app", JsonPrimitive(n.appName))
                put("title", JsonPrimitive(n.title))
                put("text", JsonPrimitive(n.text))
                put("posted_at_ms", JsonPrimitive(n.postedAtMs))
                put("can_reply", JsonPrimitive(n.canReply))
            }
        }))
    }
}
