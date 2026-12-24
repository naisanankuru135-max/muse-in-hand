// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.safety

import android.app.NotificationManager
import android.content.Context
import gg.neighbor.musedive.core.command.ApprovalHandler
import gg.neighbor.musedive.core.command.ApprovalOutcome
import gg.neighbor.musedive.core.command.ApprovalRequest
import gg.neighbor.musedive.cue.Notifications
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Coordinates interactive approval requests via both in-app UI and high-priority notifications (SPEC 4.4).
 * Defaults to [ApprovalOutcome.TIMED_OUT] (auto-deny) if unanswered within `request.timeoutMs`.
 */
class ApprovalController(private val context: Context) : ApprovalHandler {
    private val manager by lazy { context.getSystemService(NotificationManager::class.java) }
    private val lock = Any()
    private var active: Pair<String, CompletableDeferred<ApprovalOutcome>>? = null

    private val _pending = MutableStateFlow<ApprovalRequest?>(null)
    val pending: StateFlow<ApprovalRequest?> = _pending.asStateFlow()

    override suspend fun request(request: ApprovalRequest): ApprovalOutcome {
        val deferred = CompletableDeferred<ApprovalOutcome>()
        val previous = synchronized(lock) {
            val prev = active
            active = request.id to deferred
            prev
        }
        previous?.second?.complete(ApprovalOutcome.DENIED)
        _pending.value = request
        runCatching { manager.notify(Notifications.ID_APPROVAL, Notifications.approval(context, request)) }
        val outcome = try {
            withTimeoutOrNull(request.timeoutMs) { deferred.await() } ?: ApprovalOutcome.TIMED_OUT
        } finally {
            synchronized(lock) {
                if (active?.first == request.id) {
                    active = null
                    _pending.value = null
                    runCatching { manager.cancel(Notifications.ID_APPROVAL) }
                }
            }
        }
        return outcome
    }

    fun respond(requestId: String, approved: Boolean): Boolean {
        val target = synchronized(lock) {
            active?.takeIf { it.first == requestId }?.second
        } ?: return false
        return target.complete(if (approved) ApprovalOutcome.APPROVED else ApprovalOutcome.DENIED)
    }

    fun cancelAll() {
        val target = synchronized(lock) {
            active?.second.also {
                active = null
                _pending.value = null
            }
        }
        target?.complete(ApprovalOutcome.DENIED)
        runCatching { manager.cancel(Notifications.ID_APPROVAL) }
    }
}
