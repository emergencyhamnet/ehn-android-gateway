package org.emergencyham.androidgateway.gateways.kv4p

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

data class Kv4pRadioConfiguration(
    val txFrequencyMhz: Float = 144.390f,
    val rxFrequencyMhz: Float = 144.390f,
    val bandwidth: Int = 1,
    val ctcssTx: Int = 0,
    val ctcssRx: Int = 0,
    val squelch: Int = 0,
    val highPower: Boolean = true,
    val rssiEnabled: Boolean = false,
    val preFilter: Boolean = false,
    val highPassFilter: Boolean = false,
    val lowPassFilter: Boolean = false,
    val txAllowed: Boolean = true,
    val statusReportsEnabled: Boolean = true,
)

enum class Kv4pRadioReadiness {
    WAITING_FOR_STATE,
    CONFIGURING,
    VERIFYING,
    READY,
    BLOCKED,
}

data class Kv4pRadioValidation(
    val ready: Boolean,
    val mismatches: List<String>,
) {
    companion object {
        fun validate(
            state: Kv4pRadioState,
            expected: Kv4pRadioConfiguration,
        ): Kv4pRadioValidation {
            val mismatches = buildList {
                if (!state.radioConfigValid) add("radio configuration is not marked valid")
                state.txFrequencyMhz.let {
                    if (it == null || abs(it - expected.txFrequencyMhz) > FREQUENCY_TOLERANCE_MHZ) {
                        add("TX frequency")
                    }
                }
                state.rxFrequencyMhz.let {
                    if (it == null || abs(it - expected.rxFrequencyMhz) > FREQUENCY_TOLERANCE_MHZ) {
                        add("RX frequency")
                    }
                }
                if (state.bandwidth != expected.bandwidth) add("bandwidth")
                if (state.ctcssTx != expected.ctcssTx) add("TX CTCSS")
                if (state.ctcssRx != expected.ctcssRx) add("RX CTCSS")
                if (state.squelch != expected.squelch) add("squelch")
                if (state.highPower != expected.highPower) add("power")
                if (state.rssiEnabled != expected.rssiEnabled) add("RSSI reporting")
                if (state.preFilter != expected.preFilter) add("pre-filter")
                if (state.highPassFilter != expected.highPassFilter) add("high-pass filter")
                if (state.lowPassFilter != expected.lowPassFilter) add("low-pass filter")
                if (state.txAllowed != expected.txAllowed) add("KV4P TX permission")
                if (state.statusReportsEnabled != expected.statusReportsEnabled) {
                    add("status reporting")
                }
                state.minFrequencyMhz?.let { minimum ->
                    if (expected.txFrequencyMhz < minimum) add("TX frequency below RF range")
                    if (expected.rxFrequencyMhz < minimum) add("RX frequency below RF range")
                }
                state.maxFrequencyMhz?.let { maximum ->
                    if (expected.txFrequencyMhz > maximum) add("TX frequency above RF range")
                    if (expected.rxFrequencyMhz > maximum) add("RX frequency above RF range")
                }
                if (state.lastError != 0) add("radio error ${state.lastError ?: "unknown"}")
            }
            return Kv4pRadioValidation(mismatches.isEmpty(), mismatches)
        }

        private const val FREQUENCY_TOLERANCE_MHZ = 0.001f
    }
}

data class Kv4pRadioState(
    val supported: Boolean = false,
    val protocolVersion: Int? = null,
    val firmwareVersion: Int? = null,
    val rfModuleType: Int? = null,
    val minFrequencyMhz: Float? = null,
    val maxFrequencyMhz: Float? = null,
    val deviceName: String? = null,
    val chipId: Int? = null,
    val appliedSequence: Long? = null,
    val txFrequencyMhz: Float? = null,
    val rxFrequencyMhz: Float? = null,
    val bandwidth: Int? = null,
    val ctcssTx: Int? = null,
    val ctcssRx: Int? = null,
    val squelch: Int? = null,
    val txAllowed: Boolean = false,
    val statusReportsEnabled: Boolean = false,
    val txActive: Boolean = false,
    val squelched: Boolean = false,
    val rssi: Int? = null,
    val radioConfigValid: Boolean = false,
    val highPower: Boolean = false,
    val rssiEnabled: Boolean = false,
    val preFilter: Boolean = false,
    val highPassFilter: Boolean = false,
    val lowPassFilter: Boolean = false,
    val radioModuleStatus: Int? = null,
    val lastError: Int? = null,
    val mode: Int? = null,
    val lastUpdatedAt: Long = 0L,
)

sealed interface Kv4pControlEvent {
    data class State(val state: Kv4pRadioState) : Kv4pControlEvent
    data object Unsupported : Kv4pControlEvent
}

object Kv4pControlProtocol {
    private const val COMMAND_HELLO = 0x06
    private const val COMMAND_DEVICE_STATE = 0x0B
    private const val COMMAND_DEVICE_IDENTITY = 0x10

    fun decode(payload: ByteArray, previous: Kv4pRadioState): Kv4pControlEvent {
        if (payload.size < 6) return Kv4pControlEvent.Unsupported
        if (payload.copyOfRange(0, 4).decodeToString() != "KV4P" || payload[4].toUByte().toInt() != 1) {
            return Kv4pControlEvent.Unsupported
        }

        val command = payload[5].toInt() and 0xFF
        val commandPayload = payload.copyOfRange(6, payload.size)
        return when (command) {
            COMMAND_HELLO -> decodeHello(commandPayload)
            COMMAND_DEVICE_STATE -> decodeDeviceState(commandPayload, previous)
            COMMAND_DEVICE_IDENTITY -> decodeIdentity(commandPayload, previous)
            else -> Kv4pControlEvent.Unsupported
        }
    }

    fun desiredStateFrame(
        sequence: Long,
        configuration: Kv4pRadioConfiguration,
    ): ByteArray {
        var flags = 1
        if (configuration.highPower) flags = flags or (1 shl 3)
        if (configuration.rssiEnabled) flags = flags or (1 shl 4)
        if (configuration.preFilter) flags = flags or (1 shl 5)
        if (configuration.highPassFilter) flags = flags or (1 shl 6)
        if (configuration.lowPassFilter) flags = flags or (1 shl 7)
        if (configuration.txAllowed) flags = flags or (1 shl 11)
        if (configuration.statusReportsEnabled) flags = flags or (1 shl 12)
        val desiredState = ByteBuffer.allocate(22)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(sequence.toInt())
            .putInt(-1)
            .putShort(flags.toShort())
            .put(configuration.bandwidth.toByte())
            .putFloat(configuration.txFrequencyMhz)
            .putFloat(configuration.rxFrequencyMhz)
            .put(configuration.ctcssTx.toByte())
            .put(configuration.squelch.toByte())
            .put(configuration.ctcssRx.toByte())
            .array()
        val payload = "KV4P".encodeToByteArray() +
            byteArrayOf(1, 0x0D) +
            desiredState
        return encodeSetHardware(payload)
    }

    private fun decodeHello(payload: ByteArray): Kv4pControlEvent {
        if (payload.size < 17) return Kv4pControlEvent.Unsupported
        val buffer = payload.leBuffer()
        val firmwareVersion = buffer.short.toInt() and 0xFFFF
        buffer.get() // radio module status
        buffer.int // window size
        val rfModuleType = buffer.get().toInt() and 0xFF
        val minFrequency = buffer.float
        val maxFrequency = buffer.float
        val features = buffer.get().toInt() and 0xFF
        val base = Kv4pRadioState(
            supported = true,
            protocolVersion = 1,
            firmwareVersion = firmwareVersion,
            rfModuleType = rfModuleType,
            minFrequencyMhz = minFrequency,
            maxFrequencyMhz = maxFrequency,
            lastUpdatedAt = System.currentTimeMillis(),
        )
        return if (payload.size >= 43) {
            decodeDeviceState(payload.copyOfRange(17, payload.size), base)
        } else {
            Kv4pControlEvent.State(base.copy(supported = features >= 0))
        }
    }

    private fun decodeIdentity(
        payload: ByteArray,
        previous: Kv4pRadioState,
    ): Kv4pControlEvent {
        if (payload.size < 5) return Kv4pControlEvent.Unsupported
        val buffer = payload.leBuffer()
        val chipId = buffer.int and 0xFFFFFF
        val length = buffer.get().toInt() and 0xFF
        if (length > 24 || payload.size < 5 + length) return Kv4pControlEvent.Unsupported
        val name = payload.copyOfRange(5, 5 + length).decodeToString()
        return Kv4pControlEvent.State(
            previous.copy(
                supported = true,
                protocolVersion = 1,
                chipId = chipId,
                deviceName = name,
                lastUpdatedAt = System.currentTimeMillis(),
            ),
        )
    }

    private fun decodeDeviceState(
        payload: ByteArray,
        previous: Kv4pRadioState,
    ): Kv4pControlEvent {
        if (payload.size < 26) return Kv4pControlEvent.Unsupported
        val buffer = payload.leBuffer()
        val appliedSequence = buffer.int.toLong() and 0xFFFFFFFFL
        buffer.int // memory id
        val flags = buffer.short.toInt() and 0xFFFF
        val bandwidth = buffer.get().toInt() and 0xFF
        val txFrequency = buffer.float
        val rxFrequency = buffer.float
        val ctcssTx = buffer.get().toInt() and 0xFF
        val squelch = buffer.get().toInt() and 0xFF
        val ctcssRx = buffer.get().toInt() and 0xFF
        val radioModuleStatus = buffer.get().toInt()
        val mode = buffer.get().toInt() and 0xFF
        val lastError = buffer.get().toInt() and 0xFF
        val rssi = buffer.get().toInt() and 0xFF
        return Kv4pControlEvent.State(
            previous.copy(
                supported = true,
                protocolVersion = 1,
                appliedSequence = appliedSequence,
                txFrequencyMhz = txFrequency.takeIf { it.isFinite() },
                rxFrequencyMhz = rxFrequency.takeIf { it.isFinite() },
                bandwidth = bandwidth,
                ctcssTx = ctcssTx,
                ctcssRx = ctcssRx,
                squelch = squelch,
                txAllowed = flags and (1 shl 11) != 0,
                radioConfigValid = flags and 1 != 0,
                highPower = flags and (1 shl 3) != 0,
                rssiEnabled = flags and (1 shl 4) != 0,
                preFilter = flags and (1 shl 5) != 0,
                highPassFilter = flags and (1 shl 6) != 0,
                lowPassFilter = flags and (1 shl 7) != 0,
                statusReportsEnabled = flags and (1 shl 12) != 0,
                txActive = flags and (1 shl 9) != 0,
                squelched = flags and (1 shl 10) != 0,
                radioModuleStatus = radioModuleStatus,
                mode = mode,
                lastError = lastError,
                rssi = rssi,
                lastUpdatedAt = System.currentTimeMillis(),
            ),
        )
    }

    private fun ByteArray.leBuffer(): ByteBuffer =
        ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)

    private fun encodeSetHardware(payload: ByteArray): ByteArray {
        val escaped = ArrayList<Byte>(payload.size + 4)
        escaped += 0xC0.toByte()
        escaped += 0x06
        payload.forEach {
            when (it.toInt() and 0xFF) {
                0xC0 -> {
                    escaped += 0xDB.toByte()
                    escaped += 0xDC.toByte()
                }
                0xDB -> {
                    escaped += 0xDB.toByte()
                    escaped += 0xDD.toByte()
                }
                else -> escaped += it
            }
        }
        escaped += 0xC0.toByte()
        return escaped.toByteArray()
    }
}

