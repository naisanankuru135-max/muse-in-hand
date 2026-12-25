// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.core.command

import gg.neighbor.musedive.core.DeviceProfile
import gg.neighbor.musedive.core.command.ActionResults.Companion.fail
import gg.neighbor.musedive.core.link.GadgetTools
import gg.neighbor.musedive.core.plan.PlanExecutor
import gg.neighbor.musedive.core.plan.PlanText
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive

/** Told when Muse starts and ends a command, for the working and finished cues. */
interface CommandListener {
    fun started(command: String) {}
    fun finished(command: String, ok: Boolean) {}

    object None : CommandListener
}

/**
 * Carries out Muse's `phone.*`, `camera.capture` and `device.health` calls on [phone], one at a time in arrival
 * order. `device.guide` is answered by the session itself.
 */
class PhoneDispatcher(
    private val phone: PhoneActions,
    private val clock: Clock,
    private val owner: () -> OwnerPolicy = { OwnerPolicy() },
    museConnected: () -> Boolean = { true },
    upload: suspend (ByteArray) -> String? = { null },
    private val listener: CommandListener = CommandListener.None,
    val trace: CommandTrace = CommandTrace(),
    private val deviceProfile: () -> DeviceProfile = { DeviceProfile() },
    private val approvalHandler: ApprovalHandler? = null,
    private val onAudit: (AuditEntry) -> Unit = {},
    private val epochNowMs: () -> Long = { System.currentTimeMillis() },
    private val appVersion: String = "",
    private val linkDiagnostics: LinkDiagnostics? = null,
) {
    private val gate = CommandGate()
    private val results = ActionResults(phone, clock, owner)
    private val actions = ActionCommands(phone, clock, results, owner)
    private val typing = TypeCommand(phone, clock, results, actions)
    private val screens = ScreenCommands(phone, results, owner, museConnected, upload, deviceProfile, trace, appVersion)
    @Volatile private var running: Deferred<JsonObject>? = null
    @Volatile private var stopping = false

    suspend fun handle(command: String, params: JsonObject): JsonObject {
        val profile = deviceProfile()
        if (command == "device.health") {
            yield()
            return withDeviceIdentity(
                screens.health(commandBusy = gate.isOccupied, linkDiagnostics = linkDiagnostics),
                profile,
            )
        }
        if (command !in GadgetTools.names) return withDeviceIdentity(fail("unknown command: $command"), profile)
        val parsed = Params(params)
        val arrived = clock.nowMs()
        val arrivedEpoch = epochNowMs()
        val argMeta = AuditSanitizer.argMeta(command, parsed)
        val ticket = gate.reserve(CommandLimits.queueLimitMs(GadgetTools.timeoutSeconds(command), command))
        yield()
        listener.started(command)
        if (!gate.enter(ticket)) {
            val fallbackStatus = PhoneStatus(foregroundPackage = phone.activePackage())
            val res = withDeviceIdentity(fail("another phone action is still running (queue timeout)"), profile)
            return done(command, arrived, arrivedEpoch, fallbackStatus, argMeta, null, profile, res)
        }
        var statusBefore = PhoneStatus(foregroundPackage = phone.activePackage())
        var approvalResult: String? = null
        val result = try {
            val policy = owner()
            val status = phone.deviceStatus()
            statusBefore = status
            val blocked = notAllowed(command, policy, status)
            if (blocked != null) {
                blocked
            } else {
                val needWake = !status.screenOn && policy.wakeScreenEnabled
                val woke = if (needWake) phone.wakeScreen() else true
                try {
                    if (!woke) {
                        fail("could not wake screen")
                    } else {
                        val liveStatus = if (needWake) phone.deviceStatus() else status
                        statusBefore = liveStatus
                        val needsTapSnap = command == "phone.tap" &&
                            approvalHandler != null &&
                            (policy.approval.confirmDangerWords || policy.approval.confirmProtectedApps)
                        val tapSnap = if (needsTapSnap) results.readable() else null
                        val approvalError = checkApproval(command, parsed, policy, liveStatus, tapSnap) { outcome ->
                            approvalResult = outcome.wire
                        }
                        approvalError ?: stoppable {
                            val timeoutMs = performTimeoutMs(command)
                            withTimeoutOrNull(timeoutMs) { perform(command, parsed, arrived, tapSnap) }
                                ?: fail("command timed out: $command")
                        }
                    }
                } finally {
                    if (needWake) phone.releaseWake()
                }
            }
        } finally {
            gate.leave()
        }
        val stamped = withDeviceIdentity(result, profile)
        return done(command, arrived, arrivedEpoch, statusBefore, argMeta, approvalResult, profile, stamped)
    }

    /** The owner pressed Stop: the running command ends and the waiting ones are dropped. */
    fun stopAll() {
        stopping = true
        gate.expireAll()
        running?.cancel()
    }

    /** Muse went away: what waits in line would run for no one. */
    fun museGone() = gate.expireAll()

    private suspend fun checkApproval(
        command: String,
        p: Params,
        policy: OwnerPolicy,
        status: PhoneStatus,
        preReadTapSnapshot: ScreenSnapshot?,
        onOutcome: (ApprovalOutcome) -> Unit,
    ): JsonObject? {
        val handler = approvalHandler ?: return null
        val snap = if (command == "phone.tap") preReadTapSnapshot else null
        val req = ApprovalChecker.evaluate(
            command = command,
            params = p,
            snapshot = snap,
            activePackage = status.foregroundPackage ?: phone.activePackage(),
            activeAppName = status.foregroundAppName,
            policy = policy,
            nowMs = epochNowMs(),
            id = UUID.randomUUID().toString(),
        ) ?: return null
        val outcome = handler.request(req)
        onOutcome(outcome)
        return when (outcome) {
            ApprovalOutcome.APPROVED -> null
            ApprovalOutcome.DENIED -> fail("action denied by the owner")
            ApprovalOutcome.TIMED_OUT -> fail("action confirmation timed out (auto-denied)")
        }
    }

    private fun done(
        command: String,
        arrived: Long,
        arrivedEpoch: Long,
        statusBefore: PhoneStatus,
        argMeta: String,
        approval: String?,
        profile: DeviceProfile,
        result: JsonObject,
    ): JsonObject {
        val ok = result["ok"]?.jsonPrimitive?.boolean == true
        val error = (result["error"] as? JsonPrimitive)?.content
        val code = CommandTrace.code(if (ok) null else error)
        val durationMs = (clock.nowMs() - arrived).coerceAtLeast(0L)
        val enrichedArgMeta = if (!ok) appendDiagnosticMeta(argMeta, result) else argMeta
        trace.note(CommandTrace.Entry(command, ok, code, durationMs, arrived))
        onAudit(
            AuditEntry(
                atEpochMs = arrivedEpoch,
                deviceName = profile.displayName,
                packageName = statusBefore.foregroundPackage ?: phone.activePackage(),
                appName = statusBefore.foregroundAppName,
                command = command,
                argMeta = enrichedArgMeta,
                ok = ok,
                errorCode = if (ok) null else code,
                approval = approval,
                durationMs = durationMs,
            ),
        )
        listener.finished(command, ok)
        return result
    }

    private fun appendDiagnosticMeta(argMeta: String, result: JsonObject): String {
        val payload = result["payload"] as? JsonObject ?: return argMeta
        val count = (payload["screen_items"] as? JsonPrimitive)?.content?.toIntOrNull() ?: return argMeta
        val extras = mutableListOf("items=$count")
        val near = (payload["nearby_candidates"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content?.takeIf(String::isNotBlank) }
            ?.take(4)
            .orEmpty()
        if (near.isNotEmpty()) {
            extras += "near=${near.joinToString("/") { it.take(20) }}"
        }
        return "$argMeta [${extras.joinToString(",")}]"
    }

    private fun performTimeoutMs(command: String): Long =
        if (command == "phone.run") RUN_TIMEOUT_MS else COMMAND_TIMEOUT_MS

    private fun notAllowed(command: String, policy: OwnerPolicy, status: PhoneStatus): JsonObject? {
        if (!phone.readiness().accessibility) return fail(NOT_READY)
        if (policy.paused) return fail("paused by the owner")
        if (policy.readOnly && command !in READ_ONLY_ALLOWED) return fail(READ_ONLY)
        if (status.locked) return fail(LOCKED)
        if (!status.screenOn && !policy.wakeScreenEnabled) return fail(SCREEN_OFF)
        // Leaving a blocked app is allowed; its screen is still never read (ActionResults.readable).
        val leaves = command == "phone.home" || command == "phone.back" || command == "phone.open"
        if (!leaves && policy.blocksAny(phone.visiblePackages())) return fail(ActionCommands.BLOCKED)
        return null
    }

    private fun withDeviceIdentity(result: JsonObject, profile: DeviceProfile): JsonObject {
        val existing = (result["payload"] as? JsonObject).orEmpty()
        val payload = LinkedHashMap(existing)
        payload["device_name"] = JsonPrimitive(profile.displayName)
        payload["device_model"] = JsonPrimitive(profile.modelName)
        return JsonObject(result + ("payload" to JsonObject(payload)))
    }

    private suspend fun stoppable(work: suspend () -> JsonObject): JsonObject = coroutineScope {
        stopping = false
        val job = async { work() }
        running = job
        try {
            job.await()
        } catch (e: CancellationException) {
            if (!currentCoroutineContext().isActive || !stopping) throw e
            fail("stopped by the owner")
        } finally {
            running = null
        }
    }

    private suspend fun perform(command: String, p: Params, arrived: Long, preReadTapSnapshot: ScreenSnapshot? = null): JsonObject = when (command) {
        "phone.screen" -> screens.screen(p)
        "camera.capture" -> screens.capture(p)
        "phone.tap" -> actions.tap(p, preRead = preReadTapSnapshot)
        "phone.type" -> typing.run(p)
        "phone.key" -> actions.key(p)
        "phone.swipe" -> actions.swipe(p)
        "phone.pinch" -> actions.pinch(p)
        "phone.notifications" -> actions.notifications(p)
        "phone.back" -> actions.back()
        "phone.home" -> actions.home()
        "phone.open" -> actions.open(p)
        "phone.run" -> runPlan(p, arrived)
        else -> fail("unknown command: $command")
    }

    private suspend fun runPlan(p: Params, arrived: Long): JsonObject {
        val text = p.string("plan") ?: return fail("phone.run requires plan")
        val plan = try {
            PlanText.parse(text)
        } catch (e: PlanText.ParseError) {
            return fail("invalid plan: ${e.message}")
        }
        val limit = CommandLimits.planLimitMs(GadgetTools.timeoutSeconds("phone.run") ?: 120.0, clock.nowMs() - arrived)
        val start = clock.nowMs()
        val executor = PlanExecutor(phone, clock, owner)
        val report = try {
            executor.run(plan, start + limit)
        } catch (e: CancellationException) {
            executor.cancel()
            throw e
        }
        val fields = mapOf(
            "outcome" to JsonPrimitive(report.outcome.wire),
            "reason" to JsonPrimitive(report.reason.wire),
            "failed_step" to (report.failedStep?.let { JsonPrimitive(it) } ?: JsonNull),
        )
        return results.finish(start, null, fields, verified = report.outcome.wire == "verified",
            error = report.failureText(plan.steps.size))
    }

    companion object {
        const val NOT_READY = "Android not ready: turn on Muse in Hand in Settings > Accessibility"
        const val READ_ONLY = "read-only mode is enabled by the owner"
        const val LOCKED = "device is locked: unlock the phone first"
        const val SCREEN_OFF = "screen is off (wake-screen is disabled in settings)"
        const val COMMAND_TIMEOUT_MS = 30_000L
        const val RUN_TIMEOUT_MS = 115_000L
        val READ_ONLY_ALLOWED = setOf("phone.screen", "camera.capture", "phone.notifications")
    }
}
