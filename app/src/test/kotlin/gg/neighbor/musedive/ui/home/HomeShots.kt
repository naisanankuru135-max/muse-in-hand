package gg.neighbor.musedive.ui.home

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import gg.neighbor.musedive.AppStatus.Link
import gg.neighbor.musedive.ui.HomePanel
import gg.neighbor.musedive.ui.Shots
import gg.neighbor.musedive.ui.shoot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = Shots.PHONE)
class HomeShots {
    @get:Rule val compose = createComposeRule()
    private val ready = HomeInputs(true, 0, Link.Ready, false, true, false)

    @Test fun ready() {
        var paused = 0
        var hidden = false
        var stopped = false
        compose.shoot("home") {
            HomePanel(HomeModel.of(ready), null, {}, {}, { paused++ }, toggle = { hidden = true }, quit = { stopped = true })
        }
        compose.onNodeWithText("Pause").performClick()
        assertEquals(1, paused)
        compose.onNodeWithText("Put the avatar away").performClick()
        assertEquals(true, hidden)
        compose.onNodeWithText("Stop").performClick()
        assertEquals(true, stopped)
    }

    @Test @Config(qualifiers = "+ja-night")
    fun paused() = compose.shoot("paused_ja") {
        HomePanel(HomeModel.of(ready.copy(paused = true)), null, {}, {}, {})
    }

    @Test @Config(qualifiers = "w320dp-h480dp-mdpi")
    fun compact() {
        compose.shoot("working_small") {
            HomePanel(HomeModel.of(ready.copy(working = true)), null, {}, {}, {})
        }
        compose.onNodeWithText("Stop").assertExists()
    }
}
