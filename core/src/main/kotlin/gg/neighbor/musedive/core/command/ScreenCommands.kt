// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.core.command

import gg.neighbor.musedive.core.DeviceProfile
import gg.neighbor.musedive.core.command.ActionResults.Companion.fail
import gg.neighbor.musedive.core.link.LinkResult
import java.util.Base64
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** `phone.screen`, `camera.capture` and `device.health`. */
internal class ScreenCommands(
    private val phone: PhoneActions,
    private val results: ActionResults,
    private val owner: () -> OwnerPolicy,
    private val museConnected: () -> Boolean,
    /** Stores a JPEG in the owner's Muse VM; returns its path there, or null. */
    private val upload: suspend (ByteArray) -> String?,
    private val deviceProfile: () -> DeviceProfile = { DeviceProfile() },
    private val trace: CommandTrace? = null,
    private val appVersion: String = "",
) {
    suspend fun screen(p: Params): JsonObject {
        val snap = results.readable() ?: return fail("could not read the screen")
        val payload = linkedMapOf<String, JsonElement>(
            "width" to JsonPrimitive(snap.width.roundToInt()),
            "height" to JsonPrimitive(snap.height.roundToInt()),
            "texts" to ScreenItems.toJson(snap.items),
        )
        if (snap.keyboardVisible) payload["keyboard_visible"] = JsonPrimitive(true)

        val cropRequested = CropRect.isRequested(p)
        val clampedCrop = if (cropRequested) {
            val raw = CropRect.fromParams(p)
            val clamped = raw?.clamp(snap.width, snap.height)
            if (clamped == null) {
                payload["crop_error"] = JsonPrimitive("invalid_crop_region")
            } else {
                payload["crop"] = clamped.toJson()
            }
            clamped
        } else {
            null
        }

        val inline = p.flag("include_image") != false
        val toVm = p.flag("upload") != false
        val shouldShoot = (inline || toVm) && (!cropRequested || clampedCrop != null)
        if (shouldShoot) {
            val maxSide = if (clampedCrop != null) CROP_MAX_SIDE else SCREEN_SIDE
            when (val shot = fittedShot(maxSide, SCREEN_QUALITY, clampedCrop)) {
                is Screenshot.Jpeg -> {
                    if (inline) {
                        payload["format"] = JsonPrimitive("jpeg-base64")
                        payload["data_base64"] = JsonPrimitive(Base64.getEncoder().encodeToString(shot.bytes))
                        payload["image_width"] = JsonPrimitive(shot.width)
                        payload["image_height"] = JsonPrimitive(shot.height)
                    }
                    if (toVm) upload(shot.bytes)?.let { payload["vm_image_path"] = JsonPrimitive(it) }
                }
                is Screenshot.Unavailable -> payload["image_unavailable"] = JsonPrimitive(shot.reason)
            }
        }
        return LinkResult.ok(JsonObject(payload))
    }

    suspend fun capture(p: Params): JsonObject {
        val quality = p.number("quality")?.coerceIn(0.3, 0.85) ?: 0.65
        return when (val shot = fittedShot(CAPTURE_SIDE, quality, null)) {
            is Screenshot.Jpeg -> LinkResult.ok(JsonObject(mapOf(
                "format" to JsonPrimitive("jpeg-base64"),
                "data_base64" to JsonPrimitive(Base64.getEncoder().encodeToString(shot.bytes)),
                "width" to JsonPrimitive(shot.width),
                "height" to JsonPrimitive(shot.height),
            )))
            is Screenshot.Unavailable -> fail("camera.capture unavailable: ${shot.reason}")
        }
    }

    fun health(
        commandBusy: Boolean = false,
        linkDiagnostics: LinkDiagnostics? = null,
    ): JsonObject {
        val profile = deviceProfile()
        val r = phone.readiness()
        val status = phone.deviceStatus()
        val size = phone.displaySizeDp()
        val policy = owner()
        val blockedInFront = policy.blocksAny(phone.visiblePackages())
        val last = trace?.entries?.value?.firstOrNull()

        val blockedReason = when {
            !r.accessibility -> "accessibility_off"
            policy.paused -> "paused"
            status.locked -> "locked"
            !status.screenOn && !policy.wakeScreenEnabled -> "screen_off"
            blockedInFront -> "blocked_app"
            else -> null
        }
        val ready = blockedReason == null

        val payload = linkedMapOf<String, JsonElement>(
            "ready" to JsonPrimitive(ready),
            "platform" to JsonPrimitive("android"),
            "device_name" to JsonPrimitive(profile.displayName),
            "device_model" to JsonPrimitive(profile.modelName),
            "device_color" to JsonPrimitive(profile.color.wire),
            "app_version" to JsonPrimitive(appVersion),
            "android_version" to JsonPrimitive(status.androidVersion),
            "sdk_int" to JsonPrimitive(r.sdkInt),
            "accessibility_enabled" to JsonPrimitive(r.accessibility),
            "screen_sharing" to JsonPrimitive(r.accessibility),
            "screenshot_supported" to JsonPrimitive(r.screenshotSupported),
            "ime_access" to JsonPrimitive(r.imeAccess),
            "muse_connected" to JsonPrimitive(museConnected()),
            "paused" to JsonPrimitive(policy.paused),
            "read_only" to JsonPrimitive(policy.readOnly),
            "wake_screen_enabled" to JsonPrimitive(policy.wakeScreenEnabled),
            "security_level" to JsonPrimitive(policy.securityLevel.wire),
            "blocked_app_in_front" to JsonPrimitive(blockedInFront),
            "screen_on" to JsonPrimitive(status.screenOn),
            "locked" to JsonPrimitive(status.locked),
            "screen_width" to JsonPrimitive(size.x.roundToInt()),
            "screen_height" to JsonPrimitive(size.y.roundToInt()),
            "command_busy" to JsonPrimitive(commandBusy),
            "accessibility_responsive" to JsonPrimitive(status.accessibilityResponsive),
            "oppo_checks" to buildJsonObject {
                put("is_oppo_family", JsonPrimitive(status.oppo.isOppoFamily))
                put("battery_unrestricted", JsonPrimitive(status.oppo.batteryUnrestricted))
                put("auto_start_checked", JsonPrimitive(status.oppo.autoStartChecked))
                put("recents_locked_checked", JsonPrimitive(status.oppo.recentsLockedChecked))
            },
        )
        if (blockedReason != null) payload["blocked_reason"] = JsonPrimitive(blockedReason)
        status.lastProcessExitReason?.let { payload["last_process_exit_reason"] = JsonPrimitive(it) }
        status.lastProcessExitAtMs?.let { payload["last_process_exit_at_ms"] = JsonPrimitive(it) }
        linkDiagnostics?.lastConnectedAtMs?.let { payload["last_connected_at_ms"] = JsonPrimitive(it) }
        linkDiagnostics?.lastDisconnectedAtMs?.let { payload["last_disconnected_at_ms"] = JsonPrimitive(it) }
        linkDiagnostics?.lastDisconnectReason?.let { payload["last_disconnect_reason"] = JsonPrimitive(it) }
        linkDiagnostics?.lastCommandBeforeDisconnect?.let { payload["last_command_before_disconnect"] = JsonPrimitive(it) }
        linkDiagnostics?.let {
            payload["foreground_service_type"] = JsonPrimitive(it.foregroundServiceType)
            payload["mic_service_active"] = JsonPrimitive(it.micServiceActive)
        }
        status.batteryPercent?.let { payload["battery_percent"] = JsonPrimitive(it) }
        status.charging?.let { payload["charging"] = JsonPrimitive(it) }
        status.chargeType?.let { payload["charge_type"] = JsonPrimitive(it) }
        status.foregroundPackage?.let { payload["foreground_package"] = JsonPrimitive(it) }
        status.foregroundAppName?.let { payload["foreground_app_name"] = JsonPrimitive(it) }
        status.storageFreeBytes?.let { payload["storage_free_bytes"] = JsonPrimitive(it) }
        status.storageTotalBytes?.let { payload["storage_total_bytes"] = JsonPrimitive(it) }
        status.wifiConnected?.let { payload["wifi_connected"] = JsonPrimitive(it) }
        status.wifiSsid?.let { payload["wifi_ssid"] = JsonPrimitive(it) }
        status.uptimeMs?.let { payload["uptime_ms"] = JsonPrimitive(it) }
        if (last != null) {
            payload["last_command_at_ms"] = JsonPrimitive(last.atMs)
            payload["last_command_name"] = JsonPrimitive(last.command)
            payload["last_command_ok"] = JsonPrimitive(last.ok)
            payload["last_command_code"] = JsonPrimitive(last.code)
        } else {
            payload["last_command_at_ms"] = JsonNull
        }
        return LinkResult.ok(JsonObject(payload))
    }

    /** A screenshot while any window of a blocked app is on screen is never taken. */
    private suspend fun shot(side: Int, quality: Double, crop: CropRect?): Screenshot =
        if (owner().blocksAny(phone.visiblePackages())) Screenshot.Unavailable("blocked_app")
        else phone.screenshot(side, quality, crop)

    /** Lower quality, then a smaller side, until the inline JPEG fits Muse's control budget. */
    private suspend fun fittedShot(initialSide: Int, quality: Double, crop: CropRect?): Screenshot {
        val smallerSide = minOf(initialSide, FALLBACK_SIDE)
        val tries = listOf(initialSide to quality) +
            FALLBACK_QUALITIES.filter { it < quality }.map { initialSide to it } +
            (smallerSide to FALLBACK_QUALITIES.last())
        var last: Screenshot = Screenshot.Unavailable("failed")
        for ((side, q) in tries) {
            last = shot(side, q, crop)
            if (last !is Screenshot.Jpeg || last.bytes.size <= INLINE_JPEG_BUDGET) return last
        }
        return last
    }

    companion object {
        /** Longest side and quality of `phone.screen`'s full JPEG. */
        const val SCREEN_SIDE = 768
        /** Longest side allowed for cropped `phone.screen` zoom images. */
        const val CROP_MAX_SIDE = 1024
        const val SCREEN_QUALITY = 0.62
        /** `camera.capture`'s longest side. */
        const val CAPTURE_SIDE = 768
        /**
         * Largest JPEG sent inline: base64 makes it about 253 KB, leaving room for JSON inside the 256 KiB budget.
         */
        const val INLINE_JPEG_BUDGET = 190_000
        private val FALLBACK_QUALITIES = listOf(0.5, 0.35)
        private const val FALLBACK_SIDE = 512
    }
}
