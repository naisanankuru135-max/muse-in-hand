// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.notify

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import gg.neighbor.musedive.core.command.NotificationDigest
import gg.neighbor.musedive.core.command.NotificationItem
import gg.neighbor.musedive.museDive

/**
 * In-memory listener for allowlisted app notifications (STEP 2).
 * Notifications are never persisted to disk, and blocked/non-allowlisted packages are dropped immediately.
 */
class MuseNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        super.onListenerDisconnected()
    }

    /** F-03: fire a content-free pulse when an allowlisted (non-blocked) notification arrives. */
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        val pkg = sbn?.packageName ?: return
        val prefs = applicationContext.museDive.prefs
        if (pkg in prefs.notificationAllowPackages.value && pkg !in prefs.policy.value.blockedPackages) {
            applicationContext.museDive.status.notifyPulseSeq.value += 1L
        }
    }

    fun readAllowlisted(context: Context, limit: Int): List<NotificationItem> {
        val prefs = context.museDive.prefs
        val allowed = prefs.notificationAllowPackages.value
        val blocked = prefs.policy.value.blockedPackages
        if (allowed.isEmpty()) return emptyList()
        val pm = context.packageManager
        val raw = runCatching { activeNotifications }.getOrNull().orEmpty().mapNotNull { sbn: StatusBarNotification ->
            val pkg = sbn.packageName ?: return@mapNotNull null
            if (pkg !in allowed || pkg in blocked) return@mapNotNull null
            val extras = sbn.notification?.extras ?: return@mapNotNull null
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
            if (title.isBlank() && text.isBlank()) return@mapNotNull null
            val appName = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
            val canReply = sbn.notification?.actions?.any { it.remoteInputs?.isNotEmpty() == true } == true
            NotificationItem(
                key = sbn.key ?: "$pkg:${sbn.id}",
                packageName = pkg,
                appName = appName,
                title = title,
                text = text,
                postedAtMs = sbn.postTime,
                canReply = canReply,
            )
        }
        return NotificationDigest.filterAllowlisted(raw, allowed, blocked, limit)
    }

    companion object {
        @Volatile
        private var instance: MuseNotificationListener? = null

        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
            val target = ComponentName(context, MuseNotificationListener::class.java).flattenToString()
            return flat.split(':').any { it.equals(target, ignoreCase = true) }
        }

        fun snapshot(context: Context, limit: Int): List<NotificationItem> {
            return instance?.readAllowlisted(context, limit).orEmpty()
        }
    }
}
