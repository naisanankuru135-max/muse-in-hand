// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.ui.home

import gg.neighbor.musedive.AppStatus.Link
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeModelTest {
    private val ready = HomeInputs(
        essentials = true,
        stepsLeft = 0,
        link = Link.Ready,
        paused = false,
        running = true,
        working = false,
        readOnly = false,
        blockedCount = 3,
        accessibility = true,
    )

    @Test fun readyShowsOkAndPause() {
        val m = HomeModel.of(ready)
        assertEquals(HomeStatus.READY, m.status)
        assertEquals(HomeTone.OK, m.tone)
        assertEquals(Primary.PAUSE, m.primary)
        assertNull(m.stepsLeft)
    }

    @Test fun readOnlyShowsWarnStatus() {
        val m = HomeModel.of(ready.copy(readOnly = true))
        assertEquals(HomeStatus.READ_ONLY, m.status)
        assertEquals(HomeTone.WARN, m.tone)
        assertEquals(Primary.PAUSE, m.primary)
    }

    @Test fun accessibilityOffTakesPriority() {
        val m = HomeModel.of(ready.copy(accessibility = false))
        assertEquals(HomeStatus.ACCESSIBILITY_OFF, m.status)
        assertEquals(HomeTone.ERROR, m.tone)
        assertEquals(Primary.SETUP, m.primary)
    }

    @Test fun pausedWinsOverWorking() {
        val m = HomeModel.of(ready.copy(paused = true, working = true))
        assertEquals(HomeStatus.PAUSED, m.status)
        assertEquals(Primary.RESUME, m.primary)
    }

    @Test fun workingOffersEmergencyStop() {
        val m = HomeModel.of(ready.copy(working = true))
        assertEquals(HomeStatus.WORKING, m.status)
        assertEquals(Primary.STOP, m.primary)
    }

    @Test fun disconnectedAndRetryingShowError() {
        assertEquals(HomeStatus.DISCONNECTED, HomeModel.of(ready.copy(running = false, link = Link.Off)).status)
        val retrying = HomeModel.of(ready.copy(link = Link.Retrying("timeout")))
        assertEquals(HomeStatus.DISCONNECTED, retrying.status)
        assertEquals("timeout", retrying.rawProblem)
    }

    @Test fun pairAgainAndSetupRequired() {
        assertEquals(Primary.PAIR, HomeModel.of(ready.copy(link = Link.PairAgain)).primary)
        assertEquals(Primary.SETUP, HomeModel.of(ready.copy(essentials = false)).primary)
    }
}
