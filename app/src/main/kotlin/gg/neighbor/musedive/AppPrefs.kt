// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive

import android.content.Context
import android.os.Build
import gg.neighbor.musedive.core.DeviceColor
import gg.neighbor.musedive.core.DeviceProfile
import gg.neighbor.musedive.core.command.ApprovalSettings
import gg.neighbor.musedive.core.command.AuditRetention
import gg.neighbor.musedive.core.command.OwnerPolicy
import gg.neighbor.musedive.core.command.SafetyPresets
import gg.neighbor.musedive.core.command.SecurityLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The owner's choices. Nothing secret lives here (pairing tokens are in [gg.neighbor.musedive.link.PairingStore]). */
class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var setupStep: String?
        get() = prefs.getString("setup_step", null)
        set(value) = prefs.edit().putString("setup_step", value).apply()

    private val defaultModel: String = Build.MODEL.orEmpty().ifBlank { "Android" }
    private val defaultIsOppo: Boolean = isOppoFamilyManufacturer(Build.MANUFACTURER)
    private val defaultName: String = when {
        defaultIsOppo -> "OPPO用"
        defaultModel.contains("Pixel", ignoreCase = true) -> "Pixel用"
        else -> defaultModel
    }
    private val defaultColor: DeviceColor = if (defaultIsOppo) DeviceColor.PURPLE else DeviceColor.BLUE

    private val _deviceProfile = MutableStateFlow(
        DeviceProfile(
            displayName = prefs.getString(DEVICE_NAME, null)?.takeIf { it.isNotBlank() } ?: defaultName,
            modelName = defaultModel,
            color = DeviceColor.fromWire(prefs.getString(DEVICE_COLOR, defaultColor.wire)),
            icon = prefs.getString(DEVICE_ICON, null)?.takeIf { it.isNotBlank() } ?: "phone",
        ),
    )
    val deviceProfile: StateFlow<DeviceProfile> = _deviceProfile.asStateFlow()

    fun setDeviceName(name: String) {
        val trimmed = name.trim().ifEmpty { defaultName }
        prefs.edit().putString(DEVICE_NAME, trimmed).apply()
        _deviceProfile.value = _deviceProfile.value.copy(displayName = trimmed)
    }

    fun setDeviceColor(color: DeviceColor) {
        prefs.edit().putString(DEVICE_COLOR, color.wire).apply()
        _deviceProfile.value = _deviceProfile.value.copy(color = color)
    }

    fun setDeviceIcon(icon: String) {
        val clean = icon.trim().ifEmpty { "phone" }
        prefs.edit().putString(DEVICE_ICON, clean).apply()
        _deviceProfile.value = _deviceProfile.value.copy(icon = clean)
    }

    private val resident = MutableStateFlow(prefs.getBoolean("resident", true))
    val showAvatar = resident.asStateFlow()

    fun setAvatar(value: Boolean) {
        prefs.edit().putBoolean("resident", value).apply()
        resident.value = value
    }

    private val _use3dJolly = MutableStateFlow(prefs.getBoolean(USE_3D_JOLLY, true))
    val use3dJolly: StateFlow<Boolean> = _use3dJolly.asStateFlow()

    fun setUse3dJolly(enabled: Boolean) {
        prefs.edit().putBoolean(USE_3D_JOLLY, enabled).apply()
        _use3dJolly.value = enabled
    }

    private val _jollyOutfit = MutableStateFlow(
        gg.neighbor.musedive.core.avatar.JollyOutfit.entries.firstOrNull {
            it.wire == prefs.getString(JOLLY_OUTFIT, gg.neighbor.musedive.core.avatar.JollyOutfit.AUTO.wire)
        } ?: gg.neighbor.musedive.core.avatar.JollyOutfit.AUTO,
    )
    val jollyOutfit: StateFlow<gg.neighbor.musedive.core.avatar.JollyOutfit> = _jollyOutfit.asStateFlow()

    fun setJollyOutfit(outfit: gg.neighbor.musedive.core.avatar.JollyOutfit) {
        prefs.edit().putString(JOLLY_OUTFIT, outfit.wire).apply()
        _jollyOutfit.value = outfit
    }

    private val _jollySizeDp = MutableStateFlow(
        prefs.getInt(JOLLY_SIZE_DP, DEFAULT_JOLLY_SIZE_DP).coerceIn(MIN_JOLLY_SIZE_DP, MAX_JOLLY_SIZE_DP),
    )
    val jollySizeDp: StateFlow<Int> = _jollySizeDp.asStateFlow()

    fun setJollySizeDp(sizeDp: Int) {
        val clamped = sizeDp.coerceIn(MIN_JOLLY_SIZE_DP, MAX_JOLLY_SIZE_DP)
        prefs.edit().putInt(JOLLY_SIZE_DP, clamped).apply()
        _jollySizeDp.value = clamped
    }

    private val _jollyLiveliness = MutableStateFlow(
        gg.neighbor.musedive.core.avatar.JollyLiveliness.fromWire(prefs.getString(JOLLY_LIVELINESS, null)),
    )
    val jollyLiveliness: StateFlow<gg.neighbor.musedive.core.avatar.JollyLiveliness> = _jollyLiveliness.asStateFlow()

    fun setJollyLiveliness(level: gg.neighbor.musedive.core.avatar.JollyLiveliness) {
        prefs.edit().putString(JOLLY_LIVELINESS, level.wire).apply()
        _jollyLiveliness.value = level
    }

    private val _jollyWeather = MutableStateFlow(
        gg.neighbor.musedive.core.avatar.JollyWeather.fromWire(prefs.getString(JOLLY_WEATHER, null)),
    )
    val jollyWeather: StateFlow<gg.neighbor.musedive.core.avatar.JollyWeather> = _jollyWeather.asStateFlow()

    fun setJollyWeather(weather: gg.neighbor.musedive.core.avatar.JollyWeather) {
        prefs.edit().putString(JOLLY_WEATHER, weather.wire).apply()
        _jollyWeather.value = weather
    }

    private val _weatherAutoFetch = MutableStateFlow(prefs.getBoolean(JOLLY_WEATHER_AUTO_FETCH, false))
    val weatherAutoFetch: StateFlow<Boolean> = _weatherAutoFetch.asStateFlow()

    fun setWeatherAutoFetch(enabled: Boolean) {
        prefs.edit().putBoolean(JOLLY_WEATHER_AUTO_FETCH, enabled).apply()
        _weatherAutoFetch.value = enabled
    }

    private val _notificationAllowPackages = MutableStateFlow(
        prefs.getStringSet(NOTIFY_ALLOW_PACKAGES, emptySet()).orEmpty().toSet(),
    )
    val notificationAllowPackages: StateFlow<Set<String>> = _notificationAllowPackages.asStateFlow()

    fun setNotificationAllowPackages(packages: Set<String>) {
        prefs.edit().putStringSet(NOTIFY_ALLOW_PACKAGES, packages).apply()
        _notificationAllowPackages.value = packages
    }

    init {
        migrateIfNeeded()
    }

    private fun migrateIfNeeded() {
        val currentVersion = prefs.getInt(PREFS_SCHEMA_VERSION_KEY, 0)
        if (currentVersion < PREFS_SCHEMA_VERSION) {
            prefs.edit()
                .putBoolean(APPROVAL_CONFIRM_ENTER, false)
                .putBoolean(APPROVAL_CONFIRM_PROTECTED, false)
                .putStringSet(APPROVAL_DANGER_WORDS, ApprovalSettings.DEFAULT_DANGER_WORDS)
                .putInt(PREFS_SCHEMA_VERSION_KEY, PREFS_SCHEMA_VERSION)
                .apply()
        }
    }

    private val _policy = MutableStateFlow(readPolicy())
    val policy: StateFlow<OwnerPolicy> = _policy.asStateFlow()

    private fun readPolicy(): OwnerPolicy {
        val forceStop = prefs.getStringSet(FORCE_STOP, null)?.toSet() ?: SafetyPresets.defaultForceStopPackages
        val protectedApps = prefs.getStringSet(APPROVAL_PROTECTED_APPS, null)?.toSet()
            ?: ApprovalSettings.DEFAULT_PROTECTED_PACKAGES
        val dangerWords = prefs.getStringSet(APPROVAL_DANGER_WORDS, null)?.toSet()
            ?: ApprovalSettings.DEFAULT_DANGER_WORDS
        val approval = ApprovalSettings(
            confirmDangerWords = prefs.getBoolean(APPROVAL_CONFIRM_DANGER, true),
            confirmEnterType = prefs.getBoolean(APPROVAL_CONFIRM_ENTER, false),
            confirmProtectedApps = prefs.getBoolean(APPROVAL_CONFIRM_PROTECTED, false),
            protectedPackages = protectedApps,
            dangerWords = dangerWords,
            timeoutMs = prefs.getLong(APPROVAL_TIMEOUT_MS, ApprovalSettings.DEFAULT_TIMEOUT_MS),
        )
        return OwnerPolicy(
            paused = prefs.getBoolean(PAUSED, false),
            blockedPackages = prefs.getStringSet(BLOCKED, emptySet()).orEmpty().toSet(),
            forceStopPackages = forceStop,
            readOnly = prefs.getBoolean(READ_ONLY, false),
            wakeScreenEnabled = prefs.getBoolean(WAKE_SCREEN, false),
            securityLevel = SecurityLevel.fromWire(prefs.getString(SECURITY_LEVEL, SecurityLevel.BACKUP.wire)),
            approval = approval,
        )
    }

    private val _agreed = MutableStateFlow(prefs.getBoolean(AGREED, false))
    /** The prominent disclosure was accepted; no accessibility step comes before it. */
    val agreed: StateFlow<Boolean> = _agreed.asStateFlow()

    /** The owner pressed Start and has not quit: the link comes back after a reboot. */
    var shouldRun: Boolean
        get() = prefs.getBoolean(SHOULD_RUN, false)
        set(value) = prefs.edit().putBoolean(SHOULD_RUN, value).apply()

    private val _wifiSsidEnabled = MutableStateFlow(prefs.getBoolean(WIFI_SSID_ENABLED, false))
    val wifiSsidEnabled: StateFlow<Boolean> = _wifiSsidEnabled.asStateFlow()

    fun setWifiSsidEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(WIFI_SSID_ENABLED, enabled).apply()
        _wifiSsidEnabled.value = enabled
    }

    private val _auditRetentionDays = MutableStateFlow(
        prefs.getInt(AUDIT_RETENTION_DAYS, AuditRetention.DEFAULT_DAYS).coerceIn(1, 365),
    )
    val auditRetentionDays: StateFlow<Int> = _auditRetentionDays.asStateFlow()

    fun setAuditRetentionDays(days: Int) {
        val clamped = days.coerceIn(1, 365)
        prefs.edit().putInt(AUDIT_RETENTION_DAYS, clamped).apply()
        _auditRetentionDays.value = clamped
    }

    private val _oppoAutoStartChecked = MutableStateFlow(prefs.getBoolean(OPPO_AUTO_START, false))
    val oppoAutoStartChecked: StateFlow<Boolean> = _oppoAutoStartChecked.asStateFlow()

    fun setOppoAutoStartChecked(checked: Boolean) {
        prefs.edit().putBoolean(OPPO_AUTO_START, checked).apply()
        _oppoAutoStartChecked.value = checked
    }

    private val _oppoRecentsLockedChecked = MutableStateFlow(prefs.getBoolean(OPPO_RECENTS_LOCKED, false))
    val oppoRecentsLockedChecked: StateFlow<Boolean> = _oppoRecentsLockedChecked.asStateFlow()

    fun setOppoRecentsLockedChecked(checked: Boolean) {
        prefs.edit().putBoolean(OPPO_RECENTS_LOCKED, checked).apply()
        _oppoRecentsLockedChecked.value = checked
    }

    fun setPaused(paused: Boolean) {
        prefs.edit().putBoolean(PAUSED, paused).apply()
        _policy.value = _policy.value.copy(paused = paused)
    }

    fun setBlocked(packages: Set<String>) {
        prefs.edit().putStringSet(BLOCKED, packages).apply()
        _policy.value = _policy.value.copy(blockedPackages = packages)
    }

    fun setForceStopPackages(packages: Set<String>) {
        prefs.edit().putStringSet(FORCE_STOP, packages).apply()
        _policy.value = _policy.value.copy(forceStopPackages = packages)
    }

    fun setReadOnly(readOnly: Boolean) {
        prefs.edit().putBoolean(READ_ONLY, readOnly).apply()
        _policy.value = _policy.value.copy(readOnly = readOnly)
    }

    fun setWakeScreenEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(WAKE_SCREEN, enabled).apply()
        _policy.value = _policy.value.copy(wakeScreenEnabled = enabled)
    }

    fun setSecurityLevel(level: SecurityLevel) {
        prefs.edit().putString(SECURITY_LEVEL, level.wire).apply()
        _policy.value = _policy.value.copy(securityLevel = level)
    }

    fun setApprovalSettings(settings: ApprovalSettings) {
        prefs.edit()
            .putBoolean(APPROVAL_CONFIRM_DANGER, settings.confirmDangerWords)
            .putBoolean(APPROVAL_CONFIRM_ENTER, settings.confirmEnterType)
            .putBoolean(APPROVAL_CONFIRM_PROTECTED, settings.confirmProtectedApps)
            .putStringSet(APPROVAL_PROTECTED_APPS, settings.protectedPackages)
            .putStringSet(APPROVAL_DANGER_WORDS, settings.dangerWords)
            .putLong(APPROVAL_TIMEOUT_MS, settings.timeoutMs)
            .apply()
        _policy.value = _policy.value.copy(approval = settings)
    }

    fun setAgreed(agreed: Boolean) {
        prefs.edit().putBoolean(AGREED, agreed).apply()
        _agreed.value = agreed
    }

    companion object {
        fun isOppoFamilyManufacturer(manufacturer: String?): Boolean {
            val m = manufacturer?.lowercase().orEmpty()
            return m == "oppo" || m == "oneplus" || m == "realme"
        }

        private const val DEVICE_NAME = "device_name"
        private const val DEVICE_COLOR = "device_color"
        private const val DEVICE_ICON = "device_icon"
        private const val PAUSED = "paused"
        private const val BLOCKED = "blocked_packages"
        private const val FORCE_STOP = "force_stop_packages"
        private const val READ_ONLY = "read_only"
        private const val WAKE_SCREEN = "wake_screen_enabled"
        private const val SECURITY_LEVEL = "security_level"
        private const val APPROVAL_CONFIRM_DANGER = "approval_confirm_danger"
        private const val APPROVAL_CONFIRM_ENTER = "approval_confirm_enter"
        private const val APPROVAL_CONFIRM_PROTECTED = "approval_confirm_protected"
        private const val APPROVAL_PROTECTED_APPS = "approval_protected_packages"
        private const val APPROVAL_DANGER_WORDS = "approval_danger_words"
        private const val APPROVAL_TIMEOUT_MS = "approval_timeout_ms"
        private const val WIFI_SSID_ENABLED = "wifi_ssid_enabled"
        private const val AUDIT_RETENTION_DAYS = "audit_retention_days"
        private const val OPPO_AUTO_START = "oppo_auto_start_checked"
        private const val OPPO_RECENTS_LOCKED = "oppo_recents_locked_checked"
        private const val AGREED = "disclosure_agreed"
        private const val SHOULD_RUN = "should_run"
        private const val PREFS_SCHEMA_VERSION_KEY = "prefs_schema_version"
        private const val PREFS_SCHEMA_VERSION = 1
        private const val USE_3D_JOLLY = "use_3d_jolly"
        private const val JOLLY_OUTFIT = "jolly_outfit"
        private const val JOLLY_SIZE_DP = "jolly_size_dp"
        private const val JOLLY_LIVELINESS = "jolly_liveliness"
        private const val JOLLY_WEATHER = "jolly_weather"
        private const val JOLLY_WEATHER_AUTO_FETCH = "jolly_weather_auto_fetch"
        const val MIN_JOLLY_SIZE_DP = 64
        const val MAX_JOLLY_SIZE_DP = 120
        const val DEFAULT_JOLLY_SIZE_DP = 92
        private const val NOTIFY_ALLOW_PACKAGES = "notification_allow_packages"
    }
}
