package org.emergencyham.androidgateway.gateways.meshcore

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.Signature
import org.junit.Assert.*
import org.junit.Test

class MeshCoreParticipantPositionTest {
    private val keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    private fun advert(
        position: Boolean = true,
        timestamp: Int = 1234,
        latitude: Int = 40_123_456,
        longitude: Int = -74_123_456,
    ): ByteArray {
        val key = keyPair.public.encoded.takeLast(32).toByteArray()
        val time = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(timestamp).array()
        val data = if (position) {
            byteArrayOf(0x91.toByte()) +
                ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(latitude).putInt(longitude).array() + "Station".toByteArray()
        } else byteArrayOf(0x81.toByte()) + "Station".toByteArray()
        val signature = Signature.getInstance("Ed25519").run {
            initSign(keyPair.private)
            update(key + time + data)
            sign()
        }
        return byteArrayOf(0x88.toByte(), 0, 0, 0x11, 0) + key + time + signature + data
    }

    @Test
    fun acceptsSignedPositionAndNotPositionlessOrForgedAdvert() {
        val frame = advert()
        val result = requireNotNull(parseMeshCoreParticipantPosition(frame, 1000))
        assertEquals(40.123456, result.latitude, 0.0000001)
        assertEquals(-74.123456, result.longitude, 0.0000001)
        assertEquals(1000L, result.receivedAt)
        assertEquals(1234L, result.advertTimestamp)
        assertEquals(keyPair.public.encoded.takeLast(32).joinToString("") { "%02x".format(it.toInt() and 0xff) }, result.endpoint)
        assertNull(parseMeshCoreParticipantPosition(advert(position = false), 2000))
        val forged = frame.copyOf().also { it[it.lastIndex] = (it.last() + 1).toByte() }
        assertNull(parseMeshCoreParticipantPosition(forged, 3000))
    }

    @Test
    fun rejectsMalformedUnsupportedAndTruncatedPackets() {
        val frame = advert()
        for (size in 0 until frame.size) {
            assertNull(parseMeshCoreParticipantPosition(frame.copyOf(size), 1000))
        }
        assertNull(parseMeshCoreParticipantPosition(frame.copyOf().also { it[3] = 0x51 }, 1000))
        assertNull(parseMeshCoreParticipantPosition(frame.copyOf().also { it[4] = 0xc0.toByte() }, 1000))
        assertNull(parseMeshCoreParticipantPosition(advert(timestamp = 0), 1000))
        assertNull(parseMeshCoreParticipantPosition(advert(latitude = 90_000_001), 1000))
        assertNull(parseMeshCoreParticipantPosition(advert(longitude = -180_000_001), 1000))
    }

    @Test
    fun acceptsTransportCodesAndMultiBytePaths() {
        val frame = advert()
        val payload = frame.copyOfRange(5, frame.size)
        val transport = byteArrayOf(0x88.toByte(), 0, 0, 0x10, 0, 0, 0, 0, 0) + payload
        val multibytePath = byteArrayOf(0x88.toByte(), 0, 0, 0x11, 0x42, 1, 2, 3, 4) + payload
        assertNotNull(parseMeshCoreParticipantPosition(transport, 1000))
        assertNotNull(parseMeshCoreParticipantPosition(multibytePath, 1000))
    }
}
