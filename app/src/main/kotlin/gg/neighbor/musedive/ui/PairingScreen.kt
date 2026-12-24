// Copyright 2026 notef
// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import gg.neighbor.musedive.R
import gg.neighbor.musedive.core.pairing.PairingStart
import gg.neighbor.musedive.pairing.BlePairingPeripheral
import gg.neighbor.musedive.ui.theme.Key
import gg.neighbor.musedive.ui.theme.PageColumn
import gg.neighbor.musedive.ui.theme.PageTop
import gg.neighbor.musedive.ui.theme.SectionHeading
import gg.neighbor.musedive.ui.theme.Signal
import gg.neighbor.musedive.ui.theme.Space

private const val SDK_PAGE = "https://gadgets.muse.ai/settings/sdk-tokens"

@Composable
fun PairingScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var token by remember { mutableStateOf("") }
    var peripheral by remember { mutableStateOf<BlePairingPeripheral?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current

    DisposableEffect(Unit) { onDispose { peripheral?.stop() } }
    BackHandler { onBack() }

    fun start(afterRequest: Boolean, request: (Array<String>) -> Unit) {
        focus.clearFocus()
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
                .filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        } else emptyList()
        when (PairingStart.decide(token, needed.isEmpty(), afterRequest)) {
            PairingStart.INVALID -> problem = resources.getString(R.string.pair_ble_token_invalid)
            PairingStart.DENIED -> problem = resources.getString(R.string.pair_ble_permission)
            PairingStart.REQUEST -> request(needed.toTypedArray())
            PairingStart.START -> {
                problem = null
                peripheral?.stop()
                val next = BlePairingPeripheral(context, token.trim())
                peripheral = next
                try {
                    next.start()
                    if (next.state.value !is BlePairingPeripheral.State.Failed) token = ""
                } catch (_: SecurityException) {
                    next.stop()
                    problem = resources.getString(R.string.pair_ble_permission)
                }
            }
        }
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        start(afterRequest = true) {}
    }

    PageColumn {
        PageTop(stringResource(R.string.pair_title), onBack)
        SectionHeading("01", stringResource(R.string.pair_ble_title))
        val current = peripheral
        val state = current?.state?.collectAsState()?.value
        if (current == null || state is BlePairingPeripheral.State.Failed || state is BlePairingPeripheral.State.Idle) {
            Text(stringResource(R.string.pair_ble_body))
            Key(
                modifier = Modifier.fillMaxWidth().padding(top = Space.l),
                onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SDK_PAGE)))
                    } catch (_: ActivityNotFoundException) {
                        problem = SDK_PAGE
                    }
                },
            ) { Text(stringResource(R.string.pair_sdk_open)) }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = Space.s)) }
            OutlinedTextField(
                value = token,
                onValueChange = { token = it; problem = null },
                label = { Text(stringResource(R.string.pair_ble_token)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth().padding(top = Space.m),
            )
            Key(
                fill = Signal.hero,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                onClick = {
                    if (token.isBlank()) {
                        val pasted = try {
                            val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                            PairingStart.pasted(clip?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.text)
                        } catch (_: SecurityException) {
                            null
                        }
                        if (pasted == null) {
                            problem = resources.getString(R.string.pair_ble_token_invalid)
                            return@Key
                        }
                        token = pasted
                    }
                    start(afterRequest = false) { permissions.launch(it) }
                },
            ) {
                Text(stringResource(if (token.isBlank()) R.string.pair_ble_paste else R.string.pair_ble_start))
            }
        } else if (state !is BlePairingPeripheral.State.Paired) {
            Key(modifier = Modifier.padding(top = 8.dp), onClick = { current.stop() }) {
                Text(stringResource(R.string.pair_ble_stop))
            }
        }
        val line = when (state) {
            BlePairingPeripheral.State.Advertising -> stringResource(R.string.pair_ble_waiting)
            BlePairingPeripheral.State.Connected -> stringResource(R.string.pair_ble_connected)
            is BlePairingPeripheral.State.Paired -> stringResource(R.string.pair_ok, state.vmName)
            is BlePairingPeripheral.State.Failed -> if (problem == null) stringResource(R.string.pair_ble_failed, state.reason) else null
            else -> null
        }
        line?.let { Text(it, Modifier.padding(top = 8.dp)) }
    }
}
