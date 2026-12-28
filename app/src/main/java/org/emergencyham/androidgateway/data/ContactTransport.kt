package org.emergencyham.androidgateway.data

import org.emergencyham.androidgateway.aprs.normalizeAprsAddress

enum class ContactTransport(val label: String) {
    SMS("SMS"),
    APRS("APRS"),
    MESHTASTIC("Meshtastic"),
    MESHCORE("MeshCore"),
}

val Contact.transport: ContactTransport
    get() = when {
        preferredRoute == "SMS" && !smsNumber.isNullOrBlank() -> ContactTransport.SMS
        !meshCorePublicKey.isNullOrBlank() -> ContactTransport.MESHCORE
        !meshtasticNodeId.isNullOrBlank() -> ContactTransport.MESHTASTIC
        !aprsAddress.isNullOrBlank() -> ContactTransport.APRS
        else -> ContactTransport.SMS
    }

fun Contact.isVisibleForGateway(activeGateway: String): Boolean =
    transport == ContactTransport.SMS || transport.name == activeGateway

val Contact.transportAddress: String?
    get() = when (transport) {
        ContactTransport.SMS -> smsNumber
        ContactTransport.APRS -> aprsAddress
        ContactTransport.MESHTASTIC -> meshtasticNodeId
        ContactTransport.MESHCORE -> meshCorePublicKey
    }

    fun normalizeMeshCorePublicKey(value: String): String {
        val key = value.trim().lowercase()
        require(key.matches(Regex("^[0-9a-f]{64}$")) && key.any { it != '0' }) {
            "Enter the 64-character MeshCore node public key."
        }
        return key
    }

fun normalizeMeshtasticNodeId(value: String): String {
    val hex = value.trim().removePrefix("!").lowercase()
    require(hex.matches(Regex("^[0-9a-f]{8}$")) && hex !in setOf("00000000", "ffffffff")) {
        "Enter an individual Meshtastic node ID, for example !1234abcd (not broadcast)."
    }
    return "!$hex"
}

fun Contact.withTransportEndpoint(
    transport: ContactTransport,
    address: String,
    rcsSenderName: String = "",
): Contact {
    val endpoint = address.trim()
    require(endpoint.isNotEmpty()) { "${transport.label} endpoint is required." }
    return copy(
        preferredRoute = if (transport == ContactTransport.SMS) "SMS" else "ACTIVE_GATEWAY",
        smsNumber = endpoint.takeIf { transport == ContactTransport.SMS },
        rcsName = rcsSenderName.trim().takeIf { transport == ContactTransport.SMS && it.isNotEmpty() },
        aprsAddress = if (transport == ContactTransport.APRS) normalizeAprsAddress(endpoint) else null,
        meshtasticNodeId = if (transport == ContactTransport.MESHTASTIC) normalizeMeshtasticNodeId(endpoint) else null,
        meshCorePublicKey = if (transport == ContactTransport.MESHCORE) normalizeMeshCorePublicKey(endpoint) else null,
        smsEnabled = transport == ContactTransport.SMS,
        gatewayEnabled = transport != ContactTransport.SMS,
    )
}

fun Contact.validateSingleTransport() {
    require(
        listOf(
            !smsNumber.isNullOrBlank() || !rcsName.isNullOrBlank(),
            !aprsAddress.isNullOrBlank(),
            !meshtasticNodeId.isNullOrBlank(),
            !meshCorePublicKey.isNullOrBlank(),
        ).count { it } == 1,
    ) { "Choose exactly one contact transport: SMS, APRS, Meshtastic, or MeshCore." }
    aprsAddress?.let { require(it == normalizeAprsAddress(it)) { "Invalid APRS endpoint." } }
    meshtasticNodeId?.let {
        require(it == normalizeMeshtasticNodeId(it)) { "Invalid Meshtastic node ID." }
    }
    meshCorePublicKey?.let {
        require(it == normalizeMeshCorePublicKey(it)) { "Invalid MeshCore public key." }
    }
}
