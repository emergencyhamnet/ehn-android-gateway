package org.emergencyham.androidgateway.gateways.kv4p

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Kv4pControlProtocolTest {
    @Test
    fun decodesDeviceIdentity() {
        val payload = ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x123456)
            .put(3)
            .array() + "RAD".encodeToByteArray()
        val frame = "KV4P".encodeToByteArray() +
            byteArrayOf(1, 0x10) +
            payload

        val result = Kv4pControlProtocol.decode(frame, Kv4pRadioState())

        assertTrue(result is Kv4pControlEvent.State)
        result as Kv4pControlEvent.State
        assertEquals("RAD", result.state.deviceName)
        assertEquals(0x123456, result.state.chipId)
    }

    @Test
    fun decodesStateAndTxAllowed() {
        val state = ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(42)
            .putInt(-1)
            .putShort((1 shl 11).toShort())
            .put(1)
            .putFloat(146.52f)
            .putFloat(146.52f)
            .put(0)
            .put(3)
            .put(0)
            .put(0)
            .put(1)
            .put(0)
            .put(90)
            .array()
        val frame = "KV4P".encodeToByteArray() +
            byteArrayOf(1, 0x0B) +
            state

        val result = Kv4pControlProtocol.decode(frame, Kv4pRadioState())

        assertTrue(result is Kv4pControlEvent.State)
        result as Kv4pControlEvent.State
        assertTrue(result.state.txAllowed)
        assertEquals(42L, result.state.appliedSequence)
        assertEquals(146.52f, result.state.txFrequencyMhz)
        assertEquals(90, result.state.rssi)
    }

    @Test
    fun rejectsUnrecognizedVendorPayload() {
        assertEquals(
            Kv4pControlEvent.Unsupported,
            Kv4pControlProtocol.decode(byteArrayOf(1, 2, 3), Kv4pRadioState()),
        )
    }

    @Test
    fun validatesCompleteRadioStateAgainstExpectedConfiguration() {
        val expected = Kv4pRadioConfiguration()
        val state = Kv4pRadioState(
            radioConfigValid = true,
            txFrequencyMhz = 144.3902f,
            rxFrequencyMhz = 144.39f,
            bandwidth = 1,
            ctcssTx = 0,
            ctcssRx = 0,
            squelch = 0,
            highPower = true,
            rssiEnabled = false,
            preFilter = false,
            highPassFilter = false,
            lowPassFilter = false,
            txAllowed = true,
            statusReportsEnabled = true,
            lastError = 0,
        )

        assertTrue(Kv4pRadioValidation.validate(state, expected).ready)
    }

    @Test
    fun blocksRadioStateWithUnexpectedTxFrequencyOrPower() {
        val expected = Kv4pRadioConfiguration()
        val state = Kv4pRadioState(
            radioConfigValid = true,
            txFrequencyMhz = 146.52f,
            rxFrequencyMhz = 144.39f,
            bandwidth = 1,
            ctcssTx = 0,
            ctcssRx = 0,
            squelch = 0,
            highPower = false,
            txAllowed = true,
            statusReportsEnabled = true,
            lastError = 0,
        )

        val validation = Kv4pRadioValidation.validate(state, expected)

        assertEquals(listOf("TX frequency", "power"), validation.mismatches)
    }
}
