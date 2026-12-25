// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import gg.neighbor.musedive.AppStatus
import gg.neighbor.musedive.R
import gg.neighbor.musedive.a11y.JollySpriteStore
import gg.neighbor.musedive.core.DeviceColor
import gg.neighbor.musedive.core.avatar.JollyState
import gg.neighbor.musedive.museDive
import gg.neighbor.musedive.ui.MainActivity

/** Home-screen widget showing 3D Jolly mood, device name, accent color and status. */
class JollyWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) {
            updateOne(context, manager, id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_PAUSE) {
            val prefs = context.museDive.prefs
            prefs.setPaused(!prefs.policy.value.paused)
            updateAll(context)
        }
    }

    companion object {
        const val ACTION_TOGGLE_PAUSE = "gg.neighbor.museinhand.widget.TOGGLE_PAUSE"

        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, JollyWidgetProvider::class.java))
            for (id in ids) updateOne(context, manager, id)
        }

        private fun updateOne(context: Context, manager: AppWidgetManager, id: Int) {
            val app = context.museDive
            val profile = app.prefs.deviceProfile.value
            val policy = app.prefs.policy.value
            val link = app.status.link.value
            val working = app.status.working.value

            val (mood, statusText) = when {
                policy.paused -> JollyState.SLEEP to "一時停止中"
                working -> JollyState.THINKING to "操作中…"
                link is AppStatus.Link.Ready -> JollyState.IDLE to "使えます"
                link is AppStatus.Link.Connecting -> JollyState.THINKING to "接続中…"
                link is AppStatus.Link.Retrying -> JollyState.ERROR to "再接続中…"
                link is AppStatus.Link.PairAgain -> JollyState.ERROR to "再ペアリング"
                else -> JollyState.ERROR to "未接続"
            }

            val accent = when (profile.color) {
                DeviceColor.PURPLE -> Color.parseColor("#7C4DFF")
                DeviceColor.TEAL -> Color.parseColor("#00897B")
                DeviceColor.ORANGE -> Color.parseColor("#EF6C00")
                DeviceColor.BLUE -> Color.parseColor("#2962FF")
            }

            val views = RemoteViews(context.packageName, R.layout.widget_jolly)
            views.setTextViewText(R.id.widget_device_name, profile.displayName)
            views.setTextViewText(R.id.widget_status, statusText)
            views.setInt(R.id.widget_accent_bar, "setBackgroundColor", accent)

            val bm = JollySpriteStore.loadSingle(context, mood)
            if (bm != null) {
                views.setImageViewBitmap(R.id.widget_jolly_img, bm)
            } else {
                views.setImageViewResource(R.id.widget_jolly_img, R.mipmap.ic_launcher)
            }

            val openIntent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val openPi = PendingIntent.getActivity(
                context, id, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPi)

            val toggleIntent = Intent(context, JollyWidgetProvider::class.java).apply { action = ACTION_TOGGLE_PAUSE }
            val togglePi = PendingIntent.getBroadcast(
                context, id + 1000, toggleIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_pause_btn, togglePi)
            views.setTextViewText(R.id.widget_pause_btn, if (policy.paused) "再開" else "一時停止")

            manager.updateAppWidget(id, views)
        }
    }
}
