// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.core.command

/**
 * Thread-safe snapshot of recent gadget link transitions for `device.health` diagnostics.
 * Stores only timestamps, short reason codes, and command names (never screen text or user input).
 */
class LinkDiagnostics {
    @Volatile var lastConnectedAtMs: Long? = null
        private set

    @Volatile var lastDisconnectedAtMs: Long? = null
        private set

    @Volatile var lastDisconnectReason: String? = null
        private set

    @Volatile var lastCommandBeforeDisconnect: String? = null
        private set

    @Volatile var foregroundServiceType: String = "stopped"
        private set

    @Volatile var micServiceActive: Boolean = false
        private set

    fun noteConnected(atEpochMs: Long) {
        lastConnectedAtMs = atEpochMs
    }

    fun noteDisconnected(atEpochMs: Long, reason: String, lastCommand: String?) {
        lastDisconnectedAtMs = atEpochMs
        lastDisconnectReason = reason
        lastCommandBeforeDisconnect = lastCommand
    }

    fun noteServiceState(type: String, micActive: Boolean) {
        foregroundServiceType = type
        micServiceActive = micActive
    }
}
