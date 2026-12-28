package org.emergencyham.androidgateway.gateways.meshcore

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.Base64

data class MeshCoreConfiguration(
    val nodePublicKey: String,
    val name: String,
    val frequencyKhz: Long,
    val bandwidthHz: Long,
    val spreadingFactor: Int,
    val codingRate: Int,
    val advertLocationPolicy: Int,
    val telemetryBase: Int,
    val telemetryLocation: Int,
    val telemetryEnvironment: Int,
) {
    init {
        require(nodePublicKey.matches(Regex("[0-9a-f]{64}"))) { "Invalid MeshCore node identity." }
        require(name.isNotBlank() && '\u0000' !in name && name.toByteArray(Charsets.UTF_8).size <= 31) {
            "Node name must be 1 to 31 UTF-8 bytes without NUL."
        }
        require(frequencyKhz in 150_000L..2_500_000L && bandwidthHz in 7_000L..500_000L &&
            spreadingFactor in 5..12 && codingRate in 5..8) { "Invalid MeshCore radio settings." }
        require(advertLocationPolicy in 0..1 &&
            telemetryBase in 0..2 && telemetryLocation in 0..2 && telemetryEnvironment in 0..2) {
            "Invalid MeshCore location or telemetry settings."
        }
    }

    fun matches(state: MeshCoreState): Boolean {
        val radio = state.radioSnapshot ?: return false
        return state.nodePublicKey == nodePublicKey && state.nodeName == name &&
            radio.frequencyKhz == frequencyKhz && radio.bandwidthHz == bandwidthHz &&
            radio.spreadingFactor == spreadingFactor && radio.codingRate == codingRate &&
            radio.advertLocationPolicy == advertLocationPolicy && radio.telemetryBase == telemetryBase &&
            radio.telemetryLocation == telemetryLocation && radio.telemetryEnvironment == telemetryEnvironment
    }

    internal fun repairCommands(state: MeshCoreState): List<ByteArray> {
        require(state.nodePublicKey == nodePublicKey) { "Saved profile belongs to a different MeshCore node." }
        require((state.protocolVersion ?: 0) >= 9) { "MeshCore companion protocol does not support safe profile repair." }
        val radio = requireNotNull(state.radioSnapshot) { "MeshCore radio settings are unavailable." }
        return buildList {
            if (state.nodeName != name) add(byteArrayOf(8) + name.toByteArray(Charsets.UTF_8))
            if (radio.frequencyKhz != frequencyKhz || radio.bandwidthHz != bandwidthHz ||
                radio.spreadingFactor != spreadingFactor || radio.codingRate != codingRate
            ) {
                val repeat = requireNotNull(radio.clientRepeat) { "Client repeat is unavailable; radio repair is blocked." }
                fun littleEndian(value: Long) = ByteArray(4) { (value ushr (8 * it)).toByte() }
                add(byteArrayOf(11) + littleEndian(frequencyKhz) + littleEndian(bandwidthHz) +
                    byteArrayOf(spreadingFactor.toByte(), codingRate.toByte(), if (repeat) 1 else 0))
            }
            if (radio.advertLocationPolicy != advertLocationPolicy || radio.telemetryBase != telemetryBase ||
                radio.telemetryLocation != telemetryLocation || radio.telemetryEnvironment != telemetryEnvironment
            ) {
                val telemetry = telemetryBase or (telemetryLocation shl 2) or (telemetryEnvironment shl 4)
                add(byteArrayOf(38, radio.manualContactAdd.toByte(), telemetry.toByte(), advertLocationPolicy.toByte()))
            }
        }
    }

    fun encode(): String {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use {
            it.writeInt(1)
            it.writeUTF(nodePublicKey)
            it.writeUTF(name)
            it.writeLong(frequencyKhz)
            it.writeLong(bandwidthHz)
            it.writeInt(spreadingFactor)
            it.writeInt(codingRate)
            it.writeInt(advertLocationPolicy)
            it.writeInt(telemetryBase)
            it.writeInt(telemetryLocation)
            it.writeInt(telemetryEnvironment)
        }
        return Base64.getEncoder().encodeToString(bytes.toByteArray())
    }

    companion object {
        fun decode(encoded: String): MeshCoreConfiguration = try {
            DataInputStream(ByteArrayInputStream(Base64.getDecoder().decode(encoded))).use {
                require(it.readInt() == 1) { "Unsupported MeshCore profile version." }
                val profile = MeshCoreConfiguration(
                    it.readUTF(), it.readUTF(), it.readLong(), it.readLong(),
                    it.readInt(), it.readInt(), it.readInt(), it.readInt(), it.readInt(), it.readInt(),
                )
                require(it.available() == 0) { "Unexpected MeshCore profile data." }
                profile
            }
        } catch (error: IOException) {
            throw IllegalArgumentException("Invalid MeshCore profile.", error)
        }
    }
}
