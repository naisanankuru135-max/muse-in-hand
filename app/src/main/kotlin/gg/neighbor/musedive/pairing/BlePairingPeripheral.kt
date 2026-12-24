// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0
// Modified for Muse in Hand. See NOTICE and THIRD_PARTY_NOTICES.md.

package gg.neighbor.musedive.pairing

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import gg.neighbor.musedive.BuildConfig
import gg.neighbor.musedive.core.muse.MuseBleConstants
import gg.neighbor.musedive.core.muse.MusePairingRecord
import gg.neighbor.musedive.core.muse.MusePairingSession
import gg.neighbor.musedive.core.pairing.PairingCheck
import gg.neighbor.musedive.core.pairing.PairingResponder
import gg.neighbor.musedive.link.MuseClient
import gg.neighbor.musedive.link.MuseLinkService
import gg.neighbor.musedive.link.OkHttpMuseHttp
import gg.neighbor.musedive.museDive
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * This phone as a Muse gadget over Bluetooth, for a Muse app on another device (DESIGN.md 10.2): the SDK's setup
 * service as a GATT server, with all message handling in core's [PairingResponder].
 */
@SuppressLint("MissingPermission")
class BlePairingPeripheral(private val context: Context, sdkToken: String) {
    enum class Stage {
        CONNECTED,
        HANDSHAKE,
        PROVISIONING,
        FINALIZING,
    }

    sealed class State {
        data object Idle : State()
        data object Advertising : State()
        data class Connected(val stage: Stage = Stage.CONNECTED) : State()
        data class Paired(val vmName: String) : State()
        data class Failed(val reason: String) : State()
    }

    val state = MutableStateFlow<State>(State.Idle)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val manager = context.getSystemService(BluetoothManager::class.java)
    private val responder = PairingResponder(PairingResponder.newSession(sdkToken.trim(), BuildConfig.VERSION_NAME), sdkToken.trim())
    private val lock = Any()
    private val peerGate = BlePeerGate()
    private var server: BluetoothGattServer? = null
    private var tx: BluetoothGattCharacteristic? = null
    private var device: BluetoothDevice? = null
    private var mtu = DEFAULT_MTU
    private val queue = ArrayDeque<ByteArray>()
    private var sending = false
    private var notifyRetries = 0
    private var stopped = false
    private var advertisingStarted = false
    private val prepared = ByteArrayOutputStream()

    private val advertising = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            state.value = State.Failed("advertise_$errorCode")
        }
    }

    fun start() {
        val adapter = manager?.adapter
        val advertiser = adapter?.bluetoothLeAdvertiser
        if (adapter == null || !adapter.isEnabled || advertiser == null) {
            state.value = State.Failed("bluetooth_unavailable")
            return
        }
        val gatt = manager.openGattServer(context, callback) ?: return run { state.value = State.Failed("gatt_unavailable") }
        synchronized(lock) {
            server = gatt
            stopped = false
            advertisingStarted = false
            peerGate.reset()
        }
        state.value = State.Advertising
        if (!gatt.addService(setupService())) {
            stop(State.Failed("gatt_service_failed"))
            return
        }
        scope.launch {
            delay(TIMEOUT_MS)
            if (state.value !is State.Paired) stop(State.Failed("timeout"))
        }
    }

    private fun startAdvertisingIfNeeded() {
        val adapter = manager?.adapter
        val advertiser = adapter?.bluetoothLeAdvertiser
        val shouldStart = synchronized(lock) {
            if (stopped || advertisingStarted) {
                false
            } else {
                advertisingStarted = true
                true
            }
        }
        if (!shouldStart) return
        if (adapter == null || !adapter.isEnabled || advertiser == null) {
            stop(State.Failed("bluetooth_unavailable"))
            return
        }
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setConnectable(true)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder().addServiceUuid(ParcelUuid(SERVICE_UUID)).build()
        val name = adapter.name.orEmpty()
        val response = AdvertiseData.Builder().setIncludeDeviceName(name.toByteArray().size <= MAX_NAME_BYTES).build()
        advertiser.startAdvertising(settings, data, response, advertising)
    }

    fun stop(final: State = State.Idle) {
        synchronized(lock) {
            stopped = true
            device = null
            queue.clear()
            sending = false
            notifyRetries = 0
            prepared.reset()
            peerGate.reset()
        }
        runCatching { manager?.adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertising) }
        runCatching { server?.close() }
        server = null
        if (state.value !is State.Paired) state.value = final
        scope.cancel()
    }

    private fun setupService(): BluetoothGattService {
        val service = BluetoothGattService(SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val rx = BluetoothGattCharacteristic(
            RX_CHAR_UUID,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE,
        )
        val notify = BluetoothGattCharacteristic(
            TX_CHAR_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        notify.addDescriptor(BluetoothGattDescriptor(CCCD, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
        service.addCharacteristic(rx)
        service.addCharacteristic(notify)
        tx = notify
        return service
    }

    private fun engagePeer(dev: BluetoothDevice) {
        synchronized(lock) {
            if (peerGate.onServiceActivity(dev.address) == BlePeerGate.ActivityResult.REPLACED) {
                queue.clear()
                sending = false
                notifyRetries = 0
                prepared.reset()
                responder.disconnected()
            }
            device = dev
        }
        if (state.value is State.Advertising) state.value = State.Connected(Stage.CONNECTED)
    }

    private val callback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            if (service.uuid != SERVICE_UUID) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                startAdvertisingIfNeeded()
            } else {
                stop(State.Failed("gatt_service_$status"))
            }
        }

        override fun onConnectionStateChange(dev: BluetoothDevice, status: Int, newState: Int) {
            if (newState == BluetoothGatt.STATE_CONNECTED) {
                val accepted = synchronized(lock) {
                    if (stopped) {
                        false
                    } else if (peerGate.onConnected(dev.address)) {
                        device = dev
                        true
                    } else {
                        false
                    }
                }
                if (accepted && state.value is State.Advertising) state.value = State.Connected(Stage.CONNECTED)
            } else if (newState == BluetoothGatt.STATE_DISCONNECTED) {
                val matched = synchronized(lock) {
                    if (!peerGate.onDisconnected(dev.address)) {
                        false
                    } else {
                        device = null
                        queue.clear()
                        sending = false
                        notifyRetries = 0
                        prepared.reset()
                        responder.disconnected()
                        true
                    }
                }
                if (matched && state.value is State.Connected) state.value = State.Advertising
            }
        }

        override fun onMtuChanged(dev: BluetoothDevice, newMtu: Int) {
            synchronized(lock) {
                if (peerGate.peerAddress == dev.address) {
                    mtu = newMtu.coerceAtMost(MAX_MTU)
                }
            }
        }

        override fun onCharacteristicWriteRequest(
            dev: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            if (characteristic.uuid != RX_CHAR_UUID) {
                if (responseNeeded) server?.sendResponse(dev, requestId, BluetoothGatt.GATT_WRITE_NOT_PERMITTED, offset, null)
                return
            }
            val bytes = value ?: ByteArray(0)
            if (responseNeeded) server?.sendResponse(dev, requestId, BluetoothGatt.GATT_SUCCESS, offset, bytes)
            engagePeer(dev)
            if (preparedWrite) synchronized(lock) { prepared.write(bytes) } else receive(bytes)
        }

        override fun onExecuteWrite(dev: BluetoothDevice, requestId: Int, execute: Boolean) {
            server?.sendResponse(dev, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
            engagePeer(dev)
            val whole = synchronized(lock) { prepared.toByteArray().also { prepared.reset() } }
            if (execute && whole.isNotEmpty()) receive(whole)
        }

        override fun onDescriptorWriteRequest(
            dev: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            if (responseNeeded) server?.sendResponse(dev, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            if (descriptor.uuid == CCCD && descriptor.characteristic?.uuid == TX_CHAR_UUID) {
                engagePeer(dev)
                pump()
            }
        }

        override fun onCharacteristicReadRequest(dev: BluetoothDevice, requestId: Int, offset: Int, characteristic: BluetoothGattCharacteristic) {
            server?.sendResponse(dev, requestId, BluetoothGatt.GATT_SUCCESS, offset, ByteArray(0))
        }

        override fun onNotificationSent(dev: BluetoothDevice, status: Int) {
            synchronized(lock) {
                sending = false
                notifyRetries = 0
            }
            pump()
        }
    }

    private fun receive(write: ByteArray) {
        val (step, sessionState) = synchronized(lock) {
            responder.receive(write) to responder.session.state
        }
        val current = state.value
        if (step.provisioned != null) {
            state.value = State.Connected(Stage.PROVISIONING)
        } else if (sessionState != MusePairingSession.State.IDLE &&
            (current is State.Advertising || (current is State.Connected && current.stage == Stage.CONNECTED))
        ) {
            state.value = State.Connected(Stage.HANDSHAKE)
        }
        send(step.outgoing)
        step.provisioned?.let(::provisioned)
    }

    private fun provisioned(record: MusePairingRecord) = scope.launch {
        if (state.value !is State.Paired) state.value = State.Connected(Stage.PROVISIONING)
        val lastNetError = AtomicReference<String?>(null)
        val http = PairingCheck.retryReads(
            OkHttpMuseHttp(
                client = MuseClient.pairingOkHttp,
                onNetworkError = { err -> lastNetError.set(err.javaClass.simpleName) },
            ),
        )
        try {
            val checked = withTimeoutOrNull(VERIFY_TIMEOUT_MS) {
                PairingCheck.verify(record, BuildConfig.VERSION_NAME, http)
            }
            when (checked) {
                is PairingCheck.Result.Ok -> {
                    val saved = runCatching { context.museDive.pairing.save(checked.record) }.isSuccess
                    if (saved) {
                        state.value = State.Connected(Stage.FINALIZING)
                        send(synchronized(lock) { responder.verified(true) })
                        val link = MuseLinkService.instance
                        if (link != null) {
                            link.restartLink()
                        } else if (context.museDive.prefs.agreed.value) {
                            MuseLinkService.start(context, withMicrophone = true)
                        }
                        state.value = State.Paired(checked.vmName)
                        waitForFlush()
                        delay(POST_FLUSH_MS)
                        stop()
                    } else {
                        send(synchronized(lock) { responder.storageFailed() })
                        waitForFlush(ERROR_LINGER_MS)
                        stop(State.Failed("storage_failed"))
                    }
                }
                is PairingCheck.Result.AuthFailed -> {
                    checked.rotated?.let { runCatching { context.museDive.pairing.save(it) } }
                    send(synchronized(lock) { responder.verified(false) })
                    waitForFlush(ERROR_LINGER_MS)
                    val detail = checked.detail.ifEmpty { "unknown" }
                    stop(State.Failed("muse_auth_$detail"))
                }
                is PairingCheck.Result.NoNetwork -> {
                    checked.rotated?.let { runCatching { context.museDive.pairing.save(it) } }
                    send(synchronized(lock) { responder.verified(false) })
                    waitForFlush(ERROR_LINGER_MS)
                    val err = lastNetError.get()
                    val detail = listOfNotNull(checked.detail.ifEmpty { null }, err).joinToString("_").ifEmpty { "network" }
                    stop(State.Failed("muse_network_$detail"))
                }
                null -> {
                    send(synchronized(lock) { responder.verified(false) })
                    waitForFlush(ERROR_LINGER_MS)
                    stop(State.Failed("muse_check_timeout"))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            send(synchronized(lock) { responder.verified(false) })
            waitForFlush(ERROR_LINGER_MS)
            stop(State.Failed("verify_${e.javaClass.simpleName}"))
        }
    }

    private suspend fun waitForFlush(maxMs: Long = LINGER_MS) {
        var waited = 0L
        while (waited < maxMs) {
            val busy = synchronized(lock) { !stopped && (queue.isNotEmpty() || sending) }
            if (!busy) break
            delay(FLUSH_POLL_MS)
            waited += FLUSH_POLL_MS
        }
    }

    private fun send(messages: List<PairingResponder.Outgoing>) {
        synchronized(lock) { messages.forEach { queue.addAll(it.packets(mtu)) } }
        pump()
    }

    /** One notification at a time; the next goes out from onNotificationSent. */
    private fun pump() {
        val (dev, packet, characteristic) = synchronized(lock) {
            if (stopped || sending) return
            val d = device ?: return
            val c = tx ?: return
            val p = queue.removeFirstOrNull() ?: return
            sending = true
            Triple(d, p, c)
        }
        val gatt = server ?: return
        val queued = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.notifyCharacteristicChanged(dev, characteristic, false, packet) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                characteristic.value = packet
                @Suppress("DEPRECATION")
                gatt.notifyCharacteristicChanged(dev, characteristic, false)
            }
        }.getOrDefault(false)
        if (queued) {
            synchronized(lock) { notifyRetries = 0 }
        } else {
            val shouldRetry = synchronized(lock) {
                sending = false
                if (!stopped && device?.address == dev.address && notifyRetries < MAX_NOTIFY_RETRIES) {
                    notifyRetries++
                    queue.addFirst(packet)
                    true
                } else {
                    notifyRetries = 0
                    false
                }
            }
            if (shouldRetry) {
                scope.launch {
                    delay(NOTIFY_RETRY_MS)
                    pump()
                }
            }
        }
    }

    private companion object {
        val SERVICE_UUID: UUID = UUID.fromString(MuseBleConstants.SERVICE_UUID)
        val RX_CHAR_UUID: UUID = UUID.fromString(MuseBleConstants.RX_UUID)
        val TX_CHAR_UUID: UUID = UUID.fromString(MuseBleConstants.TX_UUID)
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val DEFAULT_MTU = 23
        /** The Mac script's cap; larger MTUs gain nothing for these short messages. */
        const val MAX_MTU = 185
        /** A legacy scan response holds 31 bytes; the name field takes 2 of them. */
        const val MAX_NAME_BYTES = 29
        const val TIMEOUT_MS = 10 * 60 * 1000L
        /** Waits for pending TX notifications before tearing down the GATT server. */
        const val LINGER_MS = 5_000L
        const val ERROR_LINGER_MS = 1_500L
        const val VERIFY_TIMEOUT_MS = 20_000L
        const val FLUSH_POLL_MS = 100L
        /** Keeps the server open briefly after flush so the Muse app processes auth_ok. */
        const val POST_FLUSH_MS = 1_500L
        const val MAX_NOTIFY_RETRIES = 10
        const val NOTIFY_RETRY_MS = 60L
    }
}
