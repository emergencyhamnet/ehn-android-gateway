package org.emergencyham.androidgateway.aprs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class KissDecoderTest {
    @Test
    fun decodesFramesSplitAcrossFeeds() {
        val payload = byteArrayOf(1, 2, 3)
        val frame = encodeKissDataFrame(payload)
        val decoder = KissStreamDecoder()

        assertEquals(0, decoder.feed(frame.copyOfRange(0, 3)).size)
        val decoded = decoder.feed(frame.copyOfRange(3, frame.size))

        assertEquals(1, decoded.size)
        assertEquals(0, decoded[0].command)
        assertArrayEquals(payload, decoded[0].payload)
    }

    @Test
    fun roundTripsEscapedBytes() {
        val payload = byteArrayOf(0x01, 0xC0.toByte(), 0xDB.toByte(), 0x02)
        val encoded = encodeKissDataFrame(payload)
        val decoded = KissStreamDecoder().feed(encoded)

        assertEquals(1, decoded.size)
        assertArrayEquals(payload, decoded[0].payload)
    }

    @Test
    fun countsMalformedEscapeAndRecoversAtNextFrame() {
        val decoder = KissStreamDecoder()
        val malformed = byteArrayOf(0xC0.toByte(), 0x00, 0xDB.toByte(), 0x01, 0xC0.toByte())

        assertEquals(0, decoder.feed(malformed).size)
        val payload = byteArrayOf(7)
        val decoded = decoder.feed(encodeKissDataFrame(payload))

        assertEquals(1, decoder.malformedCount)
        assertArrayEquals(payload, decoded.single().payload)
    }
}

