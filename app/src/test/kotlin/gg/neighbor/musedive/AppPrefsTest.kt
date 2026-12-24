package gg.neighbor.musedive

import org.junit.Assert.assertEquals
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
}
