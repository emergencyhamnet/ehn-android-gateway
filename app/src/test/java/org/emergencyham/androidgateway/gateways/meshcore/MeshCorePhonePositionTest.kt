package org.emergencyham.androidgateway.gateways.meshcore

import org.emergencyham.androidgateway.position.PhonePosition
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MeshCorePhonePositionTest {
    private val now = 1_000_000L
    private val fix = PhonePosition(40.0, -74.0, 10f, now, "test")
    private val reference = MeshCorePhonePositionRecord("node", 40.0, -74.0)

    @Test
    fun firstFixAndMovementRespectFiveMinuteLimit() {
        assertEquals(MeshCorePhonePositionDecision.READY,
            meshCorePhonePositionDecision(fix, "node", now, null, null, false))
        val moved = fix.copy(latitude = 40.001)
        assertEquals(MeshCorePhonePositionDecision.WAITING,
            meshCorePhonePositionDecision(moved, "node", now, now - 299_999, reference, false))
        assertEquals(MeshCorePhonePositionDecision.READY,
            meshCorePhonePositionDecision(moved, "node", now, now - 300_000, reference, false))
        assertEquals(MeshCorePhonePositionDecision.UNCHANGED,
            meshCorePhonePositionDecision(fix.copy(latitude = 40.0008992), "node", now, now - 300_000, reference, false))
        assertEquals(MeshCorePhonePositionDecision.READY,
            meshCorePhonePositionDecision(fix.copy(latitude = 40.0008994), "node", now, now - 300_000, reference, false))
    }

    @Test
    fun invalidStaleAndUncertainUpdatesAreBlocked() {
        assertEquals(MeshCorePhonePositionDecision.STALE,
            meshCorePhonePositionDecision(fix.copy(timestamp = now - 120_001), "node", now, null, null, false))
        assertEquals(MeshCorePhonePositionDecision.STALE,
            meshCorePhonePositionDecision(fix.copy(latitude = Double.NaN), "node", now, null, null, false))
        assertEquals(MeshCorePhonePositionDecision.UNCERTAIN,
            meshCorePhonePositionDecision(fix, "node", now, null, null, true))
        assertEquals(MeshCorePhonePositionDecision.WAITING,
            meshCorePhonePositionDecision(fix, "node", now, now + 1, null, false))
    }

    @Test
    fun payloadUsesSignedLittleEndianMicrodegrees() {
        val position = fix.copy(latitude = 1.0, longitude = -1.0)
        assertArrayEquals(
            byteArrayOf(14, 0x40, 0x42, 0x0f, 0, 0xc0.toByte(), 0xbd.toByte(), 0xf0.toByte(), 0xff.toByte()),
            meshCorePhonePositionPayload(position),
        )
    }
}
