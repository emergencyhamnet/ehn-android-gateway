package org.emergencyham.androidgateway.gateways.meshcore

internal class MeshCoreSerialFraming(
    private val onFrame: (ByteArray) -> Unit,
    private val onInvalidLength: (Int) -> Unit,
) {
    private var phase = 0
    private var length = 0
    private var position = 0
    private val payload = ByteArray(MAX_FRAME_SIZE)

    fun reset() {
        payload.fill(0)
        phase = 0
        length = 0
        position = 0
    }

    fun accept(bytes: ByteArray) {
        for (byte in bytes) {
            val value = byte.toInt() and 0xff
            when (phase) {
                0 -> if (value == 0x3e) phase = 1
                1 -> {
                    length = value
                    phase = 2
                }
                2 -> {
                    length = length or (value shl 8)
                    if (length !in 1..MAX_FRAME_SIZE) {
                        val invalid = length
                        reset()
                        onInvalidLength(invalid)
                    } else {
                        position = 0
                        phase = 3
                    }
                }
                3 -> {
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
        const val MAX_FRAME_SIZE = 300

        fun encode(payload: ByteArray): ByteArray {
            require(payload.size in 1..MAX_FRAME_SIZE) { "Invalid MeshCore frame size." }
            return byteArrayOf(0x3c, payload.size.toByte(), (payload.size shr 8).toByte()) + payload
        }
    }
}
