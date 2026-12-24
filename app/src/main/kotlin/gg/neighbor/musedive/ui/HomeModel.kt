// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.ui.home

import gg.neighbor.musedive.AppStatus.Link

enum class HomeTone { OK, WARN, ERROR }

enum class HomeStatus(val headline: String, val tone: HomeTone) {
    READY("使えます", HomeTone.OK),
    PAUSED("一時停止中", HomeTone.WARN),
    READ_ONLY("読み取り専用", HomeTone.WARN),
    WORKING("Muse が操作中", HomeTone.WARN),
    ACCESSIBILITY_OFF("ユーザー補助がオフ", HomeTone.ERROR),
    DISCONNECTED("接続できていません", HomeTone.ERROR),
    CONNECTING("接続しています…", HomeTone.WARN),
    SETUP_REQUIRED("初期設定が必要です", HomeTone.WARN),
    PAIR_AGAIN("再ペアリングが必要です", HomeTone.ERROR),
}

data class HomeInputs(
    val essentials: Boolean,
    val stepsLeft: Int,
    val link: Link,
    val paused: Boolean,
    val running: Boolean,
    val working: Boolean,
    val readOnly: Boolean = false,
    val blockedCount: Int = 0,
    val accessibility: Boolean = true,
)

enum class Primary(val label: String) {
    PAUSE("一時停止"),
    RESUME("再開する"),
    STOP("今すぐ止める"),
    START("接続を始める"),
    SETUP("設定を進める"),
    PAIR("Bluetooth でペアリング"),
}

data class HomeModel(
    val status: HomeStatus,
    val primary: Primary,
    val stepsLeft: Int? = null,
    val rawProblem: String? = null,
) {
    val headline: String get() = status.headline
    val tone: HomeTone get() = status.tone

    companion object {
        fun of(input: HomeInputs): HomeModel = with(input) {
            if (!essentials && !accessibility && !paused) {
                return HomeModel(HomeStatus.SETUP_REQUIRED, Primary.SETUP)
            }
            if (!essentials) {
                return HomeModel(HomeStatus.SETUP_REQUIRED, Primary.SETUP)
            }
            if (!accessibility) {
                return HomeModel(HomeStatus.ACCESSIBILITY_OFF, Primary.SETUP)
            }
            if (paused) {
                return HomeModel(HomeStatus.PAUSED, Primary.RESUME)
            }
            if (running && working) {
                return HomeModel(HomeStatus.WORKING, Primary.STOP)
            }
            if (link == Link.PairAgain || link == Link.NotPaired) {
                return HomeModel(HomeStatus.PAIR_AGAIN, Primary.PAIR)
            }
            if (!running) {
                return HomeModel(HomeStatus.DISCONNECTED, Primary.START)
            }
            if (link != Link.Ready) {
                val raw = (link as? Link.Retrying)?.reason
                val st = if (link is Link.Retrying) HomeStatus.DISCONNECTED else HomeStatus.CONNECTING
                return HomeModel(st, Primary.PAUSE, stepsLeft.takeIf { it > 0 }, raw)
            }
            if (readOnly) {
                return HomeModel(HomeStatus.READ_ONLY, Primary.PAUSE, stepsLeft.takeIf { it > 0 })
            }
            HomeModel(HomeStatus.READY, Primary.PAUSE, stepsLeft.takeIf { it > 0 })
        }
    }
}
