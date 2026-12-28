package org.emergencyham.androidgateway

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.ProximityRule
import org.emergencyham.androidgateway.data.newId
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ProximityRulesScreen(contactId: String?) {
    val context = LocalContext.current
    val dao = remember(context) { GatewayDatabase.get(context).gatewayDao() }
    val rules by remember(contactId) { dao.observeProximityRules(contactId) }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var editing by remember(contactId) { mutableStateOf(false) }
    var selected by remember(contactId) { mutableStateOf<ProximityRule?>(null) }
    var name by remember(contactId) { mutableStateOf("") }
    var latitude by remember(contactId) { mutableStateOf("") }
    var longitude by remember(contactId) { mutableStateOf("") }
    var referenceType by remember(contactId) { mutableStateOf("FIXED") }
    var radius by remember(contactId) { mutableStateOf("1000") }
    var maxAge by remember(contactId) { mutableStateOf("300") }
    var entry by remember(contactId) { mutableStateOf("") }
    var exit by remember(contactId) { mutableStateOf("") }
    var entryAuto by remember(contactId) { mutableStateOf(false) }
    var exitAuto by remember(contactId) { mutableStateOf(false) }
    var reportingInterval by remember(contactId) { mutableStateOf("60") }
    var enabled by remember(contactId) { mutableStateOf(false) }
    var allowUnknown by remember(contactId) { mutableStateOf(false) }
    var error by remember(contactId) { mutableStateOf("") }

    fun edit(rule: ProximityRule?) {
        selected = rule
        name = rule?.name.orEmpty()
        latitude = rule?.latitude?.toString().orEmpty()
        longitude = rule?.longitude?.toString().orEmpty()
        referenceType = rule?.referenceType ?: "FIXED"
        radius = (rule?.radiusMeters ?: 1000).toString()
        maxAge = (rule?.maxAgeSeconds ?: 300).toString()
        entry = rule?.entryMessage.orEmpty()
        exit = rule?.exitMessage.orEmpty()
        entryAuto = rule?.entryAutoEnabled == true
        exitAuto = rule?.exitAutoEnabled == true
        reportingInterval = (rule?.minReportingIntervalSeconds ?: 60).toString()
        enabled = rule?.enabled == true
        allowUnknown = rule?.allowUnknownFixTime == true
        error = ""
        editing = true
    }

    Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(if (contactId == null) "Location messages" else "Proximity rules", style = MaterialTheme.typography.titleMedium)
        if (contactId != null) {
            Text(
                "Advisory only. Rules use received positions and can miss crossings. " +
                    "Unknown accuracy can cause false events.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        rules.forEach { rule ->
            val latestAction by remember(rule.id) { dao.observeLatestProximityAction(rule.id) }
                .collectAsState(initial = null)
            Card(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("${rule.name} (${rule.radiusMeters} m) - ${if (rule.enabled) "enabled" else "disabled"}", style = MaterialTheme.typography.titleSmall)
                    if (rule.referenceType == "PHONE") Text("Reference: phone position")
                    Text("Entry: ${if (rule.entryAutoEnabled) "automatic" else "local"}; exit: ${if (rule.exitAutoEnabled) "automatic" else "local"}")
                    Text(when (rule.inside) { true -> "Last state: inside"; false -> "Last state: outside"; null -> "Waiting for baseline" })
                    rule.lastEventAt?.let {
                        Text("${if (rule.lastEvent == "ENTERED") "Entered" else "Left"}: ${DateFormat.getDateTimeInstance().format(Date(it))}")
                        if (!rule.lastEventMessage.isNullOrBlank()) Text("Event message: ${rule.lastEventMessage}")
                    }
                    latestAction?.let { action ->
                        val deliveries by remember(action.id) { dao.observeProximityDeliveries(action.id) }
                            .collectAsState(initial = emptyList())
                        Text("Latest automatic message: ${action.state.lowercase().replaceFirstChar { it.uppercase() }}")
                        action.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        deliveries.forEach { delivery ->
                            Text(
                                "${delivery.transport} ${delivery.address}: ${delivery.state}" +
                                    (delivery.detail?.let { " - $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Row {
                        TextButton(onClick = { edit(rule) }) { Text("Edit") }
                        TextButton(onClick = {
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { dao.deleteProximityRule(rule.id) }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    error = "Could not delete rule: ${failure.message}"
                                }
                            }
                        }) { Text("Delete") }
                    }
                }
            }
        }
        if (!editing) {
            Button(onClick = { edit(null) }) { Text(if (contactId == null) "Add location rule" else "Add proximity rule") }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val enableLabel = if (contactId == null) "Enable location messages" else "Enable local rule"
                Text(enableLabel, modifier = Modifier.weight(1f))
                Switch(checked = enabled, onCheckedChange = { enabled = it }, modifier = Modifier.semantics {
                    contentDescription = if (contactId == null) enableLabel else "Enable proximity rule"
                })
            }
            OutlinedTextField(name, { name = it }, label = { Text("Rule or location name") }, modifier = Modifier.fillMaxWidth())
            if (contactId != null) {
                Text("Reference position")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = referenceType == "FIXED", onClick = { referenceType = "FIXED" })
                    Text("Fixed location")
                    RadioButton(selected = referenceType == "PHONE", onClick = { referenceType = "PHONE" })
                    Text("Phone")
                }
            }
            if (referenceType == "FIXED") {
                OutlinedTextField(latitude, { latitude = it }, label = { Text("Latitude, or latitude, longitude") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(longitude, { longitude = it }, label = { Text("Longitude (leave blank for pair)") }, modifier = Modifier.fillMaxWidth())
            } else {
                Text("Both positions must be fresh. The shared phone position updates approximately once per minute while needed.")
            }
            OutlinedTextField(radius, { radius = it }, label = { Text("Radius in metres (25–50000)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(maxAge, { maxAge = it }, label = { Text("Maximum position age in seconds (10–86400)") }, modifier = Modifier.fillMaxWidth())
            if (contactId != null) Text("3600 seconds = 1 hour; 86400 seconds = 24 hours.")
            OutlinedTextField(entry, { entry = it }, label = { Text("Entering message (optional)") }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Send entering message", modifier = Modifier.weight(1f))
                Switch(checked = entryAuto, onCheckedChange = { entryAuto = it }, modifier = Modifier.semantics {
                    contentDescription = "Send entering message"
                })
            }
            OutlinedTextField(exit, { exit = it }, label = { Text("Leaving message (optional)") }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Send leaving message", modifier = Modifier.weight(1f))
                Switch(checked = exitAuto, onCheckedChange = { exitAuto = it }, modifier = Modifier.semantics {
                    contentDescription = "Send leaving message"
                })
            }
            OutlinedTextField(
                reportingInterval, { reportingInterval = it },
                label = { Text("Minimum message interval in seconds (0–86400)") },
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Use @contact or &group and message text.")
            if (contactId != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Allow unknown fix time", modifier = Modifier.weight(1f))
                    Switch(checked = allowUnknown, onCheckedChange = { allowUnknown = it })
                }
                Text("Receipt time estimates freshness only; the position may be old.")
            }
            Row {
                Button(onClick = {
                    scope.launch {
                        try {
                            var lat = 0.0
                            var lon = 0.0
                            if (referenceType == "FIXED") {
                                val parts = if (latitude.contains(",")) latitude.split(",") else listOf(latitude)
                                require(parts.size <= 2 && (parts.size == 1 || longitude.isBlank())) {
                                    "Enter separate coordinates or one latitude, longitude pair."
                                }
                                lat = requireNotNull(parts[0].trim().toDoubleOrNull()) { "Enter a valid latitude." }
                                lon = requireNotNull((if (parts.size == 2) parts[1] else longitude).trim().toDoubleOrNull()) {
                                    "Enter a valid longitude."
                                }
                            }
                            val metres = requireNotNull(radius.toIntOrNull()) { "Enter a radius in metres." }
                            val age = requireNotNull(maxAge.toIntOrNull()) { "Enter a maximum position age in seconds." }
                            val interval = requireNotNull(reportingInterval.toIntOrNull()) { "Enter a message interval in seconds." }
                            val rule = ProximityRule(
                                id = selected?.id ?: newId("proximity"), contactId = contactId, name = name,
                                latitude = lat, longitude = lon, radiusMeters = metres, maxAgeSeconds = age,
                                entryMessage = entry, exitMessage = exit, enabled = enabled, allowUnknownFixTime = allowUnknown,
                                configuredAt = 0, referenceType = referenceType,
                                entryAutoEnabled = entryAuto, exitAutoEnabled = exitAuto,
                                minReportingIntervalSeconds = interval,
                            )
                            withContext(Dispatchers.IO) { dao.configureProximityRule(rule, selected?.configuredAt) }
                            editing = false
                            error = ""
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: "Could not save proximity rule."
                        }
                    }
                }) { Text("Save rule") }
                TextButton(onClick = { editing = false; error = "" }) { Text("Cancel") }
            }
        }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
    }
}
