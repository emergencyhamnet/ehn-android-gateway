package org.emergencyham.androidgateway.gateways.meshtastic

import org.emergencyham.androidgateway.gateways.meshtastic.proto.MeshtasticReceive as Proto
import org.junit.Assert.*
import org.junit.Test

class MeshtasticPositionControlTest {
    private val channels = (0..7).map { index ->
        val settings = Proto.ChannelSettings.parseFrom(byteArrayOf(0x40, 0x07)).toBuilder()
            .setName("channel$index")
            .setModuleSettings(
                Proto.ModuleSettings.parseFrom(byteArrayOf(0x18, 0x05)).toBuilder()
                    .setPositionPrecision(if (index == 0) 32 else if (index == 3) 12 else 0)
                    .setIsMuted(index == 3),
            )
        Proto.Channel.newBuilder().setIndex(index).setRole(if (index == 0) 1 else 2).setSettings(settings).build()
    }

    @Test
    fun disableAndRestorePreservesEveryOtherField() {
        val off = planPositionControl(123, 1, channels, null, false, 600, true)
        assertTrue(off.channels.all { it.settings.moduleSettings.positionPrecision == 0 })
        assertEquals(8, off.record.savedChannelsCount)
        assertTrue(positionControlMatches(off.record, position(600, true), off.channels))
        assertFalse(positionControlMatches(off.record, position(600, false), off.channels))
        val saved = off.record.toBuilder().setPending(false).build()
        val on = planPositionControl(123, 2, off.channels, saved, true, 600, true)
        assertEquals(channels, on.channels)
        assertEquals(12, on.channels[3].settings.moduleSettings.positionPrecision)
        assertTrue(on.channels[3].settings.moduleSettings.isMuted)
    }

    @Test
    fun restoringRejectsExternalChangesWrongNodeAndMissingBackup() {
        val off = planPositionControl(123, 1, channels, null, false, 0, false)
        val saved = off.record.toBuilder().setPending(false).build()
        val edited = off.channels.toMutableList()
        edited[3] = edited[3].toBuilder().setSettings(
            edited[3].settings.toBuilder().setName("different"),
        ).build()
        assertThrows(IllegalArgumentException::class.java) {
            planPositionControl(123, 2, edited, saved, true, 0, false)
        }
        val changedPrecision = off.channels.toMutableList()
        changedPrecision[3] = withPositionPrecision(changedPrecision[3], 8)
        assertThrows(IllegalArgumentException::class.java) {
            planPositionControl(123, 2, changedPrecision, saved, true, 0, false)
        }
        assertThrows(IllegalArgumentException::class.java) {
            planPositionControl(124, 2, off.channels, saved, true, 0, false)
        }
        assertThrows(IllegalArgumentException::class.java) {
            planPositionControl(123, 2, off.channels, null, true, 0, false)
        }
    }

    @Test
    fun verificationRejectsPartialOrUnexpectedChanges() {
        val off = planPositionControl(123, 1, channels, null, false, 600, true)
        assertFalse(positionControlMatches(off.record, position(600, true), channels))
        assertFalse(positionControlMatches(off.record, position(600, true), off.channels.dropLast(1)))
        assertFalse(positionControlMatches(off.record, position(601, true), off.channels))
    }

    @Test
    fun selectedChannelEnforcesRegularAndSmartLimits() {
        val public = MeshPositionSettings(true, 0, 13, 3600, true, 300)
        validatePositionSettings(public, 3)
        validatePositionSettings(public.copy(channel = 3, interval = 60, smartInterval = 60), 3)
        for (invalid in listOf(
            public.copy(interval = 0), public.copy(interval = 3599), public.copy(smartInterval = 299),
            public.copy(channel = 3, interval = 59), public.copy(channel = 3, smartInterval = 59),
            public.copy(channel = 2), public.copy(precision = 0), public.copy(precision = 33),
        )) assertThrows(IllegalArgumentException::class.java) { validatePositionSettings(invalid, 3) }
        for (role in listOf(2, 11)) {
            val router = Proto.DeviceConfig.newBuilder().setRole(role).build()
            assertThrows(IllegalArgumentException::class.java) { validatePositionSettings(public, 3, router) }
            validatePositionSettings(public.copy(interval = 43200), 3, router)
        }
    }

    @Test
    fun selectionDisablesOtherPositionsAndPreservesChannelFields() {
        val settings = MeshPositionSettings(true, 3, 12, 60, true, 60)
        val plan = planSelectedPositionControl(123, 1, channels, settings, 3, Proto.DeviceConfig.getDefaultInstance())
        assertEquals(listOf(0, 0, 0, 12, 0, 0, 0, 0), plan.channels.map { it.settings.moduleSettings.positionPrecision })
        assertEquals(channels[3], plan.channels[3])
        assertEquals(positionChannelSnapshot(channels[0]).identityHash, positionChannelSnapshot(plan.channels[0]).identityHash)
        val position = position(60, true).toBuilder().setBroadcastSmartMinimumIntervalSecs(60).build()
        assertTrue(positionControlMatches(plan.record, position, plan.channels))
        assertFalse(positionControlMatches(plan.record, position.toBuilder().setBroadcastSmartMinimumIntervalSecs(300).build(), plan.channels))
        val off = planSelectedPositionControl(123, 2, plan.channels, settings.copy(enabled = false), 3, Proto.DeviceConfig.getDefaultInstance())
        assertTrue(off.channels.all { it.settings.moduleSettings.positionPrecision == 0 })
    }

    private fun position(interval: Int, smart: Boolean): Proto.PositionConfig =
        Proto.PositionConfig.newBuilder().setPositionBroadcastSecs(interval)
            .setPositionBroadcastSmartEnabled(smart).build()
}
