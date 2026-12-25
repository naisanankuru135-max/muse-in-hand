// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core

import gg.neighbor.musedive.core.avatar.JollyBehavior
import gg.neighbor.musedive.core.avatar.JollyLiveliness
import gg.neighbor.musedive.core.avatar.JollyOutfit
import gg.neighbor.musedive.core.avatar.JollyPhysics
import gg.neighbor.musedive.core.avatar.JollyState
import gg.neighbor.musedive.core.avatar.JollyWeather
import gg.neighbor.musedive.core.avatar.Platform
import gg.neighbor.musedive.core.command.NotificationDigest
import gg.neighbor.musedive.core.command.NotificationItem
import gg.neighbor.musedive.core.command.Point
import gg.neighbor.musedive.core.command.SwipeGeometry
import gg.neighbor.musedive.core.plan.PilotPlan
import gg.neighbor.musedive.core.plan.PlanText
import kotlin.math.abs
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
        repeat(24) {
            physics.step(0.04f, working = false, hasError = false, peeking = false, JollyOutfit.NIGHTCAP, 23, 12)
        }
        val after = physics.step(0.04f, working = false, hasError = false, peeking = false, JollyOutfit.NIGHTCAP, 23, 12)
        assertEquals(JollyOutfit.NIGHTCAP, after.wornOutfit)
    }

    @Test
    fun resolveClipKeyNeverDropsOutfitAcrossAllStates() {
        val clips = setOf(
            "idle", "walk", "roll", "lounge", "jump_up", "fall", "land", "happy", "cool",
            "cool_walk", "cool_happy", "thinking", "sleep", "nightcap", "nightcap_walk",
            "nightcap_happy", "nightcap_sleep", "error", "drag", "beanie", "beanie_walk",
            "beanie_happy", "raincoat", "raincoat_walk", "raincoat_happy", "twirl", "wave",
            "dance", "sit", "trip", "yawn", "shy_happy",
        )
        val wornOutfits = listOf(JollyOutfit.BEANIE, JollyOutfit.RAINCOAT, JollyOutfit.NIGHTCAP, JollyOutfit.SUNGLASSES)
        for (outfit in wornOutfits) {
            for (state in JollyState.entries) {
                val chosen = JollyBehavior.resolveClipKey(state, outfit, clips)
                assertTrue(
                    chosen.startsWith(outfit.wire),
                    "Outfit ${outfit.wire} dropped in state $state -> $chosen",
                )
            }
        }
        assertEquals("nightcap_sleep", JollyBehavior.resolveClipKey(JollyState.SLEEP, JollyOutfit.NIGHTCAP, clips))
        assertEquals("nightcap_walk", JollyBehavior.resolveClipKey(JollyState.WALK, JollyOutfit.NIGHTCAP, clips))
    }

    @Test
    fun startupOutfitRestoresImmediatelyWithoutBareFlash() {
        val physics = JollyPhysics(spriteSize = 180f, rng = Random(7))
        physics.configure(1080f, 2400f, 140f)
        val first = physics.step(0.03f, working = false, hasError = false, peeking = false, JollyOutfit.BEANIE, 14, 12)
        assertEquals(JollyOutfit.BEANIE, first.wornOutfit)
        assertTrue(first.state != JollyState.DRESS_UP)
    }

    @Test
    fun autoOutfitReachesEveryOutfitInWinterAndLateNight() {
        val winterDay = (0 until 1200).map { JollyBehavior.pickAutoOutfit(14, 12, Random(it)) }.toSet()
        assertTrue(JollyOutfit.SUNGLASSES in winterDay, "SUNGLASSES must be reachable in winter")
        assertTrue(JollyOutfit.BEANIE in winterDay)
        assertTrue(JollyOutfit.RAINCOAT in winterDay)
        assertTrue(JollyOutfit.NIGHTCAP in winterDay)
        assertTrue(JollyOutfit.NONE in winterDay)

        val winterNight = (0 until 1200).map { JollyBehavior.pickAutoOutfit(2, 1, Random(it + 5000)) }.toSet()
        assertTrue(JollyOutfit.BEANIE in winterNight, "BEANIE must be reachable on winter late nights")
        assertTrue(JollyOutfit.SUNGLASSES in winterNight, "SUNGLASSES must be reachable on winter late nights")
        assertTrue(JollyOutfit.NIGHTCAP in winterNight)
    }

    @Test
    fun sleepDoesNotCrushWalkRatioAfterLongIdle() {
        val rng = Random(123)
        var walkCount = 0
        var sleepCount = 0
        val trials = 2000
        repeat(trials) {
            val (st, _) = JollyBehavior.pickNextAction(14, idleSeconds = 900f, rng = rng, liveliness = JollyLiveliness.NORMAL)
            if (st == JollyState.WALK) walkCount++
            if (st == JollyState.SLEEP) sleepCount++
        }
        assertTrue(walkCount > trials * 0.30, "WALK should stay >30% after 10m idle, got $walkCount/$trials")
        assertTrue(sleepCount < trials * 0.14, "SLEEP should stay <14% after 10m idle, got $sleepCount/$trials")
    }

    @Test
    fun skyStrollMovesDiagonallyAndPetShowsHeart() {
        val physics = JollyPhysics(spriteSize = 180f, rng = Random(9))
        physics.configure(1080f, 2400f, 140f)
        physics.placeAt(500f, 1100f)
        val startX = physics.x
        val startY = physics.y
        var sawDiagonal = false
        repeat(320) {
            val f = physics.step(0.04f, false, false, false, JollyOutfit.AUTO, 14, 6, JollyLiveliness.LIVELY)
            if (f.state == JollyState.WALK && abs(f.x - startX) > 20f && abs(f.y - startY) > 15f) {
                sawDiagonal = true
            }
        }
        assertTrue(sawDiagonal, "Expected 2D diagonal walking across open sky")

        physics.triggerPet()
        val pet = physics.step(0.04f, false, false, false, JollyOutfit.AUTO, 14, 6)
        assertEquals(JollyState.SHY_HAPPY, pet.state)
        assertTrue(pet.showHeart)
    }

    @Test
    fun narrowIconPerchNeverAbortsWalkInOneFrame() {
        val physics = JollyPhysics(spriteSize = 180f, rng = Random(17))
        physics.configure(1080f, 2400f, 140f)
        val narrow = Platform(400f, 1000f, 560f, 1180f) // width = 160 < spriteSize (180)
        physics.setPlatforms(listOf(narrow), homeScreen = true)
        physics.placeAt(400f, 820f)
        physics.endDrag()
        var sawWalk = false
        repeat(60) {
            val f = physics.step(0.04f, false, false, false, JollyOutfit.AUTO, 14, 6)
            if (f.state == JollyState.WALK) sawWalk = true
        }
        assertTrue(!sawWalk, "Narrow icon (< spriteSize) should play emote or hop, not 1-frame WALK")
    }

    @Test
    fun weatherAdaptsAutoOutfitAndSeasonalOverlayFlagsCorrectly() {
        assertEquals(JollyWeather.CLEAR, JollyWeather.fromWmoCode(0))
        assertEquals(JollyWeather.RAIN, JollyWeather.fromWmoCode(61))
        assertEquals(JollyWeather.SNOW, JollyWeather.fromWmoCode(73))

        val rainPicks = (0 until 600).map { JollyBehavior.pickAutoOutfit(14, 6, Random(it), JollyWeather.RAIN) }
        assertTrue(rainPicks.count { it == JollyOutfit.RAINCOAT } > 250, "RAIN should strongly favor RAINCOAT")

        val snowPicks = (0 until 600).map { JollyBehavior.pickAutoOutfit(14, 1, Random(it + 2000), JollyWeather.SNOW) }
        assertTrue(snowPicks.count { it == JollyOutfit.SCARF || it == JollyOutfit.BEANIE } > 280, "SNOW should strongly favor SCARF/BEANIE")

        val baseClips = setOf("idle", "walk", "beanie", "raincoat", "nightcap", "cool")
        assertTrue(JollyBehavior.needsAccessoryOverlay(JollyOutfit.SCARF, baseClips))
        assertTrue(JollyBehavior.needsAccessoryOverlay(JollyOutfit.RIBBON, baseClips))
        assertTrue(!JollyBehavior.needsAccessoryOverlay(JollyOutfit.SCARF, baseClips + "scarf"))
        assertTrue(!JollyBehavior.needsAccessoryOverlay(JollyOutfit.BEANIE, baseClips))

        val physics = JollyPhysics(spriteSize = 180f, rng = Random(5))
        physics.configure(1080f, 2400f, 140f)
        physics.triggerNotifyReaction()
        val f = physics.step(0.04f, false, false, false, JollyOutfit.AUTO, 14, 6)
        assertTrue(f.showNotify, "Expected F-03 notify reaction badge")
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
