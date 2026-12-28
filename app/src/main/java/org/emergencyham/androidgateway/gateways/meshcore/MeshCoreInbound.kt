package org.emergencyham.androidgateway.gateways.meshcore

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

internal data class MeshCoreInbound(
    val source: String?,
    val destination: String?,
    val detail: String,
    val text: String? = null,
    val isDirect: Boolean = false,
    val senderTimestamp: Long? = null,
)

internal fun decodeMeshCoreInbound(frame: ByteArray): MeshCoreInbound {
    val type = frame[0].toInt() and 0xff
    val direct = type == 7 || type == 16
    val channel = type == 8 || type == 17
    val offset = if (type == 16 || type == 17) 4 else 1
    val headerSize = if (direct) 12 else 7
    if ((!direct && !channel) || frame.size < offset + headerSize) {
        return unsupportedMeshCoreInbound(frame)
    }
    val addressSize = if (direct) 6 else 1
    val source = if (direct) frame.copyOfRange(offset, offset + 6).hex() else null
    val destination = if (channel) "channel ${frame[offset].toInt() and 0xff}" else "local"
    val textType = frame[offset + addressSize + 1].toInt() and 0xff
    if (textType != 0) return unsupportedMeshCoreInbound(frame)
    val timestampOffset = offset + addressSize + 2
    var timestamp = 0L
    for (i in 0..3) timestamp = timestamp or ((frame[timestampOffset + i].toLong() and 0xff) shl (8 * i))
    val textBytes = frame.copyOfRange(offset + headerSize, frame.size)
    val text = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(textBytes)).toString().trimEnd('\u0000')
    } catch (_: CharacterCodingException) {
        return unsupportedMeshCoreInbound(frame)
    }
    val sender = if (direct) "Direct from key prefix $source (unresolved)" else "$destination (sender unverified)"
    return MeshCoreInbound(source, destination, "$sender\nSender timestamp: $timestamp\n$text", text, direct, timestamp)
}

private fun unsupportedMeshCoreInbound(frame: ByteArray) = MeshCoreInbound(
    source = null,
    destination = null,
    detail = "Unsupported or malformed MeshCore message; payload preserved as hex:\n${frame.hex()}",
)

private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
