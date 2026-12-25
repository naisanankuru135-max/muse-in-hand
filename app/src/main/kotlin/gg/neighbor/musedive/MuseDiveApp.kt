// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive

import android.app.Application
import android.content.Context
import gg.neighbor.musedive.core.avatar.JollyOutfit
import gg.neighbor.musedive.core.avatar.JollyWeather
import gg.neighbor.musedive.core.command.CommandTrace
import gg.neighbor.musedive.core.command.LinkDiagnostics
import gg.neighbor.musedive.cue.Notifications
import gg.neighbor.musedive.link.PairingStore
import gg.neighbor.musedive.safety.ApprovalController
import gg.neighbor.musedive.storage.AuditLogStore
import kotlinx.coroutines.flow.MutableStateFlow

/** Process-wide state shared by the services and the UI (they run in one process). */
class MuseDiveApp : Application() {
    val prefs by lazy { AppPrefs(this) }
    val pairing by lazy { PairingStore(this) }
    val auditLog by lazy { AuditLogStore(this, prefs) }
    val approvals by lazy { ApprovalController(this) }
    val linkDiagnostics = LinkDiagnostics()
    val status = AppStatus()

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
    }
}

val Context.museDive: MuseDiveApp get() = applicationContext as MuseDiveApp

/** What the screens and notifications show. */
class AppStatus {
    sealed class Link {
        data object Off : Link()
        data object NotPaired : Link()
        data object Connecting : Link()
        data object Ready : Link()
        data class Retrying(val reason: String) : Link()
        data object PairAgain : Link()
    }

    val link = MutableStateFlow<Link>(Link.Off)
    /** Muse is acting on the phone: from its first command of a job until the finished notice. */
    val working = MutableStateFlow(false)
    /** A finished notice shown inside the app while it is in front, instead of a notification. */
    val banner = MutableStateFlow<Finish?>(null)
    val appInFront = MutableStateFlow(false)
    val trace = CommandTrace()
    /** Currently worn Jolly outfit, mirrored to the home-screen widget (F-01). */
    val wornOutfit = MutableStateFlow(JollyOutfit.NONE)
    /** Monotonic pulse fired when an allowlisted notification arrives; stores zero content (F-03). */
    val notifyPulseSeq = MutableStateFlow(0L)
    /** Latest coarse weather hint for auto dress-up (F-02). */
    val weatherHint = MutableStateFlow(JollyWeather.UNKNOWN)
}

/** How Muse's work on the phone ended, as the in-app notice shows it. */
data class Finish(val ok: Boolean, val title: String, val body: String)
