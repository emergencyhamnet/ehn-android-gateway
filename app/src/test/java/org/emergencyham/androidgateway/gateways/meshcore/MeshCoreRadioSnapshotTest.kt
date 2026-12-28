package org.emergencyham.androidgateway.gateways.meshcore

import org.junit.Assert.*
import org.junit.Test

class MeshCoreRadioSnapshotTest {
    @Test
    fun decodesRadioAndTelemetryFieldsWithoutTreatingInvalidFramesAsSettings() {
        val frame = ByteArray(58)
        frame[0] = 5
        frame[2] = (-2).toByte()
        frame[3] = 22
        frame[45] = 1
        frame[46] = 0x24
        fun put32(index: Int, value: Int) {
            for (offset in 0..3) frame[index + offset] = (value ushr (8 * offset)).toByte()
        }
        put32(48, 915_000)
        put32(52, 62_500)
        frame[56] = 8
        frame[57] = 5
        val radio = requireNotNull(meshCoreRadioSnapshot(frame))
        assertEquals(915_000L, radio.frequencyKhz)
        assertEquals(62_500L, radio.bandwidthHz)
        assertEquals(-2, radio.transmitPowerDbm)
        assertEquals(22, radio.maximumPowerDbm)
        assertEquals(1, radio.advertLocationPolicy)
        assertEquals(0, radio.telemetryBase)
        assertEquals(1, radio.telemetryLocation)
        assertEquals(2, radio.telemetryEnvironment)
        assertNull(radio.clientRepeat)
        assertNull(meshCoreRadioSnapshot(frame.copyOf(57)))
        frame[56] = 0
        assertNull(meshCoreRadioSnapshot(frame))
    }
}
