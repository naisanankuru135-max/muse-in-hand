// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GadgetIdentityTest {
    @Test
    fun museListsThePhoneUnderTheMuseInHandName() {
        assertEquals("Muse in Hand", GadgetIdentity.DISPLAY_NAME)
        assertEquals("muse-in-hand", GadgetIdentity.MODEL_ID)
    }

    @Test
    fun deviceProfileBuildsStableSlugsAndUploadPaths() {
        val ascii = DeviceProfile(displayName = "Pixel 6a", modelName = "Pixel 6a", color = DeviceColor.BLUE)
        assertEquals("pixel-6a", ascii.slug())
        assertEquals("gadget-data/pixel-6a-screen.jpg", ascii.screenUploadPath())

        val jp1 = DeviceProfile(displayName = "Pixel用", modelName = "Pixel 6a")
        val jp2 = DeviceProfile(displayName = "OPPO用", modelName = "OPPO A5 5G")
        assertTrue(jp1.slug().matches(Regex("device-[0-9a-f]{8}")))
        assertTrue(jp2.slug().matches(Regex("device-[0-9a-f]{8}")))
        assertEquals(jp1.slug(), DeviceProfile(displayName = "Pixel用").slug())
        assertTrue(jp1.screenUploadPath() != jp2.screenUploadPath())
    }
}
