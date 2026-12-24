// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlePeerGateTest {
    @Test
    fun ignoresUnrelatedConnectAndDisconnect() {
        val gate = BlePeerGate()

        assertTrue(gate.onConnected("AA:AA:AA:AA:AA:01"))
        assertEquals("AA:AA:AA:AA:AA:01", gate.peerAddress)

        assertFalse(gate.onConnected("BB:BB:BB:BB:BB:02"))
        assertEquals("AA:AA:AA:AA:AA:01", gate.peerAddress)

        assertFalse(gate.onDisconnected("BB:BB:BB:BB:BB:02"))
        assertEquals("AA:AA:AA:AA:AA:01", gate.peerAddress)
    }

    @Test
    fun resetsOnActivePeerDisconnectAndAllowsNextDevice() {
        val gate = BlePeerGate()

        assertTrue(gate.onConnected("AA:AA:AA:AA:AA:01"))
        assertEquals(BlePeerGate.ActivityResult.SAME_PEER, gate.onServiceActivity("AA:AA:AA:AA:AA:01"))
        assertTrue(gate.engaged)

        assertTrue(gate.onDisconnected("AA:AA:AA:AA:AA:01"))
        assertNull(gate.peerAddress)
        assertFalse(gate.engaged)

        assertTrue(gate.onConnected("CC:CC:CC:CC:CC:03"))
        assertEquals("CC:CC:CC:CC:CC:03", gate.peerAddress)
    }

    @Test
    fun adoptsPeerOnServiceActivityWithoutPriorConnectOrOverUnengagedPeer() {
        val gate = BlePeerGate()

        assertEquals(BlePeerGate.ActivityResult.ADOPTED, gate.onServiceActivity("AA:AA:AA:AA:AA:01"))
        assertEquals("AA:AA:AA:AA:AA:01", gate.peerAddress)
        assertTrue(gate.engaged)

        gate.reset()
        assertTrue(gate.onConnected("BB:BB:BB:BB:BB:02"))
        assertFalse(gate.engaged)

        assertEquals(BlePeerGate.ActivityResult.ADOPTED, gate.onServiceActivity("CC:CC:CC:CC:CC:03"))
        assertEquals("CC:CC:CC:CC:CC:03", gate.peerAddress)
        assertTrue(gate.engaged)
    }

    @Test
    fun replacesEngagedPeerWhenNewPeerStartsServiceActivity() {
        val gate = BlePeerGate()

        assertTrue(gate.onConnected("AA:AA:AA:AA:AA:01"))
        assertEquals(BlePeerGate.ActivityResult.SAME_PEER, gate.onServiceActivity("AA:AA:AA:AA:AA:01"))
        assertTrue(gate.engaged)

        assertEquals(BlePeerGate.ActivityResult.REPLACED, gate.onServiceActivity("DD:DD:DD:DD:DD:04"))
        assertEquals("DD:DD:DD:DD:DD:04", gate.peerAddress)
        assertTrue(gate.engaged)
        assertFalse(gate.onDisconnected("AA:AA:AA:AA:AA:01"))
        assertEquals("DD:DD:DD:DD:DD:04", gate.peerAddress)
    }
}
