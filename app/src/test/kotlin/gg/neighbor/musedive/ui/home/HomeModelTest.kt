package gg.neighbor.musedive.ui.home

import gg.neighbor.musedive.AppStatus.Link
import gg.neighbor.musedive.R
import gg.neighbor.musedive.avatar.MuseLook
import gg.neighbor.musedive.avatar.MuseMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeModelTest {
    private val ready = HomeInputs(
        essentials = true,
        stepsLeft = 0,
        link = Link.Ready,
        paused = false,
        running = true,
        working = false,
    )

    @Test
    fun readyShowsIdleAvatarAndOffersPause() {
        val home = HomeModel.of(ready)
        assertEquals(MuseLook(MuseMode.IDLE), home.look)
        assertEquals(Primary.PAUSE, home.primary)
        assertEquals(R.string.home_phase_ready, home.phase)
        assertFalse(home.problem)
        assertNull(home.stepsLeft)
    }

    @Test
    fun unfinishedEssentialsLeadToSetupAndMuseSleeps() {
        val home = HomeModel.of(ready.copy(essentials = false, stepsLeft = 2, link = Link.NotPaired, running = false))
        assertEquals(Primary.SETUP, home.primary)
        assertEquals(MuseMode.OFF, home.look.mode)
        assertEquals(R.string.home_phase_setup, home.phase)
        assertNull("the main key already says so", home.stepsLeft)
    }

    @Test
    fun optionalStepsLeftShowAsAHint() {
        assertEquals(2, HomeModel.of(ready.copy(stepsLeft = 2)).stepsLeft)
    }

    @Test
    fun linkNotRunningOffersStart() {
        val home = HomeModel.of(ready.copy(running = false, link = Link.Off))
        assertEquals(Primary.START, home.primary)
        assertEquals(MuseMode.OFF, home.look.mode)
        assertEquals(R.string.home_phase_off, home.phase)
    }

    @Test
    fun connectingBootsAndRetryingSaysWhy() {
        assertEquals(MuseMode.BOOT, HomeModel.of(ready.copy(link = Link.Connecting)).look.mode)
        val retrying = HomeModel.of(ready.copy(link = Link.Retrying("timeout")))
        assertEquals(MuseMode.BOOT, retrying.look.mode)
        assertEquals("timeout", retrying.raw)
        assertEquals(Primary.PAUSE, retrying.primary)
    }

    @Test
    fun pairAgainIsAProblemWithItsOwnKey() {
        val home = HomeModel.of(ready.copy(link = Link.PairAgain))
        assertEquals(Primary.PAIR, home.primary)
        assertEquals(MuseMode.ERROR, home.look.mode)
        assertTrue(home.problem)
    }

    @Test
    fun pausedSleepsAndOffersResume() {
        val home = HomeModel.of(ready.copy(paused = true))
        assertEquals(Primary.RESUME, home.primary)
        assertEquals(MuseMode.OFF, home.look.mode)
        assertEquals(R.string.home_phase_paused, home.phase)
    }

    @Test
    fun workingGlowsWarmAndOffersStop() {
        val home = HomeModel.of(ready.copy(working = true))
        assertEquals(MuseLook(MuseMode.THINKING, working = true), home.look)
        assertEquals(Primary.STOP, home.primary)
        assertEquals(R.string.home_phase_working, home.phase)
    }

    @Test
    fun pauseWinsOverWork() {
        assertEquals(Primary.RESUME, HomeModel.of(ready.copy(paused = true, working = true)).primary)
    }

    @Test
    fun setupBeforeResumeWhenConsentMissing() {
        assertEquals(Primary.SETUP, HomeModel.of(ready.copy(essentials = false, paused = true)).primary)
    }
}
