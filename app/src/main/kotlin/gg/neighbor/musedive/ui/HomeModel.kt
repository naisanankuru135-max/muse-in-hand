package gg.neighbor.musedive.ui.home

import gg.neighbor.musedive.AppStatus.Link
import gg.neighbor.musedive.R
import gg.neighbor.musedive.avatar.MuseLook
import gg.neighbor.musedive.avatar.MuseMode
import gg.neighbor.musedive.cue.Notifications

data class HomeInputs(
    val essentials: Boolean,
    val stepsLeft: Int,
    val link: Link,
    val paused: Boolean,
    val running: Boolean,
    val working: Boolean,
)

enum class Primary(val label: Int) {
    PAUSE(R.string.action_pause),
    START(R.string.home_start),
    STOP(R.string.action_stop),
    RESUME(R.string.action_resume),
    SETUP(R.string.home_setup),
    PAIR(R.string.pair_title),
}

data class HomeModel(
    val look: MuseLook,
    val phase: Int,
    val primary: Primary,
    val stepsLeft: Int? = null,
    val raw: String? = null,
    val problem: Boolean = false,
) {
    companion object {
        fun of(input: HomeInputs): HomeModel = with(input) {
            val off = MuseLook(MuseMode.OFF)
            if (paused && essentials) return HomeModel(off, R.string.home_phase_paused, Primary.RESUME)
            if (running && working) {
                return HomeModel(MuseLook(MuseMode.THINKING, working = true), R.string.home_phase_working, Primary.STOP)
            }
            if (!essentials) return HomeModel(off, R.string.home_phase_setup, Primary.SETUP)
            if (link == Link.PairAgain || link == Link.NotPaired) {
                return HomeModel(MuseLook(MuseMode.ERROR), R.string.link_pair_again, Primary.PAIR, problem = true)
            }
            if (!running) return HomeModel(off, R.string.home_phase_off, Primary.START)
            val ready = link == Link.Ready
            HomeModel(
                MuseLook(if (ready) MuseMode.IDLE else MuseMode.BOOT),
                if (ready) R.string.home_phase_ready else Notifications.linkText(link),
                Primary.PAUSE,
                stepsLeft.takeIf { it > 0 },
                (link as? Link.Retrying)?.reason,
            )
        }
    }
}
