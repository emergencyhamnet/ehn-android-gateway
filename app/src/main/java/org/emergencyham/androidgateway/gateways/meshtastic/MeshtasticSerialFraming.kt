package org.emergencyham.androidgateway.gateways.meshtastic

class MeshtasticSerialFraming(
    private val onFrame: (ByteArray) -> Unit,
    private val onInvalidLength: (Int) -> Unit,
) {
    private var phase = 0
    private var length = 0
    private var position = 0
    private val payload = ByteArray(MAX_FRAME_SIZE)

    fun reset() {
        phase = 0
        length = 0
        position = 0
    }

    fun accept(bytes: ByteArray) {
        for (byte in bytes) {
            val value = byte.toInt() and 0xff
            when (phase) {
                0 -> if (value == START_1) phase = 1
                1 -> phase = when (value) {
                    START_2 -> 2
                    START_1 -> 1
                    else -> 0
                }
                2 -> {
                    length = value shl 8
                    phase = 3
                }
                3 -> {
                    length = length or value
                    if (length !in 1..MAX_FRAME_SIZE) {
                        val invalidLength = length
                        reset()
                        onInvalidLength(invalidLength)
                    } else {
                        position = 0
                        phase = 4
                    }
                }
                4 -> {
                    payload[position++] = byte
                    if (position == length) {
                        val frame = payload.copyOf(length)
                        reset()
                        onFrame(frame)
                    }
                }
            }
        }
    }

    companion object {
        const val MAX_FRAME_SIZE = 512
        private const val START_1 = 0x94
        private const val START_2 = 0xc3

        fun encode(payload: ByteArray): ByteArray {
            require(payload.size in 1..MAX_FRAME_SIZE) { "Invalid Meshtastic API frame size." }
            return byteArrayOf(
                START_1.toByte(), START_2.toByte(),
                (payload.size shr 8).toByte(), payload.size.toByte(),
            ) + payload
        }
    }
}
