package org.emergencyham.androidgateway

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.protobuf.ByteString
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.emergencyham.androidgateway.gateways.meshtastic.IntendedLoRa
import org.emergencyham.androidgateway.gateways.meshtastic.IntendedMeshtasticConfiguration

@Composable
internal fun MeshtasticProfilePanel(
    saved: IntendedMeshtasticConfiguration?,
    observed: IntendedMeshtasticConfiguration?,
    observedIssue: String?,
    groupIndex: Int,
    profileError: String?,
    onSave: suspend (IntendedMeshtasticConfiguration) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var longName by remember(saved?.encode()) { mutableStateOf(saved?.longName.orEmpty()) }
    var shortName by remember(saved?.encode()) { mutableStateOf(saved?.shortName.orEmpty()) }
    var region by remember(saved?.encode()) { mutableStateOf(saved?.lora?.region?.toString().orEmpty()) }
    var preset by remember(saved?.encode()) { mutableStateOf(saved?.lora?.usePreset ?: true) }
    var modem by remember(saved?.encode()) { mutableStateOf(saved?.lora?.modemPreset?.toString() ?: "0") }
    var bandwidth by remember(saved?.encode()) { mutableStateOf(saved?.lora?.bandwidth?.toString() ?: "0") }
    var spread by remember(saved?.encode()) { mutableStateOf(saved?.lora?.spreadFactor?.toString() ?: "0") }
    var coding by remember(saved?.encode()) { mutableStateOf(saved?.lora?.codingRate?.toString() ?: "0") }
    var offset by remember(saved?.encode()) { mutableStateOf(saved?.lora?.frequencyOffset?.toString() ?: "0") }
    var slot by remember(saved?.encode()) { mutableStateOf(saved?.lora?.channelNum?.toString() ?: "0") }
    var frequency by remember(saved?.encode()) { mutableStateOf(saved?.lora?.overrideFrequency?.toString() ?: "0") }
    var primaryName by remember(saved?.encode()) { mutableStateOf(saved?.primaryChannelName.orEmpty()) }
    var channel by remember(saved?.encode(), groupIndex) { mutableStateOf((saved?.groupChannelIndex ?: groupIndex).toString()) }
    var groupName by remember(saved?.encode()) { mutableStateOf(saved?.groupChannelName.orEmpty()) }
    var key by remember(saved?.encode()) { mutableStateOf(saved?.groupKeyBase64().orEmpty()) }
    var status by remember { mutableStateOf("") }
    Column {
        Text("Intended Meshtastic configuration", style = MaterialTheme.typography.titleMedium)
        Text("Position settings are saved separately by Save and apply position settings above. " +
            "Saving this profile also rechecks and restores those saved position settings.")
        Text("Configure the node in Meshtastic first. Review these values and ensure the group name and key match the Basestation before saving.")
        Text("A mismatch blocks EHN Mesh sends while the gateway corrects and verifies the node. Repair may restart the node; it may still send its own traffic.")
        profileError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(enabled = observed != null, onClick = {
            val current = requireNotNull(observed)
            longName = current.longName
            shortName = current.shortName
            region = current.lora.region.toString()
            preset = current.lora.usePreset
            modem = current.lora.modemPreset.toString()
            bandwidth = current.lora.bandwidth.toString()
            spread = current.lora.spreadFactor.toString()
            coding = current.lora.codingRate.toString()
            offset = current.lora.frequencyOffset.toString()
            slot = current.lora.channelNum.toString()
            frequency = current.lora.overrideFrequency.toString()
            primaryName = current.primaryChannelName
            channel = current.groupChannelIndex.toString()
            groupName = current.groupChannelName
            key = current.groupKeyBase64()
            status = "Node values loaded for review; they are not saved yet."
        }) { Text("Load current node values") }
        observedIssue?.let { Text(it) }
        ProfileField("Node long name", longName) { longName = it }
        ProfileField("Node short name", shortName) { shortName = it }
        ProfileField("Region code (US = 1)", region) { region = it }
        Text("Use modem preset")
        Switch(checked = preset, onCheckedChange = { preset = it })
        ProfileField("Modem preset code", modem) { modem = it }
        ProfileField("Custom bandwidth", bandwidth) { bandwidth = it }
        ProfileField("Custom spreading factor", spread) { spread = it }
        ProfileField("Custom coding rate", coding) { coding = it }
        ProfileField("Frequency offset MHz", offset) { offset = it }
        ProfileField("Frequency slot (0 = automatic)", slot) { slot = it }
        ProfileField("Override frequency MHz (0 = automatic)", frequency) { frequency = it }
        ProfileField("Primary channel name (empty = default)", primaryName) { primaryName = it }
        ProfileField("Group channel index (0-7)", channel) { channel = it }
        ProfileField("Group channel name", groupName) { groupName = it }
        ProfileField("Group channel key (Base64)", key) { key = it }
        Button(onClick = {
            scope.launch {
                val result = runCatching {
                    fun number(value: String, label: String): Int =
                        requireNotNull(value.trim().toIntOrNull()) { "$label must be a whole number." }
                    fun decimal(value: String, label: String): Float =
                        requireNotNull(value.trim().toFloatOrNull()) { "$label must be a number." }
                    val configuration = IntendedMeshtasticConfiguration(
                        longName, shortName,
                        IntendedLoRa(
                            preset, number(modem, "Modem preset"), number(bandwidth, "Bandwidth"),
                            number(spread, "Spreading factor"), number(coding, "Coding rate"),
                            decimal(offset, "Frequency offset"), number(region, "Region"),
                            number(slot, "Frequency slot"), decimal(frequency, "Override frequency"),
                        ),
                        primaryName, number(channel, "Group channel"), groupName,
                        ByteString.copyFrom(Base64.getDecoder().decode(key.trim())),
                    )
                    onSave(configuration)
                }
                result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
                status = result.fold(
                    onSuccess = { "Profile saved; the node will be verified." },
                    onFailure = { it.message ?: "Could not save the Meshtastic profile." },
                )
            }
        }) { Text("Save intended profile") }
        if (status.isNotEmpty()) Text(status)
    }
}

@Composable
private fun ProfileField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}
