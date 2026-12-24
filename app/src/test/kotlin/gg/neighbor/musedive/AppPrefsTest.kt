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
}
