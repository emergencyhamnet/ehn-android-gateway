package org.emergencyham.androidgateway.gateways.meshtastic

import com.google.protobuf.InvalidProtocolBufferException
import org.emergencyham.androidgateway.gateways.meshtastic.proto.MeshtasticReceive

data class MeshtasticParticipantPosition(
    val endpoint: String,
    val channel: Int,
    val latitude: Double,
    val longitude: Double,
    val receivedAt: Long,
    val acquiredAt: Long?,
    val precisionBits: Int?,
)

internal fun parseParticipantPosition(
    packet: MeshtasticReceive.MeshPacket,
    localNode: Int,
    groupChannel: Int,
    now: Long,
): MeshtasticParticipantPosition? {
    if (groupChannel !in 1..7 || packet.channel != groupChannel ||
        packet.from == 0 || packet.from == -1 || packet.from == localNode ||
        packet.to != -1 || packet.viaMqtt || packet.pkiEncrypted || packet.delayed != 0 ||
        packet.transportMechanism !in 0..4 ||
        !packet.hasDecoded() || packet.decoded.portnum != 3
    ) return null
    val receivedAt = packet.rxTime.toUInt().toLong() * 1_000L
    if (receivedAt == 0L || receivedAt > now) return null
    val position = try {
        MeshtasticReceive.Position.parseFrom(packet.decoded.payload)
    } catch (_: InvalidProtocolBufferException) {
        return null
    }
    if (!position.hasLatitudeI() || !position.hasLongitudeI()) return null
    val latitude = position.latitudeI / 10_000_000.0
    val longitude = position.longitudeI / 10_000_000.0
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0 ||
        latitude == 0.0 && longitude == 0.0
    ) return null
    val timestamp = position.timestamp.toUInt().toLong() * 1_000L
    return MeshtasticParticipantPosition(
        endpoint = meshNodeId(packet.from),
        channel = packet.channel,
        latitude = latitude,
        longitude = longitude,
        receivedAt = receivedAt,
        acquiredAt = timestamp.takeIf { it in 946_684_800_000L..receivedAt },
        precisionBits = position.precisionBits.takeIf { it in 1..32 },
    )
}
