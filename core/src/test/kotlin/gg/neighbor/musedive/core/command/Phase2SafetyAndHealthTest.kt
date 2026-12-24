// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.command

import gg.neighbor.musedive.core.DeviceColor
import gg.neighbor.musedive.core.DeviceProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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

class Phase2SafetyAndHealthTest {
    private class TelemetryPhone(clock: FakeClock) : PhoneActions by FakePhone(clock) {
        val fake = FakePhone(clock)
        var status = PhoneStatus(
            androidVersion = "15",
            batteryPercent = 82,
            charging = true,
            chargeType = "ac",
            screenOn = true,
            locked = false,
            foregroundPackage = "com.android.chrome",
            foregroundAppName = "Chrome",
            storageFreeBytes = 40_000_000_000L,
            storageTotalBytes = 128_000_000_000L,
            wifiConnected = true,
            wifiSsid = null,
            uptimeMs = 123_456L,
            oppo = OppoCheckStatus(isOppoFamily = true, batteryUnrestricted = true, autoStartChecked = false, recentsLockedChecked = true),
        )
        var wakeCalls = 0
        var releaseCalls = 0
        var lastTapTarget: ScreenItem? = null
        var onSnapshot: (suspend () -> ScreenSnapshot?)? = null
        var lastCrop: CropRect? = null
        var cropShooter: ((Int, Double, CropRect?) -> Screenshot)? = null

        override fun readiness() = fake.readiness()
        override fun lastEventMs() = fake.lastEventMs()
        override fun displaySizeDp() = fake.displaySizeDp()
        override fun activePackage() = fake.activePackage()
        override fun visiblePackages() = fake.visiblePackages()
        override suspend fun snapshot() = onSnapshot?.invoke() ?: fake.snapshot()
        override suspend fun tap(x: Double, y: Double, kind: TapKind, target: ScreenItem?): String? {
            lastTapTarget = target
            return fake.tap(x, y, kind, target)
        }
        override suspend fun swipe(fromX: Double, fromY: Double, toX: Double, toY: Double, durationMs: Long) =
            fake.swipe(fromX, fromY, toX, toY, durationMs)
        override suspend fun global(action: GlobalAction) = fake.global(action)
        override suspend fun launcherApps() = fake.launcherApps()
        override suspend fun launch(app: LauncherApp) = fake.launch(app)
        override fun deviceStatus() = status
        override suspend fun wakeScreen(): Boolean {
            wakeCalls++
            return true
        }
        override fun releaseWake() {
            releaseCalls++
        }
        override suspend fun screenshot(maxSide: Int, quality: Double, crop: CropRect?): Screenshot {
            lastCrop = crop
            return cropShooter?.invoke(maxSide, quality, crop) ?: fake.screenshot(maxSide, quality)
        }
    }

    @Test
    fun allResponsesIncludeDeviceNameAndModel() = runTest {
        val clock = FakeClock()
        val phone = TelemetryPhone(clock)
        val profile = DeviceProfile(displayName = "Pixel用", modelName = "Pixel 6a", color = DeviceColor.BLUE)
        val dispatcher = PhoneDispatcher(phone, clock, deviceProfile = { profile }, appVersion = "0.1.2-ogawa.1")

        val health = dispatcher.handle("device.health", JsonObject(emptyMap())).getValue("payload").jsonObject
        assertEquals("Pixel用", health["device_name"]!!.jsonPrimitive.content)
        assertEquals("Pixel 6a", health["device_model"]!!.jsonPrimitive.content)
        assertEquals("blue", health["device_color"]!!.jsonPrimitive.content)
        assertEquals(82, health["battery_percent"]!!.jsonPrimitive.int)
        assertEquals(true, health["charging"]!!.jsonPrimitive.boolean)
        assertEquals("ac", health["charge_type"]!!.jsonPrimitive.content)
        assertEquals("Chrome", health["foreground_app_name"]!!.jsonPrimitive.content)
        assertEquals(true, health["wifi_connected"]!!.jsonPrimitive.boolean)
        assertNull(health["wifi_ssid"])
        assertEquals(true, health["oppo_checks"]!!.jsonObject["is_oppo_family"]!!.jsonPrimitive.boolean)
        assertEquals(true, health["oppo_checks"]!!.jsonObject["battery_unrestricted"]!!.jsonPrimitive.boolean)
        assertEquals(false, health["oppo_checks"]!!.jsonObject["auto_start_checked"]!!.jsonPrimitive.boolean)

        val unknown = dispatcher.handle("phone.nope", JsonObject(emptyMap())).getValue("payload").jsonObject
        assertEquals("Pixel用", unknown["device_name"]!!.jsonPrimitive.content)
        assertEquals("Pixel 6a", unknown["device_model"]!!.jsonPrimitive.content)
    }

    @Test
    fun screenOffAndLockScreenBehavior() = runTest {
        val clock = FakeClock()
        val phone = TelemetryPhone(clock)
        phone.status = phone.status.copy(screenOn = false, locked = false)
        var policy = OwnerPolicy(wakeScreenEnabled = false)
        val dispatcher = PhoneDispatcher(phone, clock, owner = { policy })

        // Default OFF: rejected without waking
        val healthOff = dispatcher.handle("device.health", JsonObject(emptyMap())).getValue("payload").jsonObject
        assertEquals(false, healthOff["ready"]!!.jsonPrimitive.boolean)
        assertEquals("screen_off", healthOff["blocked_reason"]!!.jsonPrimitive.content)
        val refused = dispatcher.handle("phone.screen", JsonObject(emptyMap()))
        assertEquals(false, refused["ok"]!!.jsonPrimitive.boolean)
        assertEquals(PhoneDispatcher.SCREEN_OFF, refused["error"]!!.jsonPrimitive.content)
        assertEquals(0, phone.wakeCalls)

        // Enabled: wakes before command and releases afterward
        policy = OwnerPolicy(wakeScreenEnabled = true)
        val ok = dispatcher.handle("phone.screen", JsonObject(emptyMap()))
        assertEquals(true, ok["ok"]!!.jsonPrimitive.boolean)
        assertEquals(1, phone.wakeCalls)
        assertEquals(1, phone.releaseCalls)

        // Locked: never wakes or unlocks
        phone.status = phone.status.copy(screenOn = false, locked = true)
        val healthLocked = dispatcher.handle("device.health", JsonObject(emptyMap())).getValue("payload").jsonObject
        assertEquals("locked", healthLocked["blocked_reason"]!!.jsonPrimitive.content)
        val locked = dispatcher.handle("phone.screen", JsonObject(emptyMap()))
        assertEquals(PhoneDispatcher.LOCKED, locked["error"]!!.jsonPrimitive.content)
        assertEquals(1, phone.wakeCalls)
    }

    @Test
    fun readOnlyBlocksAllActionToolsButAllowsScreen() = runTest {
        val clock = FakeClock()
        val phone = TelemetryPhone(clock)
        val policy = OwnerPolicy(readOnly = true)
        val dispatcher = PhoneDispatcher(phone, clock, owner = { policy })

        assertEquals(true, dispatcher.handle("phone.screen", JsonObject(emptyMap()))["ok"]!!.jsonPrimitive.boolean)
        for ((cmd, p) in listOf(
            "phone.tap" to buildJsonObject { put("x", JsonPrimitive(10)); put("y", JsonPrimitive(20)) },
            "phone.type" to buildJsonObject { put("text", JsonPrimitive("hi")) },
            "phone.key" to buildJsonObject { put("key", JsonPrimitive("back")) },
            "phone.swipe" to buildJsonObject { put("direction", JsonPrimitive("down")) },
            "phone.back" to JsonObject(emptyMap()),
            "phone.home" to JsonObject(emptyMap()),
            "phone.open" to buildJsonObject { put("name", JsonPrimitive("Chrome")) },
            "phone.run" to buildJsonObject { put("plan", JsonPrimitive("ADVPILOT 1\nHOME\nEND")) },
        )) {
            val res = dispatcher.handle(cmd, p)
            assertEquals(false, res["ok"]!!.jsonPrimitive.boolean, cmd)
            assertEquals(PhoneDispatcher.READ_ONLY, res["error"]!!.jsonPrimitive.content, cmd)
        }
    }

    @Test
    fun approvalGateDefaultsToPurchaseDeleteAndAccountOnly() = runTest {
        val clock = FakeClock()
        val phone = TelemetryPhone(clock)
        phone.fake.show("購入する" to (100.0 to 200.0))
        phone.fake.show("送信" to (200.0 to 200.0))
        val requested = mutableListOf<ApprovalRequest>()
        var nextOutcome = ApprovalOutcome.DENIED
        val audits = mutableListOf<AuditEntry>()
        val dispatcher = PhoneDispatcher(
            phone = phone,
            clock = clock,
            owner = { OwnerPolicy() },
            approvalHandler = { req ->
                requested += req
                nextOutcome
            },
            onAudit = { audits += it },
        )

        // Default: normal "送信" tap does NOT prompt
        val sendTap = dispatcher.handle("phone.tap", buildJsonObject { put("label", JsonPrimitive("送信")) })
        assertEquals(true, sendTap["ok"]!!.jsonPrimitive.boolean)
        assertTrue(requested.isEmpty())

        // Default: Enter type and Enter key do NOT prompt
        dispatcher.handle("phone.type", buildJsonObject {
            put("text", JsonPrimitive("hello"))
            put("enter", JsonPrimitive(true))
        })
        dispatcher.handle("phone.key", buildJsonObject { put("key", JsonPrimitive("enter")) })
        assertTrue(requested.isEmpty())

        // Default: protected app swipe in Settings does NOT prompt
        phone.status = phone.status.copy(foregroundPackage = "com.android.settings", foregroundAppName = "設定")
        val settingsSwipe = dispatcher.handle("phone.swipe", buildJsonObject { put("direction", JsonPrimitive("down")) })
        assertEquals(true, settingsSwipe["ok"]!!.jsonPrimitive.boolean)
        assertTrue(requested.isEmpty())

        // Default: danger word "購入する" DOES prompt and denial blocks execution
        val deniedTap = dispatcher.handle("phone.tap", buildJsonObject { put("label", JsonPrimitive("購入する")) })
        assertEquals(false, deniedTap["ok"]!!.jsonPrimitive.boolean)
        assertEquals(ApprovalReason.DANGER_WORD, requested.last().reason)
        assertEquals("denied", audits.last().approval)
        assertFalse(audits.last().argMeta.contains("購入"))

        // Opt-in: confirmEnterType and confirmProtectedApps work when explicitly enabled
        val optInPolicy = OwnerPolicy(
            approval = ApprovalSettings(confirmDangerWords = true, confirmEnterType = true, confirmProtectedApps = true),
        )
        val optInDispatcher = PhoneDispatcher(
            phone = phone,
            clock = clock,
            owner = { optInPolicy },
            approvalHandler = { req ->
                requested += req
                nextOutcome
            },
            onAudit = { audits += it },
        )

        nextOutcome = ApprovalOutcome.TIMED_OUT
        val timedOut = optInDispatcher.handle("phone.type", buildJsonObject {
            put("text", JsonPrimitive("secret-message"))
            put("enter", JsonPrimitive(true))
        })
        assertEquals(false, timedOut["ok"]!!.jsonPrimitive.boolean)
        assertEquals(ApprovalReason.ENTER_TYPE, requested.last().reason)
        assertEquals("timed_out", audits.last().approval)
        assertFalse(audits.last().argMeta.contains("secret-message"))

        nextOutcome = ApprovalOutcome.APPROVED
        val approved = optInDispatcher.handle("phone.swipe", buildJsonObject { put("direction", JsonPrimitive("down")) })
        assertEquals(true, approved["ok"]!!.jsonPrimitive.boolean)
        assertEquals(ApprovalReason.PROTECTED_APP, requested.last().reason)
        assertEquals("approved", audits.last().approval)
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
    fun coordinateTapPrioritizesInnermostClickableOrEditableItem() = runTest {
        val clock = FakeClock()
        val phone = TelemetryPhone(clock)
        val fullscreen = ScreenItem("root", 0.0, 0.0, 411.0, 914.0, clickable = true)
        val outer = ScreenItem("outer", 10.0, 50.0, 400.0, 130.0, clickable = true)
        val innerField = ScreenItem("検索", 20.0, 60.0, 380.0, 110.0, editable = true, hint = true)
        phone.fake.items = mutableListOf(fullscreen, outer, innerField)

        val dispatcher = PhoneDispatcher(phone, clock)
        val res = dispatcher.handle("phone.tap", buildJsonObject {
            put("x", JsonPrimitive(100))
            put("y", JsonPrimitive(80))
        })
        assertEquals(true, res["ok"]!!.jsonPrimitive.boolean)
        assertEquals(innerField, phone.lastTapTarget)
    }

    @Test
    fun labelNotFoundRecordsSafeDiagnosticsWithoutTypedText() = runTest {
        val clock = FakeClock()
        val phone = TelemetryPhone(clock)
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
        val phone = TelemetryPhone(clock)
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

        releaseScreen.complete(Unit)
        assertEquals(true, slow.await()["ok"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun auditSanitizerRetentionAndExportStayPrivacySafe() {
        val tapMeta = AuditSanitizer.argMeta("phone.tap", Params(buildJsonObject { put("label", JsonPrimitive("秘密の連絡先")) }))
        assertEquals("tap(label)", tapMeta)
        val typeMeta = AuditSanitizer.argMeta("phone.type", Params(buildJsonObject { put("text", JsonPrimitive("password123")); put("enter", JsonPrimitive(true)) }))
        assertEquals("type(length=11,enter=true,clear=false)", typeMeta)
        assertFalse(typeMeta.contains("password123"))
        val planMeta = AuditSanitizer.argMeta("phone.run", Params(buildJsonObject { put("plan", JsonPrimitive("ADVPILOT 1\nTYPE secret\nEND")) }))
        assertEquals("run(plan)", planMeta)

        val dayMs = 24L * 60L * 60L * 1000L
        val now = 100L * dayMs
        val old = AuditEntry(now - 31L * dayMs, "Pixel用", "pkg", "App", "phone.tap", "tap(xy)", true, null, null, 10)
        val recent = AuditEntry(now - 5L * dayMs, "Pixel用", "pkg", "App", "phone.screen", "screen(img=true)", true, null, null, 20)
        val pruned = AuditRetention.prune(listOf(old, recent), now, 30)
        assertEquals(listOf(recent), pruned)

        val jsonl = AuditExporter.toJsonLines(pruned)
        assertEquals(recent, AuditExporter.parseJsonLine(jsonl))
        val csv = AuditExporter.toCsv(pruned)
        assertTrue(csv.startsWith("at_epoch_ms,device_name,"))
        assertTrue(csv.contains("Pixel用"))
    }

    @Test
    fun cropClampsAndScreenItemsIncludeClickableAndScrollable() = runTest {
        val clamped = CropRect(-10.0, 50.0, 500.0, 100.0).clamp(411.0, 914.0)
        assertNotNull(clamped)
        assertEquals(0.0, clamped.x)
        assertEquals(411.0, clamped.w)
        assertNull(CropRect(500.0, 500.0, 100.0, 100.0).clamp(411.0, 914.0))

        val clock = FakeClock()
        val phone = TelemetryPhone(clock)
        phone.fake.items = mutableListOf(
            ScreenItem("OK", 10.0, 20.0, 110.0, 60.0, clickable = true, scrollable = false),
            ScreenItem("List", 0.0, 100.0, 400.0, 500.0, clickable = false, scrollable = true),
        )
        val asked = mutableListOf<Pair<Int, Double>>()
        phone.cropShooter = { side, q, _ ->
            asked += side to q
            val bytes = if (asked.size == 1) ByteArray(ScreenCommands.INLINE_JPEG_BUDGET + 10) else ByteArray(1000)
            Screenshot.Jpeg(bytes, 400, 300)
        }
        val dispatcher = PhoneDispatcher(phone, clock)
        val res = dispatcher.handle("phone.screen", buildJsonObject {
            put("crop", buildJsonObject {
                put("x", JsonPrimitive(-20))
                put("y", JsonPrimitive(100))
                put("w", JsonPrimitive(200))
                put("h", JsonPrimitive(150))
            })
        })
        assertEquals(true, res["ok"]!!.jsonPrimitive.boolean)
        val payload = res.getValue("payload").jsonObject
        assertEquals(0, payload["crop"]!!.jsonObject["x"]!!.jsonPrimitive.int)
        assertEquals(180, payload["crop"]!!.jsonObject["w"]!!.jsonPrimitive.int)
        assertEquals(2, asked.size)
        assertEquals(ScreenCommands.CROP_MAX_SIDE, asked.first().first)
        val texts = payload["texts"]!!.jsonArray
        assertEquals(true, texts[0].jsonObject["clickable"]!!.jsonPrimitive.boolean)
        assertNull(texts[0].jsonObject["scrollable"])
        assertEquals(true, texts[1].jsonObject["scrollable"]!!.jsonPrimitive.boolean)
        assertNull(texts[1].jsonObject["clickable"])
    }
}
