package org.emergencyham.androidgateway.gateways.meshtastic

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MeshtasticSerialFramingTest {
    @Test
    fun preservesFramesAcrossEverySplitAndCombinedInput() {
        val first = byteArrayOf(1, 0x94.toByte(), 0xc3.toByte(), 4)
        val second = byteArrayOf(5, 6)
        val stream = MeshtasticSerialFraming.encode(first) + MeshtasticSerialFraming.encode(second)
        for (split in 0..stream.size) {
            val frames = mutableListOf<ByteArray>()
            val decoder = MeshtasticSerialFraming(frames::add) { error("Unexpected invalid length $it") }
            decoder.accept(stream.copyOfRange(0, split))
            decoder.accept(stream.copyOfRange(split, stream.size))
            assertEquals(2, frames.size)
            assertArrayEquals(first, frames[0])
            assertArrayEquals(second, frames[1])
        }
    }

    @Test
    fun recoversFromDebugNoiseRepeatedStartAndInvalidLengths() {
        val frames = mutableListOf<ByteArray>()
        val errors = mutableListOf<Int>()
        val decoder = MeshtasticSerialFraming(frames::add, errors::add)
        val header = byteArrayOf(0x94.toByte(), 0xc3.toByte())
        decoder.accept("debug output\r\n".toByteArray() + header + byteArrayOf(2, 1))
        decoder.accept(header + byteArrayOf(0, 0))
        decoder.accept(byteArrayOf(0x94.toByte()) + MeshtasticSerialFraming.encode(byteArrayOf(9)))
        assertEquals(listOf(513, 0), errors)
        assertArrayEquals(byteArrayOf(9), frames.single())
    }

    @Test
    fun resetDiscardsAnInterruptedFrameAndAcceptsMaximumSize() {
        val frames = mutableListOf<ByteArray>()
        val decoder = MeshtasticSerialFraming(frames::add) { error("Invalid length $it") }
        decoder.accept(MeshtasticSerialFraming.encode(byteArrayOf(1, 2)).dropLast(1).toByteArray())
        decoder.reset()
        val maximum = ByteArray(512) { it.toByte() }
        decoder.accept(MeshtasticSerialFraming.encode(maximum))
        assertArrayEquals(maximum, frames.single())
    }
}
