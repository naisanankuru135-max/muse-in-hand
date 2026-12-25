package gg.neighbor.musedive

import gg.neighbor.musedive.core.DeviceColor
import gg.neighbor.musedive.core.command.SecurityLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class AppPrefsTest {
    @Test fun setupCanResumeAndFinish() {
        val app = RuntimeEnvironment.getApplication()
        AppPrefs(app).setupStep = "PAIRING"
        assertEquals("PAIRING", AppPrefs(app).setupStep)
        AppPrefs(app).setupStep = null
        assertEquals(null, AppPrefs(app).setupStep)
    }

    @Test fun phase2DefaultsAreSafeAndPersist() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = AppPrefs(app)
        assertFalse(prefs.policy.value.wakeScreenEnabled)
        assertFalse(prefs.policy.value.readOnly)
        assertFalse(prefs.wifiSsidEnabled.value)
        assertEquals(30, prefs.auditRetentionDays.value)
        assertFalse(prefs.oppoAutoStartChecked.value)
        assertFalse(prefs.oppoRecentsLockedChecked.value)
        assertTrue(prefs.policy.value.approval.confirmDangerWords)
        assertFalse(prefs.policy.value.approval.confirmEnterType)
        assertFalse(prefs.policy.value.approval.confirmProtectedApps)

        prefs.setDeviceName("Pixel用")
        prefs.setDeviceColor(DeviceColor.TEAL)
        prefs.setReadOnly(true)
        prefs.setWakeScreenEnabled(true)
        prefs.setSecurityLevel(SecurityLevel.MAIN)
        prefs.setWifiSsidEnabled(true)
        prefs.setAuditRetentionDays(14)
        prefs.setOppoAutoStartChecked(true)
        prefs.setOppoRecentsLockedChecked(true)

        val reloaded = AppPrefs(app)
        assertEquals("Pixel用", reloaded.deviceProfile.value.displayName)
        assertEquals(DeviceColor.TEAL, reloaded.deviceProfile.value.color)
        assertTrue(reloaded.policy.value.readOnly)
        assertTrue(reloaded.policy.value.wakeScreenEnabled)
        assertEquals(SecurityLevel.MAIN, reloaded.policy.value.securityLevel)
        assertTrue(reloaded.wifiSsidEnabled.value)
        assertEquals(14, reloaded.auditRetentionDays.value)
        assertTrue(reloaded.oppoAutoStartChecked.value)
        assertTrue(reloaded.oppoRecentsLockedChecked.value)
    }

    @Test fun migratesSchema0ApprovalDefaultsToNarrowedPolicy() {
        val app = RuntimeEnvironment.getApplication()
        val raw = app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
        raw.edit()
            .clear()
            .putBoolean("approval_confirm_enter", true)
            .putBoolean("approval_confirm_protected", true)
            .putStringSet("approval_danger_words", setOf("送信", "send", "購入"))
            .commit()

        val migrated = AppPrefs(app)
        assertTrue(migrated.policy.value.approval.confirmDangerWords)
        assertFalse(migrated.policy.value.approval.confirmEnterType)
        assertFalse(migrated.policy.value.approval.confirmProtectedApps)
        assertFalse(migrated.policy.value.approval.dangerWords.contains("送信"))
        assertTrue(migrated.policy.value.approval.dangerWords.contains("購入"))
        assertEquals(1, raw.getInt("prefs_schema_version", 0))
    }

    @Test fun jollySizeAndLivelinessClampAndPersist() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = AppPrefs(app)
        assertEquals(AppPrefs.DEFAULT_JOLLY_SIZE_DP, prefs.jollySizeDp.value)
        assertEquals(gg.neighbor.musedive.core.avatar.JollyLiveliness.NORMAL, prefs.jollyLiveliness.value)

        prefs.setJollySizeDp(200)
        prefs.setJollyLiveliness(gg.neighbor.musedive.core.avatar.JollyLiveliness.LIVELY)
        assertEquals(AppPrefs.MAX_JOLLY_SIZE_DP, prefs.jollySizeDp.value)

        prefs.setJollySizeDp(20)
        assertEquals(AppPrefs.MIN_JOLLY_SIZE_DP, prefs.jollySizeDp.value)

        prefs.setJollySizeDp(104)
        val reloaded = AppPrefs(app)
        assertEquals(104, reloaded.jollySizeDp.value)
        assertEquals(gg.neighbor.musedive.core.avatar.JollyLiveliness.LIVELY, reloaded.jollyLiveliness.value)

        assertEquals(gg.neighbor.musedive.core.avatar.JollyWeather.UNKNOWN, reloaded.jollyWeather.value)
        assertFalse(reloaded.weatherAutoFetch.value)
        reloaded.setJollyWeather(gg.neighbor.musedive.core.avatar.JollyWeather.RAIN)
        reloaded.setWeatherAutoFetch(true)
        val reloaded2 = AppPrefs(app)
        assertEquals(gg.neighbor.musedive.core.avatar.JollyWeather.RAIN, reloaded2.jollyWeather.value)
        assertTrue(reloaded2.weatherAutoFetch.value)
    }
}
