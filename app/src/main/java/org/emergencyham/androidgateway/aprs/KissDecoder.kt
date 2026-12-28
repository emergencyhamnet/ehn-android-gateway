package org.emergencyham.androidgateway.aprs

private const val FEND = 0xC0
private const val FESC = 0xDB
private const val TFEND = 0xDC
private const val TFESC = 0xDD
private const val MAX_FRAME_BYTES = 512

data class KissFrame(
    val port: Int,
    val command: Int,
    val payload: ByteArray,
)

class KissStreamDecoder {
    private var inFrame = false
    private var escaped = false
    private var discarding = false
    private val buffer = ArrayList<Int>(MAX_FRAME_BYTES)
    var malformedCount: Int = 0
        private set

    fun feed(data: ByteArray): List<KissFrame> {
        val frames = mutableListOf<KissFrame>()
        data.forEach { signedByte ->
            val value = signedByte.toInt() and 0xFF
            if (value == FEND) {
                if (inFrame && !discarding && buffer.isNotEmpty()) {
                    val command = buffer.first()
                    frames += KissFrame(
                        port = (command ushr 4) and 0x0F,
                        command = command and 0x0F,
                        payload = buffer.drop(1).map(Int::toByte).toByteArray(),
                    )
                }
                inFrame = true
                escaped = false
                discarding = false
                buffer.clear()
                return@forEach
            }

            if (!inFrame || discarding) {
                return@forEach
            }

            if (escaped) {
                when (value) {
                    TFEND -> buffer += FEND
                    TFESC -> buffer += FESC
                    else -> rejectFrame()
                }
                escaped = false
            } else if (value == FESC) {
                escaped = true
            } else {
                buffer += value
            }

            if (buffer.size > MAX_FRAME_BYTES) {
                rejectFrame()
            }
        }
        return frames
    }

    private fun rejectFrame() {
        malformedCount++
        discarding = true
        buffer.clear()
        escaped = false
    }
}

fun encodeKissDataFrame(payload: ByteArray, port: Int = 0): ByteArray {
    require(port in 0..15) { "KISS port must be between 0 and 15." }
    val encoded = mutableListOf(FEND, (port shl 4) and 0xF0)
    payload.forEach { signedByte ->
        when (val value = signedByte.toInt() and 0xFF) {
            FEND -> encoded += listOf(FESC, TFEND)
            FESC -> encoded += listOf(FESC, TFESC)
            else -> encoded += value
        }
    }
    encoded += FEND
    return encoded.map(Int::toByte).toByteArray()
}

