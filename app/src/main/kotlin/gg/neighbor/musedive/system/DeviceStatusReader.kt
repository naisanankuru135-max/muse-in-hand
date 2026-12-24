// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.system

import android.Manifest
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import gg.neighbor.musedive.AppPrefs
import gg.neighbor.musedive.core.command.OppoCheckStatus
import gg.neighbor.musedive.core.command.PhoneStatus

/** Collects device telemetry for `device.health` and pre-command guards (SPEC 4.2, 6). */
class DeviceStatusReader(private val context: Context, private val prefs: AppPrefs) {
    private val lastExitInfo: Pair<String, Long>? by lazy { readLastExitReason() }

    fun read(foregroundPackage: String?, accessibilityResponsive: Boolean = true): PhoneStatus {
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPercent = if (level >= 0 && scale > 0) (level * 100) / scale else null
        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = if (status == -1) null else (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL || plugged > 0)
        val chargeType = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "ac"
            BatteryManager.BATTERY_PLUGGED_USB -> "usb"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
            BatteryManager.BATTERY_PLUGGED_DOCK -> "dock"
            0 -> "none"
            else -> "unknown"
        }

        val power = runCatching { context.getSystemService(PowerManager::class.java) }.getOrNull()
        val keyguard = runCatching { context.getSystemService(KeyguardManager::class.java) }.getOrNull()
        val screenOn = power?.isInteractive ?: true
        val locked = keyguard?.isKeyguardLocked ?: false

        val stat = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val storageFree = stat?.availableBytes
        val storageTotal = stat?.totalBytes

        val (wifiConnected, wifiSsid) = readWifi()

        val oppo = OppoCheckStatus(
            isOppoFamily = AppPrefs.isOppoFamilyManufacturer(Build.MANUFACTURER),
            batteryUnrestricted = runCatching { power?.isIgnoringBatteryOptimizations(context.packageName) == true }.getOrDefault(false),
            autoStartChecked = prefs.oppoAutoStartChecked.value,
            recentsLockedChecked = prefs.oppoRecentsLockedChecked.value,
        )

        return PhoneStatus(
            androidVersion = Build.VERSION.RELEASE.orEmpty(),
            batteryPercent = batteryPercent,
            charging = charging,
            chargeType = chargeType,
            screenOn = screenOn,
            locked = locked,
            foregroundPackage = foregroundPackage,
            foregroundAppName = resolveAppName(foregroundPackage),
            storageFreeBytes = storageFree,
            storageTotalBytes = storageTotal,
            wifiConnected = wifiConnected,
            wifiSsid = wifiSsid,
            uptimeMs = SystemClock.elapsedRealtime(),
            oppo = oppo,
            accessibilityResponsive = accessibilityResponsive,
            lastProcessExitReason = lastExitInfo?.first,
            lastProcessExitAtMs = lastExitInfo?.second,
        )
    }

    private fun readLastExitReason(): Pair<String, Long>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            val am = context.getSystemService(ActivityManager::class.java) ?: return null
            val info = am.getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull() ?: return null
            val reason = when (info.reason) {
                ApplicationExitInfo.REASON_ANR -> "anr"
                ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "low_memory"
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive_resource"
                ApplicationExitInfo.REASON_USER_REQUESTED -> "user_requested"
                ApplicationExitInfo.REASON_USER_STOPPED -> "user_stopped"
                ApplicationExitInfo.REASON_SIGNALED -> "signaled"
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "init_failure"
                ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission_change"
                ApplicationExitInfo.REASON_EXIT_SELF -> "exit_self"
                else -> "other"
            }
            reason to info.timestamp
        }.getOrNull()
    }

    private fun readWifi(): Pair<Boolean?, String?> {
        val cm = runCatching { context.getSystemService(ConnectivityManager::class.java) }.getOrNull()
            ?: return null to null
        val network = runCatching { cm.activeNetwork }.getOrNull() ?: return false to null
        val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull() ?: return false to null
        val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        if (!isWifi) return false to null
        val allowed = prefs.wifiSsidEnabled.value &&
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!allowed) return true to null
        val ssid = runCatching {
            val fromCaps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                (caps.transportInfo as? WifiInfo)?.ssid
            } else {
                null
            }
            @Suppress("DEPRECATION")
            val raw = fromCaps ?: context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo?.ssid
            cleanSsid(raw)
        }.getOrNull()
        return true to ssid
    }

    private fun cleanSsid(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim().removePrefix("\"").removeSuffix("\"")
        if (trimmed.isEmpty() || trimmed.equals("<unknown ssid>", ignoreCase = true)) return null
        return trimmed
    }

    private fun resolveAppName(packageName: String?): String? {
        if (packageName.isNullOrBlank()) return null
        return runCatching {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}
