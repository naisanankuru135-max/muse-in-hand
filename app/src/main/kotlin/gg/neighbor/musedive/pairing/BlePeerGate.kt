// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.pairing

/**
 * Tracks the single active BLE peer for the pairing GATT server so unrelated
 * devices connecting or disconnecting do not overwrite or reset an active session.
 */
internal class BlePeerGate {
    enum class ActivityResult {
        SAME_PEER,
        ADOPTED,
        REPLACED,
    }

    var peerAddress: String? = null
        private set
    var engaged: Boolean = false
        private set

    fun onConnected(address: String): Boolean {
        if (peerAddress == null) {
            peerAddress = address
            return true
        }
        return peerAddress == address
    }

    fun onDisconnected(address: String): Boolean {
        if (peerAddress != address) return false
        reset()
        return true
    }

    fun onServiceActivity(address: String): ActivityResult {
        if (peerAddress == address) {
            engaged = true
            return ActivityResult.SAME_PEER
        }
        if (peerAddress == null || !engaged) {
            peerAddress = address
            engaged = true
            return ActivityResult.ADOPTED
        }
        peerAddress = address
        engaged = true
        return ActivityResult.REPLACED
    }

    fun reset() {
        peerAddress = null
        engaged = false
    }
}
