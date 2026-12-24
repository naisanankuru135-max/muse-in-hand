// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.link

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import gg.neighbor.musedive.AppStatus
import gg.neighbor.musedive.BuildConfig
import gg.neighbor.musedive.a11y.AccessibilityPhone
import gg.neighbor.musedive.a11y.AndroidClock
import gg.neighbor.musedive.core.command.AuditEntry
import gg.neighbor.musedive.core.command.OwnerPolicy
import gg.neighbor.musedive.core.command.PhoneDispatcher
import gg.neighbor.musedive.core.link.DefaultNetwork
import gg.neighbor.musedive.core.link.GadgetConnection
import gg.neighbor.musedive.core.link.LinkState
import gg.neighbor.musedive.cue.Notifications
import gg.neighbor.musedive.cue.WorkNotifier
import gg.neighbor.musedive.museDive
import gg.neighbor.musedive.system.DeviceStatusReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Holds the gadget link to the owner's Muse while the owner has pressed Start (DESIGN.md 12): the connection with
 * reconnection, the command dispatcher, the talk controller and the working/finished cues.
 */
class MuseLinkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val app by lazy { museDive }
    private lateinit var work: WorkNotifier
    private lateinit var dispatcher: PhoneDispatcher
    private val statusReader by lazy { DeviceStatusReader(this, app.prefs) }
    @Volatile private var wasConnected = false
    @Volatile private var connection: GadgetConnection? = null
    private var linkJob: Job? = null
    private var notificationJob: Job? = null
    private val defaultNetwork = DefaultNetwork()
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (defaultNetwork.available(network.networkHandle)) connection?.networkChanged()
            else connection?.reconnectNow()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        work = WorkNotifier(this)
        dispatcher = PhoneDispatcher(
            phone = AccessibilityPhone(this),
            clock = AndroidClock,
            owner = ::ownerPolicy,
            museConnected = { connection?.session?.isRegistered == true },
            upload = ::upload,
            listener = work,
            trace = app.status.trace,
            deviceProfile = { app.prefs.deviceProfile.value },
            approvalHandler = app.approvals,
            onAudit = { app.auditLog.append(it) },
            appVersion = BuildConfig.VERSION_NAME,
            linkDiagnostics = app.linkDiagnostics,
        )
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network)
        // However the owner pauses (the Home switch, the notification, withdrawing consent), what runs stops at once.
        scope.launch {
            combine(app.prefs.policy, app.prefs.agreed) { policy, agreed -> policy.paused || !agreed }
                .distinctUntilChanged()
                .collect { paused -> if (paused) dispatcher.stopAll() }
        }
        scope.launch {
            while (isActive) {
                work.tick()
                delay(TICK_MS)
            }
        }
        instance = this
        running.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> app.prefs.setPaused(true).also {
                app.approvals.cancelAll()
                dispatcher.stopAll()
            }
            ACTION_RESUME -> app.prefs.setPaused(false)
            ACTION_APPROVE -> {
                intent.getStringExtra(EXTRA_REQUEST_ID)?.let { app.approvals.respond(it, approved = true) }
            }
            ACTION_DENY -> {
                intent.getStringExtra(EXTRA_REQUEST_ID)?.let { app.approvals.respond(it, approved = false) }
            }
            ACTION_STOP_WORK -> {
                app.approvals.cancelAll()
                dispatcher.stopAll()
                work.stopped()
            }
            ACTION_QUIT -> {
                app.prefs.shouldRun = false
                stopSelf()
            }
            else -> {
                if (!promote(intent?.getBooleanExtra(EXTRA_MIC, false) == true)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                app.prefs.shouldRun = true
                followStatusInNotification()
                ensureLink()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        recordDisconnect("service_destroyed")
        instance = null
        running.value = false
        micServiceActive.value = false
        foregroundServiceType.value = "stopped"
        app.linkDiagnostics.noteServiceState("stopped", false)
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network) }
        app.approvals.cancelAll()
        dispatcher.stopAll()
        scope.cancel()
        app.status.link.value = AppStatus.Link.Off
        getSystemService(NotificationManager::class.java).cancel(Notifications.ID_WORK)
        super.onDestroy()
    }

    /** Starts the link again with a newly imported pairing. */
    fun restartLink() {
        val old = linkJob
        linkJob = scope.launch {
            old?.cancelAndJoin()
            linkLoop()
        }
    }

    // Started only after startForeground: its notification would otherwise overwrite a newer one posted from here.
    private fun followStatusInNotification() {
        if (notificationJob != null) return
        notificationJob = scope.launch {
            combine(app.status.link, app.prefs.policy, app.prefs.deviceProfile) { link, policy, profile ->
                Triple(link, policy.paused, profile.displayName)
            }.collect { (link, paused, deviceName) ->
                getSystemService(NotificationManager::class.java)
                    .notify(Notifications.ID_LINK, Notifications.link(this@MuseLinkService, link, paused, deviceName))
            }
        }
    }

    private fun ensureLink() {
        if (linkJob?.isActive == true) return
        linkJob = scope.launch { linkLoop() }
    }

    private suspend fun linkLoop() {
        while (true) {
            val record = app.pairing.load()
            if (record == null) {
                app.status.link.value = AppStatus.Link.NotPaired
                // Still "paired" after a failed load means the Keystore had a transient error: try again shortly.
                if (app.pairing.paired.value) delay(LOAD_RETRY_MS) else app.pairing.paired.first { it }
                continue
            }
            val current = GadgetConnection(
                record = record,
                http = OkHttpMuseHttp(),
                sockets = OkHttpSockets(),
                appVersion = BuildConfig.VERSION_NAME,
                onInvoke = dispatcher::handle,
                onState = ::onLinkState,
                onRecordChanged = app.pairing::save,
                displayName = { app.prefs.deviceProfile.value.displayName },
            )
            connection = current
            try {
                current.run()
            } finally {
                connection = null
                dispatcher.museGone()
            }
            // Muse forgot this gadget, or its tokens can no longer be refreshed: the owner has to pair again.
            recordDisconnect("pair_again")
            app.pairing.clear()
            app.status.link.value = AppStatus.Link.PairAgain
            app.pairing.paired.first { it }
        }
    }

    private fun onLinkState(state: LinkState) {
        val now = System.currentTimeMillis()
        when (state) {
            LinkState.Connected -> {
                if (!wasConnected) {
                    wasConnected = true
                    app.linkDiagnostics.noteConnected(now)
                    val s = runCatching { statusReader.read(null) }.getOrNull()
                    app.auditLog.append(
                        AuditEntry(
                            atEpochMs = now,
                            deviceName = app.prefs.deviceProfile.value.displayName,
                            packageName = null,
                            appName = null,
                            command = "link.connected",
                            argMeta = "screenOn=${s?.screenOn},battery=${s?.batteryPercent}",
                            ok = true,
                            errorCode = null,
                            durationMs = 0L,
                        ),
                    )
                }
            }
            is LinkState.Retrying -> recordDisconnect(state.reason)
            else -> if (wasConnected) recordDisconnect("reconnecting")
        }
        app.status.link.value = when (state) {
            LinkState.Connected -> AppStatus.Link.Ready
            is LinkState.Retrying -> AppStatus.Link.Retrying(state.reason)
            else -> AppStatus.Link.Connecting
        }
        if (state != LinkState.Connected) dispatcher.museGone()
    }

    private fun recordDisconnect(reason: String) {
        val now = System.currentTimeMillis()
        val prevCmd = app.status.trace.entries.value.firstOrNull()?.command
        wasConnected = false
        app.linkDiagnostics.noteDisconnected(now, reason, prevCmd)
        val s = runCatching { statusReader.read(null) }.getOrNull()
        val meta = buildString {
            append("screenOn=${s?.screenOn},battery=${s?.batteryPercent}")
            if (prevCmd != null) append(",prev=$prevCmd")
            s?.lastProcessExitReason?.let { append(",exit=$it") }
        }
        app.auditLog.append(
            AuditEntry(
                atEpochMs = now,
                deviceName = app.prefs.deviceProfile.value.displayName,
                packageName = null,
                appName = null,
                command = "link.disconnected",
                argMeta = meta,
                ok = false,
                errorCode = reason,
                durationMs = 0L,
            ),
        )
    }

    /**
     * What Muse may do now. Without the owner's consent it may do nothing. A release build also treats MuseDive
     * itself as blocked, so Muse cannot change these settings; debug builds keep their test screen in this package.
     */
    private fun ownerPolicy(): OwnerPolicy {
        val policy = app.prefs.policy.value
        val own = if (BuildConfig.DEBUG) emptySet() else setOf(packageName)
        return policy.copy(paused = policy.paused || !app.prefs.agreed.value, blockedPackages = policy.blockedPackages + own)
    }

    private suspend fun upload(jpeg: ByteArray): String? {
        val session = connection?.session ?: return null
        val path = app.prefs.deviceProfile.value.screenUploadPath()
        return if (session.uploadFile(path, jpeg, path.substringAfterLast('/'), "image/jpeg")) path else null
    }

    /**
     * Starts the foreground service with `specialUse|microphone` only when started visibly with `RECORD_AUDIO`
     * granted (matching upstream v0.1.2 keep-alive behavior; audio is never recorded just to keep the link alive).
     * Falls back to `specialUse` alone on background starts, missing permission, or `SecurityException`.
     */
    private fun promote(withMic: Boolean): Boolean {
        val notification = Notifications.link(
            this,
            app.status.link.value,
            app.prefs.policy.value.paused,
            app.prefs.deviceProfile.value.displayName,
        )
        val micAllowed = withMic && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        return try {
            val activeMic: Boolean
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(Notifications.ID_LINK, notification)
                activeMic = micAllowed
            } else {
                val special = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                activeMic = if (micAllowed) {
                    try {
                        startForeground(Notifications.ID_LINK, notification, special or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                        true
                    } catch (_: SecurityException) {
                        startForeground(Notifications.ID_LINK, notification, special)
                        false
                    }
                } else {
                    startForeground(Notifications.ID_LINK, notification, special)
                    false
                }
            }
            val typeLabel = if (activeMic) "special_use+microphone" else "special_use"
            micServiceActive.value = activeMic
            foregroundServiceType.value = typeLabel
            app.linkDiagnostics.noteServiceState(typeLabel, activeMic)
            true
        } catch (e: IllegalStateException) {
            // Android 12+ refuses a foreground start from the background (e.g. a sticky restart).
            false
        }
    }

    companion object {
        const val ACTION_START = "gg.neighbor.musedive.START"
        const val ACTION_PAUSE = "gg.neighbor.musedive.PAUSE"
        const val ACTION_RESUME = "gg.neighbor.musedive.RESUME"
        const val ACTION_STOP_WORK = "gg.neighbor.musedive.STOP_WORK"
        const val ACTION_QUIT = "gg.neighbor.musedive.QUIT"
        const val ACTION_APPROVE = "gg.neighbor.musedive.APPROVE"
        const val ACTION_DENY = "gg.neighbor.musedive.DENY"
        const val EXTRA_REQUEST_ID = "request_id"
        private const val EXTRA_MIC = "microphone"
        private const val TICK_MS = 500L
        private const val LOAD_RETRY_MS = 5_000L

        val running = MutableStateFlow(false)
        val micServiceActive = MutableStateFlow(false)
        val foregroundServiceType = MutableStateFlow("stopped")
        @Volatile var instance: MuseLinkService? = null
            private set

        /** False when Android refuses a foreground start from the background (Android 12+). */
        fun start(context: Context, withMicrophone: Boolean = false): Boolean {
            val intent = Intent(context, MuseLinkService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_MIC, withMicrophone)
            return runCatching { context.startForegroundService(intent) }.isSuccess
        }

        fun pendingAction(context: Context, action: String): PendingIntent = PendingIntent.getService(
            context, action.hashCode(), Intent(context, MuseLinkService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun quit(context: Context) {
            context.startService(Intent(context, MuseLinkService::class.java).setAction(ACTION_QUIT))
        }
    }
}
