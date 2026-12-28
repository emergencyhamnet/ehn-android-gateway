package org.emergencyham.androidgateway.gateways.meshcore

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.settings.StationSettings
import org.junit.Assert.*
import org.junit.Test

class MeshCoreAdvertScheduleTest {
    @Test
    fun sendsAtEachIntervalWithoutRequiringPhoneGpsOrMovement() = runBlocking {
        val settings = StationSettings(
            activeGateway = "MESHCORE",
            meshCoreScheduledAdvertEnabled = true,
            meshCorePhonePositionEnabled = false,
        )
        val state = MeshCoreState(phase = "VERIFIED", verificationId = "current", advertLocationPolicy = 1)
        val waits = mutableListOf<Long>()
        var sends = 0
        try {
            runMeshCoreAdvertSchedule(5, wait = {
                if (waits.size == 2) throw CancellationException("Test finished")
                waits.add(it)
            }) {
                assertNull(meshCoreScheduledAdvertBlockReason(settings, state))
                sends++
            }
        } catch (_: CancellationException) {
            // End the simulated schedule after two ticks.
        }
        assertEquals(listOf(300_000L, 300_000L), waits)
        assertEquals(2, sends)
    }

    @Test
    fun blocksDisabledDisconnectedOrLocationSharingOff() {
        val enabled = StationSettings(activeGateway = "MESHCORE", meshCoreScheduledAdvertEnabled = true)
        val verified = MeshCoreState(phase = "VERIFIED", verificationId = "current", advertLocationPolicy = 1)
        assertNull(meshCoreScheduledAdvertBlockReason(enabled, verified))
        assertNotNull(meshCoreScheduledAdvertBlockReason(enabled.copy(meshCoreScheduledAdvertEnabled = false), verified))
        assertNotNull(meshCoreScheduledAdvertBlockReason(enabled.copy(activeGateway = "APRS"), verified))
        assertNotNull(meshCoreScheduledAdvertBlockReason(enabled.copy(meshCoreAdvertIntervalMinutes = 3), verified))
        assertNotNull(meshCoreScheduledAdvertBlockReason(enabled, verified.copy(phase = "DISCONNECTED")))
        assertNotNull(meshCoreScheduledAdvertBlockReason(enabled, verified.copy(verificationId = "")))
        assertNotNull(meshCoreScheduledAdvertBlockReason(enabled, verified.copy(advertLocationPolicy = 0)))
        assertNotNull(meshCoreScheduledAdvertBlockReason(enabled, verified.copy(advertLocationPolicy = null)))
    }

    @Test
    fun recordsScheduledAdvertsSeparatelyFromManualAdverts() {
        val (_, scheduled) = meshCoreOutboundRecord(MeshCoreTransmit.ZeroHopAdvert, false, 1, scheduledAdvert = true)
        val (_, manual) = meshCoreOutboundRecord(MeshCoreTransmit.ZeroHopAdvert, false, 1)
        assertEquals("Scheduled zero-hop advert", scheduled.body)
        assertEquals("Manual zero-hop advert", manual.body)
        assertArrayEquals(byteArrayOf(7), meshCoreTransmitPayload(MeshCoreTransmit.ZeroHopAdvert, 1))
    }
}
