package org.emergencyham.androidgateway.gateways.meshtastic

import com.google.protobuf.ByteString
import java.util.Base64
import org.emergencyham.androidgateway.gateways.meshtastic.proto.MeshtasticReceive as Proto

data class IntendedLoRa(
    val usePreset: Boolean,
    val modemPreset: Int,
    val bandwidth: Int,
    val spreadFactor: Int,
    val codingRate: Int,
    val frequencyOffset: Float,
    val region: Int,
    val channelNum: Int,
    val overrideFrequency: Float,
) {
    init {
        require(region > 0) { "Select a Meshtastic region." }
        require(modemPreset >= 0 && bandwidth >= 0 && spreadFactor >= 0 && codingRate >= 0 && channelNum >= 0) {
            "Meshtastic modem and channel values must not be negative."
        }
        require(frequencyOffset.isFinite() && overrideFrequency.isFinite() && overrideFrequency >= 0f) {
            "Meshtastic frequencies must be finite and the override must not be negative."
        }
    }

    fun applyTo(current: Proto.LoRaConfig): Proto.LoRaConfig =
        current.toBuilder()
            .setUsePreset(usePreset)
            .setModemPreset(modemPreset)
            .setBandwidth(bandwidth)
            .setSpreadFactor(spreadFactor)
            .setCodingRate(codingRate)
            .setFrequencyOffset(frequencyOffset)
            .setRegion(region)
            .setChannelNum(channelNum)
            .setOverrideFrequency(overrideFrequency)
            .build()

    fun matches(current: Proto.LoRaConfig): Boolean =
        current.usePreset == usePreset &&
            current.modemPreset == modemPreset &&
            current.bandwidth == bandwidth &&
            current.spreadFactor == spreadFactor &&
            current.codingRate == codingRate &&
            current.frequencyOffset == frequencyOffset &&
            current.region == region &&
            current.channelNum == channelNum &&
            current.overrideFrequency == overrideFrequency
}

class IntendedMeshtasticConfiguration(
    val longName: String,
    val shortName: String,
    val lora: IntendedLoRa,
    val primaryChannelName: String,
    val groupChannelIndex: Int,
    val groupChannelName: String,
    private val groupChannelKey: ByteString,
) {
    init {
        require(longName.isNotBlank() && shortName.isNotBlank()) { "Enter both node names." }
        require(longName.validWireName(39) && shortName.validWireName(4)) {
            "Node names must fit within 39 and 4 UTF-8 bytes and cannot contain NUL."
        }
        require(groupChannelIndex in 0..7) { "Meshtastic channel index must be between 0 and 7." }
        require(groupChannelName.isNotBlank()) { "Enter the group channel name." }
        require(primaryChannelName.validWireName(11) && groupChannelName.validWireName(11)) {
            "Channel names must fit within 11 UTF-8 bytes and cannot contain NUL."
        }
        require(groupChannelKey.size() in setOf(16, 32)) { "The group channel key must contain 16 or 32 bytes." }
        require(groupChannelIndex != 0 || primaryChannelName == groupChannelName) {
            "The primary and group channel names must match when using channel 0."
        }
    }

    private fun String.validWireName(maxBytes: Int): Boolean =
        '\u0000' !in this && toByteArray(Charsets.UTF_8).size <= maxBytes

    fun mismatches(
        owner: Proto.User,
        currentLoRa: Proto.LoRaConfig,
        primaryChannel: Proto.Channel,
        groupChannel: Proto.Channel,
    ): List<String> = buildList {
        require(primaryChannel.index == 0) { "Missing primary channel snapshot." }
        require(groupChannel.index == groupChannelIndex) { "Missing group channel snapshot." }
        if (owner.longName != longName || owner.shortName != shortName) add("node names")
        if (!lora.matches(currentLoRa)) add("LoRa settings")
        if (primaryChannel.role != 1 || !primaryChannel.hasSettings() ||
            primaryChannel.settings.name != primaryChannelName
        ) add("primary channel")
        val groupRole = if (groupChannelIndex == 0) 1 else 2
        if (groupChannel.role != groupRole || groupChannel.settings.name != groupChannelName ||
            groupChannel.settings.psk != groupChannelKey
        ) add("group channel")
    }

    fun updatedOwner(current: Proto.User): Proto.User =
        current.toBuilder().setLongName(longName).setShortName(shortName).build()

    fun updatedPrimaryChannel(current: Proto.Channel): Proto.Channel {
        require(current.index == 0) { "Missing primary channel snapshot." }
        val settings = current.settings.toBuilder().setName(primaryChannelName)
        if (groupChannelIndex == 0) settings.setPsk(groupChannelKey)
        return current.toBuilder().setRole(1).setSettings(settings).build()
    }

    fun updatedGroupChannel(current: Proto.Channel): Proto.Channel {
        require(current.index == groupChannelIndex) { "Missing group channel snapshot." }
        return current.toBuilder()
            .setRole(if (groupChannelIndex == 0) 1 else 2)
            .setSettings(current.settings.toBuilder().setName(groupChannelName).setPsk(groupChannelKey))
            .build()
    }

    fun groupKeyBase64(): String = Base64.getEncoder().encodeToString(groupChannelKey.toByteArray())

    fun encode(): String = Base64.getEncoder().encodeToString(
        Proto.StoredMeshtasticProfile.newBuilder()
            .setVersion(1)
            .setLongName(longName)
            .setShortName(shortName)
            .setLora(lora.applyTo(Proto.LoRaConfig.getDefaultInstance()))
            .setPrimaryChannelName(primaryChannelName)
            .setGroupChannelIndex(groupChannelIndex)
            .setGroupChannelName(groupChannelName)
            .setGroupChannelKey(groupChannelKey)
            .build().toByteArray(),
    )

    companion object {
        fun decode(encoded: String): IntendedMeshtasticConfiguration {
            val stored = Proto.StoredMeshtasticProfile.parseFrom(Base64.getDecoder().decode(encoded))
            require(stored.version == 1 && stored.hasLora()) { "Unsupported or incomplete Meshtastic profile." }
            val lora = stored.lora
            return IntendedMeshtasticConfiguration(
                stored.longName,
                stored.shortName,
                IntendedLoRa(
                    lora.usePreset, lora.modemPreset, lora.bandwidth, lora.spreadFactor,
                    lora.codingRate, lora.frequencyOffset, lora.region, lora.channelNum,
                    lora.overrideFrequency,
                ),
                stored.primaryChannelName,
                stored.groupChannelIndex,
                stored.groupChannelName,
                stored.groupChannelKey,
            )
        }
    }
}
