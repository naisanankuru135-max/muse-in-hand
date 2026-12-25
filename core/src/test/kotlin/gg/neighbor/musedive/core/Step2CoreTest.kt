// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core

import gg.neighbor.musedive.core.avatar.JollyOutfit
import gg.neighbor.musedive.core.avatar.JollyPhysics
import gg.neighbor.musedive.core.avatar.JollyState
import gg.neighbor.musedive.core.avatar.Platform
import gg.neighbor.musedive.core.command.NotificationDigest
import gg.neighbor.musedive.core.command.NotificationItem
import gg.neighbor.musedive.core.command.Point
import gg.neighbor.musedive.core.command.SwipeGeometry
import gg.neighbor.musedive.core.plan.PilotPlan
import gg.neighbor.musedive.core.plan.PlanText
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class Step2CoreTest {
    @Test
    fun jollyPhysicsJumpsAndSleepsAtNight() {
        val physics = JollyPhysics(spriteSize = 180f, rng = Random(42))
        physics.configure(1080f, 2400f, 140f)
        physics.setPlatforms(listOf(Platform(100f, 900f, 360f, 1100f), Platform(560f, 700f, 980f, 920f)), homeScreen = true)

        val working = physics.step(0.03f, working = true, hasError = false, peeking = false, JollyOutfit.AUTO, 14, 6)
        assertEquals(JollyState.THINKING, working.state)

        val spin = physics.step(0.03f, working = false, hasError = false, peeking = false, JollyOutfit.NIGHTCAP, 23, 12)
        assertEquals(JollyState.DRESS_UP, spin.state)
        assertTrue(spin.showDressBurst)

        // Advance past halfway point of dress-up twirl: outfit is now worn persistently!
        repeat(18) {
            physics.step(0.04f, working = false, hasError = false, peeking = false, JollyOutfit.NIGHTCAP, 23, 12)
        }
        val after = physics.step(0.04f, working = false, hasError = false, peeking = false, JollyOutfit.NIGHTCAP, 23, 12)
        assertEquals(JollyOutfit.NIGHTCAP, after.wornOutfit)
    }

    @Test
    fun notificationDigestFiltersAllowlistAndRedactsSecrets() {
        val items = listOf(
            NotificationItem("1", "com.example.chat", "Chat", "Hi", "Hello!", 200L, true),
            NotificationItem("2", "com.example.bank", "Bank", "OTP", "認証コードは 123456", 300L, true),
            NotificationItem("3", "com.example.blocked", "Blocked", "Secret", "Nope", 400L, false),
        )
        val filtered = NotificationDigest.filterAllowlisted(
            items = items,
            allowedPackages = setOf("com.example.chat", "com.example.bank"),
            blockedPackages = setOf("com.example.blocked"),
        )
        assertEquals(2, filtered.size)
        assertEquals("[redacted sensitive message]", filtered.first().text)
        assertEquals(false, filtered.first().canReply)
        assertEquals("Hello!", filtered.last().text)
    }

    @Test
    fun curveAndPinchGeometryStayInsideBounds() {
        val curve = SwipeGeometry.curvePoints(Point(50.0, 100.0), Point(200.0, 40.0), Point(350.0, 100.0), steps = 10)
        assertEquals(11, curve.size)
        assertEquals(50.0, curve.first().x)
        assertEquals(350.0, curve.last().x)
        assertTrue(curve[5].y < 100.0)

        val (s1, s2) = SwipeGeometry.pinchStrokes(Point(200.0, 400.0), scale = 2.0, width = 411.0, height = 914.0)
        assertTrue(s1.second.x < s1.first.x)
        assertTrue(s2.second.x > s2.first.x)
    }

    @Test
    fun advpilot2SupportsCoordsLongTapWaitForAndMoreThan16Steps() {
        val text = buildString {
            appendLine("ADVPILOT 2")
            appendLine("TAPXY 120, 340")
            appendLine("LONGTAP 200, 400, 800")
            appendLine("WAITFOR Ready | 準備完了")
            repeat(18) { appendLine("WAIT 0.5") }
            append("END")
        }
        val plan = PlanText.parse(text)
        assertEquals(2, plan.version)
        assertEquals(21, plan.steps.size)
        assertEquals(plan, PlanText.parse(PlanText.render(plan)))

        assertFailsWith<PlanText.ParseError> {
            PlanText.parse("ADVPILOT 1\nTAPXY 10, 20\nEND")
        }
    }
}
