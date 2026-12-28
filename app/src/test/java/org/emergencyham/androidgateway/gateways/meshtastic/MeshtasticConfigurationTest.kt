package org.emergencyham.androidgateway.gateways.meshtastic

import com.google.protobuf.ByteString
import org.emergencyham.androidgateway.gateways.meshtastic.proto.MeshtasticReceive as Proto
import org.junit.Assert.*
import org.junit.Test

class MeshtasticConfigurationTest {
    private val key = ByteString.copyFromUtf8("0123456789abcdef")
    private val lora = IntendedLoRa(true, 0, 0, 0, 0, 0f, 1, 0, 0f)
    private val intended = IntendedMeshtasticConfiguration("Gateway", "EHN", lora, "LongFast", 1, "EHN", key)

    @Test
    fun updatesPreserveUnknownFieldsAndVerifyControlledValues() {
        val owner = Proto.User.parseFrom(byteArrayOf(0x30, 0x01))
        val currentLoRa = Proto.LoRaConfig.parseFrom(byteArrayOf(0x40, 0x03, 0x48, 0x01))
        val primary = channel(0, 1, "Old", ByteString.EMPTY)
        val groupSettings = Proto.ChannelSettings.parseFrom(byteArrayOf(0x50, 0x7b))
        val group = Proto.Channel.newBuilder().setIndex(1).setRole(0).setSettings(groupSettings).build()

        assertEquals(
            listOf("node names", "LoRa settings", "primary channel", "group channel"),
            intended.mismatches(owner, currentLoRa, primary, group),
        )
        val updatedOwner = intended.updatedOwner(owner)
        val updatedLoRa = lora.applyTo(currentLoRa)
        val updatedPrimary = intended.updatedPrimaryChannel(primary)
        val updatedGroup = intended.updatedGroupChannel(group)
        assertTrue(intended.mismatches(updatedOwner, updatedLoRa, updatedPrimary, updatedGroup).isEmpty())
        assertTrue(updatedOwner.toByteArray().containsSequence(byteArrayOf(0x30, 0x01)))
        assertTrue(updatedLoRa.toByteArray().containsSequence(byteArrayOf(0x40, 0x03, 0x48, 0x01)))
        assertTrue(updatedGroup.settings.toByteArray().containsSequence(byteArrayOf(0x50, 0x7b)))
    }

    @Test
    fun keyMismatchIsReportedWithoutExposingEitherKey() {
        val actualKey = ByteString.copyFromUtf8("fedcba9876543210")
        val owner = Proto.User.newBuilder().setLongName("Gateway").setShortName("EHN").build()
        val actualLoRa = lora.applyTo(Proto.LoRaConfig.getDefaultInstance())
        val primary = channel(0, 1, "LongFast", ByteString.EMPTY)
        val group = channel(1, 2, "EHN", actualKey)
        val result = intended.mismatches(owner, actualLoRa, primary, group)
        assertEquals(listOf("group channel"), result)
        assertFalse(result.toString().contains(key.toStringUtf8()))
        assertFalse(result.toString().contains(actualKey.toStringUtf8()))
        assertFalse(intended.toString().contains(key.toStringUtf8()))
    }

    @Test
    fun primaryGroupAppliesNameAndKeyTogether() {
        val profile = IntendedMeshtasticConfiguration("Gateway", "EHN", lora, "EHN", 0, "EHN", key)
        val updated = profile.updatedPrimaryChannel(channel(0, 1, "Old", ByteString.EMPTY))
        assertEquals("EHN", updated.settings.name)
        assertEquals(key, updated.settings.psk)
        assertEquals(updated, profile.updatedGroupChannel(updated))
    }

    @Test
    fun profileRoundTripsWithoutPuttingKeyInToString() {
        val restored = IntendedMeshtasticConfiguration.decode(intended.encode())
        val owner = Proto.User.newBuilder().setLongName("Gateway").setShortName("EHN").build()
        val actualLoRa = lora.applyTo(Proto.LoRaConfig.getDefaultInstance())
        val primary = channel(0, 1, "LongFast", ByteString.EMPTY)
        val group = channel(1, 2, "EHN", key)
        assertTrue(restored.mismatches(owner, actualLoRa, primary, group).isEmpty())
        assertFalse(restored.toString().contains(key.toStringUtf8()))
        assertThrows(IllegalArgumentException::class.java) {
            IntendedMeshtasticConfiguration.decode("not base64!")
        }
    }

    @Test
    fun invalidProfileAndWrongChannelSnapshotAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            IntendedMeshtasticConfiguration("Gateway", "EHN", lora, "LongFast", 1, "EHN", ByteString.EMPTY)
        }
        assertThrows(IllegalArgumentException::class.java) {
            IntendedLoRa(true, 0, 0, 0, 0, Float.NaN, 1, 0, 0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            intended.updatedGroupChannel(channel(0, 1, "Wrong", key))
        }
        assertThrows(IllegalArgumentException::class.java) {
            IntendedMeshtasticConfiguration("Gateway", "\u00e9\u00e9x", lora, "", 1, "EHN", key)
        }
        assertThrows(IllegalArgumentException::class.java) {
            IntendedMeshtasticConfiguration("Gateway", "EHN", lora, "", 1, "EHN\u0000other", key)
        }
    }

    private fun channel(index: Int, role: Int, name: String, key: ByteString): Proto.Channel =
        Proto.Channel.newBuilder().setIndex(index).setRole(role)
            .setSettings(Proto.ChannelSettings.newBuilder().setName(name).setPsk(key)).build()

    private fun ByteArray.containsSequence(sequence: ByteArray): Boolean =
        indices.any { offset ->
            offset + sequence.size <= size && sequence.indices.all { this[offset + it] == sequence[it] }
        }
}
