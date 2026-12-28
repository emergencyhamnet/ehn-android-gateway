package org.emergencyham.androidgateway

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreConfiguration
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreService
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreState
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreGroupKeyStatus
import org.emergencyham.androidgateway.settings.StationSettings

@Composable
internal fun MeshCoreGroupKeyPanel(
    state: MeshCoreState,
    settings: StationSettings,
    onLoad: suspend (String) -> String = MeshCoreService::currentGroupKey,
    onSave: (suspend (String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = settings.meshCoreExpectedGroupKey
    val selectedSaved = saved?.takeIf {
        it.channelIndex == settings.meshCoreGroupChannelIndex &&
            it.channelName.equals(settings.defaultGroup, ignoreCase = true)
    }
    var key by remember(saved?.encode(), settings.meshCoreGroupChannelIndex, settings.defaultGroup) {
        mutableStateOf(selectedSaved?.keyBase64().orEmpty())
    }
    var status by remember { mutableStateOf("") }
    Column {
        Text("Private group channel", style = MaterialTheme.typography.titleMedium)
        Text(meshCoreGroupKeyStatusText(state.groupKeyStatus))
        state.groupKeyImportError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        settings.meshCoreExpectedGroupKeyError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(enabled = state.phase == "VERIFIED" && state.channelsComplete &&
            settings.meshCoreGroupChannelIndex != null, onClick = {
            scope.launch {
                val result = runCatching { onLoad(state.verificationId) }
                result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                result.fold(
                    onSuccess = { key = it; status = "Node key loaded for review; it is not saved yet." },
                    onFailure = { status = it.message ?: "Could not read the node key." },
                )
            }
        }) { Text("Load current node key") }
        MeshCoreField("Group channel key (Base64)", key) { key = it }
        Button(onClick = {
            scope.launch {
                val result = runCatching {
                    if (onSave == null) MeshCoreService.saveGroupKey(context, key.trim()) else onSave(key.trim())
                }
                result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                status = result.fold(
                    onSuccess = { "Group key saved; the node will be checked." },
                    onFailure = { it.message ?: "Could not save the group key." },
                )
            }
        }) { Text("Save group key") }
        if (status.isNotEmpty()) Text(status)
    }
}

internal fun meshCoreGroupKeyStatusText(status: MeshCoreGroupKeyStatus): String = when (status) {
    MeshCoreGroupKeyStatus.NO_GROUP -> "No private group channel selected."
    MeshCoreGroupKeyStatus.CHECKING -> "Checking the group channel key."
    MeshCoreGroupKeyStatus.MISSING -> "No group key saved; group messages are blocked."
    MeshCoreGroupKeyStatus.INVALID -> "The saved group key is invalid; group messages are blocked."
    MeshCoreGroupKeyStatus.MISMATCH -> "Group channel key or identity does not match; group messages are blocked."
    MeshCoreGroupKeyStatus.MATCH -> "Group channel key matches."
}

@Composable
internal fun MeshCoreProfilePanel(
    state: MeshCoreState,
    saved: MeshCoreConfiguration?,
    profileError: String?,
    onSave: (suspend (MeshCoreConfiguration) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var targetNode by remember(saved, state.nodePublicKey) { mutableStateOf(saved?.nodePublicKey.orEmpty()) }
    var name by remember(saved) { mutableStateOf(saved?.name.orEmpty()) }
    var frequency by remember(saved) { mutableStateOf(saved?.frequencyKhz?.let(::meshCoreDecimal).orEmpty()) }
    var bandwidth by remember(saved) { mutableStateOf(saved?.bandwidthHz?.let(::meshCoreDecimal).orEmpty()) }
    var spreading by remember(saved) { mutableStateOf(saved?.spreadingFactor?.toString().orEmpty()) }
    var coding by remember(saved) { mutableStateOf(saved?.codingRate?.toString().orEmpty()) }
    var advert by remember(saved) { mutableStateOf(saved?.advertLocationPolicy == 1) }
    var base by remember(saved) { mutableStateOf(saved?.telemetryBase ?: 0) }
    var location by remember(saved) { mutableStateOf(saved?.telemetryLocation ?: 0) }
    var environment by remember(saved) { mutableStateOf(saved?.telemetryEnvironment ?: 0) }
    var status by remember { mutableStateOf("") }
    var confirmRetry by remember { mutableStateOf(false) }
    val radio = state.radioSnapshot
    Column {
        Text("Node radio", style = MaterialTheme.typography.titleMedium)
        if (state.phase == "VERIFYING" || state.phase == "ERROR") Text(state.detail)
        if (radio == null) {
            Text("Radio settings are unavailable from the connected node.")
        } else {
            Text("Node: ${state.nodeName}")
            Text("Frequency: ${radio.frequencyKhz / 1000.0} MHz")
            Text("Bandwidth: ${radio.bandwidthHz / 1000.0} kHz")
            Text("Spreading factor: ${radio.spreadingFactor}")
            Text("Coding rate: 4/${radio.codingRate}")
            Text("Transmit power: ${radio.transmitPowerDbm} dBm (node maximum ${radio.maximumPowerDbm} dBm)")
            Text("Client repeat: ${radio.clientRepeat?.let { if (it) "on" else "off" } ?: "unavailable"}")
        }
        profileError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(enabled = radio != null && radio.advertLocationPolicy in 0..1 &&
            state.nodePublicKey.isNotBlank(), onClick = {
            val current = requireNotNull(radio)
            targetNode = state.nodePublicKey
            name = state.nodeName
            frequency = meshCoreDecimal(current.frequencyKhz)
            bandwidth = meshCoreDecimal(current.bandwidthHz)
            spreading = current.spreadingFactor.toString()
            coding = current.codingRate.toString()
            advert = current.advertLocationPolicy == 1
            base = current.telemetryBase
            location = current.telemetryLocation
            environment = current.telemetryEnvironment
            status = "Node values loaded for review."
        }) { Text("Load current node values") }
        MeshCoreField("Node name", name) { name = it }
        MeshCoreField("Frequency MHz", frequency) { frequency = it }
        MeshCoreField("Bandwidth kHz", bandwidth) { bandwidth = it }
        MeshCoreField("Spreading factor", spreading) { spreading = it }
        MeshCoreField("Coding rate (4/n)", coding) { coding = it }
        Text("Include location in adverts")
        Switch(checked = advert, onCheckedChange = { advert = it })
        MeshCoreTelemetry("Base telemetry", base) { base = it }
        MeshCoreTelemetry("Location telemetry", location) { location = it }
        MeshCoreTelemetry("Environment telemetry", environment) { environment = it }
        Button(
            enabled = radio != null && targetNode == state.nodePublicKey && targetNode.isNotBlank() &&
                state.phase in setOf("VERIFIED", "ERROR"),
            onClick = {
                scope.launch {
                    val result = runCatching {
                        fun scaled(value: String, label: String): Long = try {
                            BigDecimal(value.trim()).movePointRight(3).longValueExact()
                        } catch (_: NumberFormatException) {
                            throw IllegalArgumentException("$label must be a number.")
                        } catch (_: ArithmeticException) {
                            throw IllegalArgumentException("$label has too many decimal places or is out of range.")
                        }
                        fun number(value: String, label: String): Int =
                            requireNotNull(value.trim().toIntOrNull()) { "$label must be a whole number." }
                        val profile = MeshCoreConfiguration(
                            state.nodePublicKey, name, scaled(frequency, "Frequency"), scaled(bandwidth, "Bandwidth"),
                            number(spreading, "Spreading factor"), number(coding, "Coding rate"),
                            if (advert) 1 else 0, base, location, environment,
                        )
                        if (onSave == null) MeshCoreService.saveProfile(context, profile) else onSave(profile)
                    }
                    result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                    status = result.fold(
                        onSuccess = { "Profile saved; the node will be verified." },
                        onFailure = { it.message ?: "Could not save the MeshCore profile." },
                    )
                }
            },
        ) { Text("Save intended profile") }
        if (status.isNotEmpty()) Text(status)
        if (state.repairReviewRequired) {
            Button(onClick = { confirmRetry = true }) { Text("Review and retry configuration") }
        }
    }
    if (confirmRetry) {
        AlertDialog(
            onDismissRequest = { confirmRetry = false },
            title = { Text("Retry configuration?") },
            text = { Text("The last update may have partially applied. Check the node before retrying.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRetry = false
                    status = MeshCoreService.acknowledgeRepair().fold(
                        onSuccess = { "Checking the node again." },
                        onFailure = { it.message ?: "Could not retry the configuration." },
                    )
                }) { Text("Retry") }
            },
            dismissButton = { TextButton(onClick = { confirmRetry = false }) { Text("Cancel") } },
        )
    }
}

private fun meshCoreDecimal(value: Long): String =
    BigDecimal.valueOf(value, 3).stripTrailingZeros().toPlainString()

@Composable
private fun MeshCoreField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}

@Composable
private fun MeshCoreTelemetry(label: String, value: Int, onChange: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val mode = when (value) { 0 -> "Denied"; 1 -> "Per contact"; 2 -> "Everyone"; else -> "Unknown" }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text("$label: $mode") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf("Denied", "Per contact", "Everyone").forEachIndexed { index, text ->
                DropdownMenuItem(text = { Text(text) }, onClick = { onChange(index); expanded = false })
            }
        }
    }
}
