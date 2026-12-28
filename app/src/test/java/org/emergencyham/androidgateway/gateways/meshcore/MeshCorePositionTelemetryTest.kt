package org.emergencyham.androidgateway.gateways.meshcore

import org.junit.Assert.*
import org.junit.Test

class MeshCorePositionTelemetryTest {
    private fun int24(value: Int) = byteArrayOf((value shr 16).toByte(), (value shr 8).toByte(), value.toByte())
    private fun gps(latitude: Int, longitude: Int) =
        byteArrayOf(2, 0x88.toByte()) + int24(latitude) + int24(longitude) + int24(0)

    @Test
    fun readsSignedPositionAfterOtherTelemetryAndAllowsZero() {
        val voltage = byteArrayOf(1, 116, 1, 42)
        assertEquals(
            MeshCorePositionTelemetry.Position(40.1234, -74.5678),
            parseMeshCorePositionTelemetry(voltage + gps(401234, -745678)),
        )
        assertEquals(MeshCorePositionTelemetry.Position(0.0, 0.0), parseMeshCorePositionTelemetry(gps(0, 0)))
        assertEquals(MeshCorePositionTelemetry.NoPosition, parseMeshCorePositionTelemetry(voltage))
    }

    @Test
    fun rejectsMalformedUnknownAmbiguousAndInvalidCoordinates() {
        val position = gps(401234, -745678)
        assertEquals(MeshCorePositionTelemetry.Invalid, parseMeshCorePositionTelemetry(byteArrayOf()))
        assertEquals(MeshCorePositionTelemetry.Invalid, parseMeshCorePositionTelemetry(position.dropLast(1).toByteArray()))
        assertEquals(MeshCorePositionTelemetry.Invalid, parseMeshCorePositionTelemetry(position + position))
        assertEquals(MeshCorePositionTelemetry.Invalid, parseMeshCorePositionTelemetry(byteArrayOf(1, 99, 0)))
        assertEquals(MeshCorePositionTelemetry.Invalid, parseMeshCorePositionTelemetry(gps(900001, 0)))
        assertEquals(MeshCorePositionTelemetry.Invalid, parseMeshCorePositionTelemetry(gps(0, -1800001)))
    }
}
