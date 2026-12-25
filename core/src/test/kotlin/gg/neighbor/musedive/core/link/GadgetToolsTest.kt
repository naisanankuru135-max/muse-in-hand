// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.core.link

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class GadgetToolsTest {
    companion object {
        val TOOLS = setOf(
            "camera.capture", "phone.screen", "phone.tap", "phone.type", "phone.key", "phone.swipe", "phone.pinch",
            "phone.notifications", "phone.open", "phone.home", "phone.back", "phone.run", "device.health", "device.guide",
        )

        private val PARAMS: Map<String, Triple<Map<String, String>, Map<String, String>, Int>> = mapOf(
            "camera.capture" to Triple(emptyMap(), mapOf("quality" to "number"), 30000),
            "phone.screen" to Triple(emptyMap(), mapOf("include_image" to "boolean", "upload" to "boolean", "crop" to "object"), 30000),
            "phone.tap" to Triple(emptyMap(), mapOf("x" to "number", "y" to "number", "label" to "string", "index" to "integer",
                "double" to "boolean", "long_press_ms" to "integer", "wait_s" to "number"), 45000),
            "phone.type" to Triple(mapOf("text" to "string"), mapOf("x" to "number", "y" to "number", "label" to "string",
                "index" to "number", "enter" to "boolean", "clear" to "boolean", "refocus" to "boolean", "method" to "string"), 60000),
            "phone.key" to Triple(mapOf("key" to "string"), emptyMap(), 15000),
            "phone.swipe" to Triple(emptyMap(), mapOf("direction" to "string", "from_x" to "number", "from_y" to "number",
                "to_x" to "number", "to_y" to "number", "via_x" to "number", "via_y" to "number", "speed" to "integer"), 30000),
            "phone.pinch" to Triple(mapOf("scale" to "number"), mapOf("x" to "number", "y" to "number", "duration_ms" to "integer"), 30000),
            "phone.notifications" to Triple(emptyMap(), mapOf("limit" to "integer"), 15000),
            "phone.open" to Triple(mapOf("name" to "string"), emptyMap(), 45000),
            "phone.home" to Triple(emptyMap(), emptyMap(), 30000),
            "phone.back" to Triple(emptyMap(), emptyMap(), 20000),
            "phone.run" to Triple(mapOf("plan" to "string"), emptyMap(), 120000),
            "device.health" to Triple(emptyMap(), emptyMap(), 15000),
            "device.guide" to Triple(emptyMap(), emptyMap(), 15000),
        )
    }

    private fun types(section: JsonObject?) =
        section.orEmpty().mapValues { it.value.jsonObject["type"]!!.jsonPrimitive.content }

    @Test
    fun namesParametersAndTimeoutsMatchSpec() {
        assertEquals(TOOLS, GadgetTools.names)
        for ((name, spec) in PARAMS) {
            val tool = GadgetTools.commands[name]!!.jsonObject
            assertEquals(spec.first, types(tool["required"]?.jsonObject), "$name required")
            assertEquals(spec.second, types(tool["optional"]?.jsonObject), "$name optional")
            assertEquals(spec.third / 1000.0, GadgetTools.timeoutSeconds(name), "$name timeout")
            assertTrue(tool["description"]!!.jsonPrimitive.content.isNotBlank())
        }
        assertEquals(null, GadgetTools.timeoutSeconds("phone.unknown"))
    }

    @Test
    fun descriptionsMentionAndroidAndNewCapabilities() {
        val text = GadgetTools.commands.toString()
        for (ios in listOf("ESP32", "HID board", "Spotlight", "ScreenCaptureKit", "iPhone MuseDive", "OCR texts", "logical points")) {
            assertFalse(ios in text, "no '$ios' in the Android tool descriptions")
        }
        assertTrue("dp" in text)
        assertTrue("crop" in text)
        assertTrue("clickable" in text)
        assertTrue("scrollable" in text)
        assertTrue("90s" in text)
    }

    @Test
    fun guideIsMuseInHandAndroidController() {
        val guide = DeviceGuide.text
        assertTrue(guide.startsWith("# Muse in Hand Android Controller\n"))
        for (ios in listOf("ESP32", "ScreenCaptureKit", "AssistiveTouch", "iPhone", "390 x 844")) assertFalse(ios in guide, ios)
        assertTrue("Observe -> Act -> Verify" in guide)
        assertTrue("Lock screen" in guide)
        assertTrue("Read-only mode" in guide)
        assertTrue("Owner confirmation" in guide)
    }
}
