// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.command

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class FieldBugfixTest {
    private class DiagnosticPhone(clock: FakeClock) : PhoneActions by FakePhone(clock) {
        val fake = FakePhone(clock)
        var status = PhoneStatus(
            androidVersion = "15",
            batteryPercent = 57,
            charging = true,
            chargeType = "ac",
            screenOn = true,
            locked = false,
            foregroundPackage = "com.android.chrome",
            foregroundAppName = "Chrome",
        )
        var lastTapTarget: ScreenItem? = null
        var statusReads = 0
        var snapshotReads = 0
        var onSnapshot: (suspend () -> ScreenSnapshot?)? = null

        override fun readiness() = fake.readiness()
        override fun lastEventMs() = fake.lastEventMs()
        override fun displaySizeDp() = fake.displaySizeDp()
        override fun activePackage() = fake.activePackage()
        override fun visiblePackages() = fake.visiblePackages()
        override suspend fun snapshot(): ScreenSnapshot? {
            snapshotReads++
            return onSnapshot?.invoke() ?: fake.snapshot()
        }
        override suspend fun tap(x: Double, y: Double, kind: TapKind, target: ScreenItem?): String? {
            lastTapTarget = target
            return fake.tap(x, y, kind, target)
        }
        override suspend fun swipe(fromX: Double, fromY: Double, toX: Double, toY: Double, durationMs: Long) =
            fake.swipe(fromX, fromY, toX, toY, durationMs)
        override suspend fun global(action: GlobalAction) = fake.global(action)
        override suspend fun launcherApps() = fake.launcherApps()
        override suspend fun launch(app: LauncherApp) = fake.launch(app)
        override fun deviceStatus(): PhoneStatus {
            statusReads++
            return status
        }
    }

    @Test
    fun aliasHintSearchPrefersEditableAndExcludesPasswordsFromNearby() {
        val label = ScreenItem("検索", 10.0, 10.0, 100.0, 50.0, editable = false)
        val field = ScreenItem(
            text = "Web を検索",
            left = 10.0,
            top = 60.0,
            right = 300.0,
            bottom = 110.0,
            editable = true,
            hint = true,
            aliases = listOf("検索または URL を入力"),
        )
        val pw = ScreenItem(
            text = "[password field]",
            left = 10.0,
            top = 120.0,
            right = 300.0,
            bottom = 170.0,
            editable = true,
            password = true,
            aliases = listOf("秘密パスワード"),
        )
        val found = ScreenText.matches(listOf(label, field, pw), "URL を入力", preferEditable = true)
        assertEquals(listOf(field), found)

        val pref = ScreenText.matches(listOf(label, field), "検索", preferEditable = true)
        assertEquals(field, pref.first())

        val nearby = ScreenText.nearestCandidates(listOf(label, field, pw), "秘密")
        assertTrue(nearby.none { it.contains("password") || it.contains("秘密") })
    }

    @Test
    fun coordinateTapPrioritizesCompactClickableOrEditableAndUsesGestureForLargeContainers() = runTest {
        val clock = FakeClock()
        val phone = DiagnosticPhone(clock)
        val fullscreen = ScreenItem("root", 0.0, 0.0, 411.0, 914.0, clickable = true)
        val largeCard = ScreenItem("card", 10.0, 200.0, 390.0, 420.0, clickable = true)
        val compactBtn = ScreenItem("OK", 20.0, 460.0, 100.0, 508.0, clickable = true)
        val innerField = ScreenItem("検索", 20.0, 60.0, 380.0, 110.0, editable = true, hint = true)
        phone.fake.items = mutableListOf(fullscreen, largeCard, compactBtn, innerField)

        val dispatcher = PhoneDispatcher(phone, clock, approvalHandler = { ApprovalOutcome.APPROVED })

        val fieldRes = dispatcher.handle("phone.tap", buildJsonObject {
            put("x", JsonPrimitive(100))
            put("y", JsonPrimitive(80))
        })
        assertEquals(true, fieldRes["ok"]!!.jsonPrimitive.boolean)
        assertEquals(innerField, phone.lastTapTarget)
        assertEquals(1, phone.statusReads)
        assertEquals(2, phone.snapshotReads)

        val cardRes = dispatcher.handle("phone.tap", buildJsonObject {
            put("x", JsonPrimitive(150))
            put("y", JsonPrimitive(300))
        })
        assertEquals(true, cardRes["ok"]!!.jsonPrimitive.boolean)
        assertEquals(null, phone.lastTapTarget)

        val btnRes = dispatcher.handle("phone.tap", buildJsonObject {
            put("x", JsonPrimitive(60))
            put("y", JsonPrimitive(480))
        })
        assertEquals(true, btnRes["ok"]!!.jsonPrimitive.boolean)
        assertEquals(compactBtn, phone.lastTapTarget)
    }

    @Test
    fun labelNotFoundRecordsSafeDiagnosticsWithoutTypedText() = runTest {
        val clock = FakeClock()
        val phone = DiagnosticPhone(clock)
        phone.fake.items = mutableListOf(
            ScreenItem("検索または URL を入力", 20.0, 60.0, 380.0, 110.0, editable = true, hint = true),
            ScreenItem("ホーム", 20.0, 200.0, 100.0, 240.0, clickable = true),
        )
        val audits = mutableListOf<AuditEntry>()
        val dispatcher = PhoneDispatcher(phone, clock, onAudit = { audits += it })

        val res = dispatcher.handle("phone.type", buildJsonObject {
            put("label", JsonPrimitive("URL を検索"))
            put("text", JsonPrimitive("secret-query"))
        })
        assertEquals(false, res["ok"]!!.jsonPrimitive.boolean)
        val payload = res.getValue("payload").jsonObject
        assertEquals(2, payload["screen_items"]!!.jsonPrimitive.int)
        assertTrue(payload["nearby_candidates"]!!.jsonArray.isNotEmpty())
        val audit = audits.last()
        assertTrue(audit.argMeta.contains("items=2"))
        assertFalse(audit.argMeta.contains("secret-query"))
    }

    @Test
    fun healthReturnsImmediatelyWhileAnotherCommandIsBusy() = runTest {
        val clock = FakeClock()
        val phone = DiagnosticPhone(clock)
        phone.status = phone.status.copy(
            accessibilityResponsive = true,
            lastProcessExitReason = "low_memory",
            lastProcessExitAtMs = 999L,
        )
        val gateHeld = CompletableDeferred<Unit>()
        val releaseScreen = CompletableDeferred<Unit>()
        phone.onSnapshot = {
            gateHeld.complete(Unit)
            releaseScreen.await()
            ScreenSnapshot(411.0, 914.0, emptyList(), "com.android.chrome")
        }
        val diag = LinkDiagnostics().apply {
            noteConnected(1000L)
            noteDisconnected(2000L, "network", "phone.screen")
            noteServiceState("special_use+microphone", true)
        }
        val dispatcher = PhoneDispatcher(phone, clock, linkDiagnostics = diag)

        val slow = async { dispatcher.handle("phone.screen", buildJsonObject { put("include_image", JsonPrimitive(false)) }) }
        gateHeld.await()
        yield()

        val healthRes = dispatcher.handle("device.health", JsonObject(emptyMap()))
        val payload = healthRes.getValue("payload").jsonObject
        assertEquals(true, payload["command_busy"]!!.jsonPrimitive.boolean)
        assertEquals(true, payload["accessibility_responsive"]!!.jsonPrimitive.boolean)
        assertEquals("low_memory", payload["last_process_exit_reason"]!!.jsonPrimitive.content)
        assertEquals(999L, payload["last_process_exit_at_ms"]!!.jsonPrimitive.content.toLong())
        assertEquals(1000L, payload["last_connected_at_ms"]!!.jsonPrimitive.content.toLong())
        assertEquals(2000L, payload["last_disconnected_at_ms"]!!.jsonPrimitive.content.toLong())
        assertEquals("network", payload["last_disconnect_reason"]!!.jsonPrimitive.content)
        assertEquals("phone.screen", payload["last_command_before_disconnect"]!!.jsonPrimitive.content)
        assertEquals("special_use+microphone", payload["foreground_service_type"]!!.jsonPrimitive.content)
        assertEquals(true, payload["mic_service_active"]!!.jsonPrimitive.boolean)

        releaseScreen.complete(Unit)
        assertEquals(true, slow.await()["ok"]!!.jsonPrimitive.boolean)
    }
}
