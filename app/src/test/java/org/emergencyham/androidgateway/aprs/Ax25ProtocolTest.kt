package org.emergencyham.androidgateway.aprs

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class Ax25ProtocolTest {
    @Test
    fun roundTripsUiFrameAndPath() {
        val encoded = encodeAx25UiFrame(
            source = "N0CALL-7",
            destination = "APZEHN",
            path = listOf("WIDE1-1*"),
            information = ":N0DEST-7 :Meet at 1300{A12",
        )

        assertEquals(
            Ax25UiFrame(
                source = "N0CALL-7",
                destination = "APZEHN",
                path = listOf("WIDE1-1*"),
                information = ":N0DEST-7 :Meet at 1300{A12",
            ),
            decodeAx25UiFrame(encoded),
        )
    }

    @Test
    fun emitsExpectedTnc2Text() {
        val encoded = encodeAx25UiFrame(
            source = "N0CALL",
            destination = "APZEHN",
            path = emptyList(),
            information = "!1234.00N/12345.00W-",
        )

        assertEquals(
            "N0CALL>APZEHN:!1234.00N/12345.00W-",
            ax25UiFrameToTnc2(encoded).first,
        )
    }

    @Test
    fun rejectsNonAsciiInformation() {
        assertThrows(IllegalArgumentException::class.java) {
            encodeAx25UiFrame("N0CALL", "APRS", emptyList(), "café")
        }
    }

    @Test
    fun kissAndAx25ComposeWithoutCopyingPayload() {
        val ax25 = encodeAx25UiFrame("N0CALL", "APZEHN", emptyList(), "test")
        val kissFrame = encodeKissDataFrame(ax25).let {
            KissStreamDecoder().feed(it).single()
        }

        assertEquals(0, kissFrame.command)
        assertArrayEquals(ax25, kissFrame.payload)
        assertEquals("test", decodeAx25UiFrame(kissFrame.payload).information)
    }
}

