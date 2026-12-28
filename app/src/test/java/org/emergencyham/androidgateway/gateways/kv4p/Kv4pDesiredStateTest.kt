package org.emergencyham.androidgateway.gateways.kv4p

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class Kv4pDesiredStateTest {
    @Test
    fun usbSelectionDistinguishesAttachmentsWithIdenticalVendorAndProductIds() {
        val selected = UsbAttachmentIdentity(1, "usb-a", 0x1234, 0x5678)
        val other = UsbAttachmentIdentity(2, "usb-b", 0x1234, 0x5678)
        val selection = UsbAttachmentSelection()
        selection.select(selected)
        assertTrue(selection.matches(selected))
        assertTrue(!selection.matches(other))
        selection.clear()
        assertTrue(!selection.matches(selected))
    }

    @Test
    fun genericKissRequiresExplicitTransmitAndConnectionWithoutClaimingRadioValidation() {
        fun block(enabled: Boolean, connected: Boolean) = aprsTransmitBlockReason(
            enabled, connected, true, Kv4pRadioReadiness.BLOCKED, false, "not verified",
        )
        assertNotNull(block(false, true))
        assertNotNull(block(true, false))
        assertNull(block(true, true))
    }

    @Test
    fun kv4pStillRequiresFreshReadinessAndValidConfiguration() {
        fun block(readiness: Kv4pRadioReadiness, valid: Boolean) = aprsTransmitBlockReason(
            true, true, false, readiness, valid, "not verified",
        )
        assertNotNull(block(Kv4pRadioReadiness.WAITING_FOR_STATE, true))
        assertNotNull(block(Kv4pRadioReadiness.READY, false))
        assertNull(block(Kv4pRadioReadiness.READY, true))
    }

    @Test
    fun encodesStoredConfigurationAsSetHardwareDesiredState() {
        val frame = Kv4pControlProtocol.desiredStateFrame(
            7,
            Kv4pRadioConfiguration(),
        )
        assertEquals(0xC0, frame.first().toInt() and 0xFF)
        assertEquals(0x06, frame[1].toInt() and 0xFF)
        assertEquals("KV4P", frame.copyOfRange(2, 6).decodeToString())
        assertEquals(1, frame[6].toInt() and 0xFF)
        assertEquals(0x0D, frame[7].toInt() and 0xFF)

        val escapedPayload = frame.copyOfRange(8, frame.lastIndex)
        val decoded = decodeKissEscapes(escapedPayload)
        val buffer = ByteBuffer.wrap(decoded).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(7, buffer.int)
        assertEquals(-1, buffer.int)
        val flags = buffer.short.toInt() and 0xFFFF
        assertTrue(flags and (1 shl 11) != 0)
        assertTrue(flags and (1 shl 12) != 0)
        assertTrue(flags and (1 shl 3) != 0)
        assertEquals(1, buffer.get().toInt() and 0xFF)
        assertEquals(144.390f, buffer.float)
        assertEquals(144.390f, buffer.float)
    }

    private fun decodeKissEscapes(bytes: ByteArray): ByteArray {
        val result = mutableListOf<Byte>()
        var escaped = false
        bytes.forEach {
            val value = it.toInt() and 0xFF
            if (escaped) {
                result += if (value == 0xDC) 0xC0.toByte() else 0xDB.toByte()
                escaped = false
            } else if (value == 0xDB) {
                escaped = true
            } else {
                result += it
            }
        }
        return result.toByteArray()
    }
}

