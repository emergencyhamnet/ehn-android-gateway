package org.emergencyham.androidgateway.gateways.meshtastic

import android.content.Context
import com.google.protobuf.ByteString
import java.security.MessageDigest
import java.util.Base64
import org.emergencyham.androidgateway.gateways.meshtastic.proto.MeshtasticReceive as Proto

internal interface MeshtasticPositionJournal {
    fun load(): Result<Proto.StoredPositionControl?>
    fun save(record: Proto.StoredPositionControl): Result<Unit>
    fun clear(): Result<Unit>
}

internal object UnavailableMeshtasticPositionJournal : MeshtasticPositionJournal {
    override fun load(): Result<Proto.StoredPositionControl?> = Result.success(null)
    override fun save(record: Proto.StoredPositionControl): Result<Unit> =
        Result.failure(IllegalStateException("Persistent position tracking is unavailable."))
    override fun clear(): Result<Unit> =
        Result.failure(IllegalStateException("Persistent position tracking is unavailable."))
}

internal class PreferencesMeshtasticPositionJournal(context: Context) : MeshtasticPositionJournal {
    private val preferences = context.applicationContext.getSharedPreferences("meshtastic_position", Context.MODE_PRIVATE)

    override fun load(): Result<Proto.StoredPositionControl?> = runCatching {
        val encoded = preferences.getString("control", null) ?: return@runCatching null
        val record = Proto.StoredPositionControl.parseFrom(Base64.getDecoder().decode(encoded))
        require(record.version == 1) { "Unsupported position control record." }
        record
    }

    override fun save(record: Proto.StoredPositionControl): Result<Unit> = runCatching {
        val encoded = Base64.getEncoder().encodeToString(record.toByteArray())
        check(preferences.edit().putString("control", encoded).commit()) { "Could not persist position control record." }
    }

    override fun clear(): Result<Unit> = runCatching {
        check(preferences.edit().remove("control").commit()) { "Could not clear position control record." }
    }
}

internal fun positionChannelSnapshot(channel: Proto.Channel): Proto.StoredPositionChannel {
    val normalized = channel.toBuilder()
    if (channel.hasSettings() && channel.settings.hasModuleSettings()) {
        normalized.setSettings(
            channel.settings.toBuilder().setModuleSettings(
                channel.settings.moduleSettings.toBuilder().clearPositionPrecision(),
            ),
        )
    }
    return Proto.StoredPositionChannel.newBuilder()
        .setIndex(channel.index)
        .setPrecision(channel.settings.moduleSettings.positionPrecision)
        .setIdentityHash(ByteString.copyFrom(MessageDigest.getInstance("SHA-256").digest(normalized.build().toByteArray())))
        .build()
}

internal fun withPositionPrecision(channel: Proto.Channel, precision: Int): Proto.Channel =
    channel.toBuilder().setSettings(
        channel.settings.toBuilder().setModuleSettings(
            channel.settings.moduleSettings.toBuilder().setPositionPrecision(precision),
        ),
    ).build()

internal data class PositionControlPlan(
    val channels: List<Proto.Channel>,
    val record: Proto.StoredPositionControl,
)

internal class PositionRestoreConflict : IllegalArgumentException(
    "Channels changed while position broadcasting was off; the saved settings cannot be restored safely.",
)

internal fun planPositionControl(
    node: Int,
    rebootCount: Int,
    channels: List<Proto.Channel>,
    saved: Proto.StoredPositionControl?,
    enabled: Boolean,
    interval: Int,
    smart: Boolean,
): PositionControlPlan {
    require(node != 0) { "Node identity is required." }
    require(interval >= 0) { "Position interval must not be negative." }
    require(channels.map { it.index } == (0..7).toList()) { "A fresh snapshot of all eight channels is required." }
    val current = channels.map(::positionChannelSnapshot)
    require(current.all { it.precision in 0..32 }) { "A channel has an invalid position precision." }
    if (saved != null) {
        require(saved.version == 1 && !saved.pending && saved.nodeNumber == node &&
            saved.savedChannelsCount == 8
        ) { "Stored position control belongs to another node or an unfinished change." }
        require(saved.savedChannelsList.map { it.index } == (0..7).toList() &&
            saved.savedChannelsList.all { it.precision in 0..32 && it.identityHash.size() == 32 }
        ) { "Invalid saved channel positions." }
        if (!current.zip(saved.savedChannelsList).all { (now, before) ->
                now.identityHash == before.identityHash && now.precision == 0
            }
        ) throw PositionRestoreConflict()
    }
    val backup = saved?.savedChannelsList ?: if (!enabled && current.any { it.precision != 0 }) current else emptyList()
    if (enabled && backup.isEmpty()) {
        require(current.any { it.precision != 0 }) {
            "No saved channel position settings exist. Enable position sharing in the Meshtastic app first."
        }
    }
    val target = channels.mapIndexed { index, channel ->
        val precision = when {
            !enabled -> 0
            backup.isNotEmpty() -> backup[index].precision
            else -> current[index].precision
        }
        if (precision == current[index].precision) channel else withPositionPrecision(channel, precision)
    }
    val record = Proto.StoredPositionControl.newBuilder()
        .setVersion(1).setNodeNumber(node).setRebootCount(rebootCount).setPending(true)
        .setTargetEnabled(enabled).setTargetInterval(interval).setTargetSmart(smart)
        .addAllSavedChannels(backup).addAllExpectedChannels(target.map(::positionChannelSnapshot))
        .build()
    return PositionControlPlan(target, record)
}

internal fun positionControlMatches(
    record: Proto.StoredPositionControl,
    position: Proto.PositionConfig,
    channels: List<Proto.Channel>,
): Boolean =
    record.targetInterval == position.positionBroadcastSecs &&
        positionControlMatchesExceptInterval(record, position, channels)

internal fun positionControlMatchesExceptInterval(
    record: Proto.StoredPositionControl,
    position: Proto.PositionConfig,
    channels: List<Proto.Channel>,
): Boolean =
    record.version == 1 && record.pending &&
        record.targetSmart == position.positionBroadcastSmartEnabled &&
        (!record.hasIntended() || record.intended.smartInterval == position.broadcastSmartMinimumIntervalSecs) &&
        channels.size == 8 && record.expectedChannelsCount == 8 &&
        channels.map(::positionChannelSnapshot) == record.expectedChannelsList

data class MeshPositionSettings(
    val enabled: Boolean,
    val channel: Int,
    val precision: Int,
    val interval: Int,
    val smart: Boolean,
    val smartInterval: Int,
) {
    internal fun toProto(): Proto.IntendedPositionSettings = Proto.IntendedPositionSettings.newBuilder()
        .setEnabled(enabled).setChannel(channel).setPrecision(precision)
        .setInterval(interval).setSmart(smart).setSmartInterval(smartInterval).build()

    companion object {
        internal fun fromProto(value: Proto.IntendedPositionSettings) = MeshPositionSettings(
            value.enabled, value.channel, value.precision, value.interval, value.smart, value.smartInterval,
        )
    }
}

internal fun validatePositionSettings(
    settings: MeshPositionSettings,
    groupChannel: Int,
    device: Proto.DeviceConfig? = null,
) {
    require(groupChannel in 1..7) { "The EHN group must be a separate channel (1-7)." }
    require(settings.channel == 0 || settings.channel == groupChannel) {
        "Select only the public channel or the current EHN group channel."
    }
    require(settings.precision in 1..32) { "Position precision must be between 1 and 32 bits." }
    require(device == null || device.role in 0..12) { "Node role is not recognized; cannot validate its position interval." }
    val minimum = if (settings.channel == 0) {
        if (device?.role == 2 || device?.role == 11) 43_200 else 3_600
    } else 60
    val smartMinimum = if (settings.channel == 0) 300 else 60
    require(settings.interval >= minimum) {
        "${if (settings.channel == 0) "Public" else "Group"} broadcast interval must be at least $minimum seconds."
    }
    require(settings.smartInterval >= smartMinimum) {
        "${if (settings.channel == 0) "Public" else "Group"} smart interval must be at least $smartMinimum seconds."
    }
}

internal fun planSelectedPositionControl(
    node: Int,
    rebootCount: Int,
    channels: List<Proto.Channel>,
    settings: MeshPositionSettings,
    groupChannel: Int,
    device: Proto.DeviceConfig,
): PositionControlPlan {
    validatePositionSettings(settings, groupChannel, device)
    require(node != 0) { "Node identity is required." }
    require(channels.map { it.index } == (0..7).toList()) { "A fresh snapshot of all eight channels is required." }
    val selected = channels[settings.channel]
    require(selected.hasSettings() && selected.role == if (settings.channel == 0) 1 else 2) {
        "The selected position channel is not enabled with the expected role."
    }
    val target = channels.map { channel ->
        val precision = if (settings.enabled && channel.index == settings.channel) settings.precision else 0
        if (channel.settings.moduleSettings.positionPrecision == precision) channel else withPositionPrecision(channel, precision)
    }
    val record = Proto.StoredPositionControl.newBuilder()
        .setVersion(1).setNodeNumber(node).setRebootCount(rebootCount).setPending(true)
        .setTargetEnabled(settings.enabled).setTargetInterval(settings.interval).setTargetSmart(settings.smart)
        .setIntended(settings.toProto()).addAllExpectedChannels(target.map(::positionChannelSnapshot)).build()
    return PositionControlPlan(target, record)
}

internal fun intendedPositionMatches(
    settings: MeshPositionSettings,
    position: Proto.PositionConfig,
    channels: List<Proto.Channel>,
): Boolean =
    position.positionBroadcastSecs == settings.interval &&
        position.positionBroadcastSmartEnabled == settings.smart &&
        position.broadcastSmartMinimumIntervalSecs == settings.smartInterval &&
        channels.map { it.index } == (0..7).toList() &&
        channels.all {
            it.settings.moduleSettings.positionPrecision ==
                if (settings.enabled && it.index == settings.channel) settings.precision else 0
        }

