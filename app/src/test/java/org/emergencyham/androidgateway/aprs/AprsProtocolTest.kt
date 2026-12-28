package org.emergencyham.androidgateway.aprs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AprsProtocolTest {
    @Test
    fun normalizesAprsAddressAndSsid() {
        assertEquals("N0CALL", normalizeAprsAddress(" n0call-0 "))
        assertEquals("N0CALL-7", normalizeAprsAddress("n0call-7"))
        assertThrows(IllegalArgumentException::class.java) {
            normalizeAprsAddress("N0CALL-16")
        }
    }

    @Test
    fun formatsAndClassifiesDirectedMessage() {
        val information = formatAprsMessage("N0DEST-7", "Meet at 1300", "A12")

        assertEquals(":N0DEST-7 :Meet at 1300{A12", information)
        assertEquals(
            AprsMessage(
                AprsDisposition.DIRECTED,
                "N0DEST-7",
                "Meet at 1300",
                "A12",
            ),
            classifyAprsMessage(information, "n0dest-7"),
        )
    }

    @Test
    fun classifiesAckSeparatelyFromUserMessages() {
        val result = classifyAprsMessage(":N0CALL   :ackA12", "N0CALL")

        assertEquals(AprsDisposition.CONTROL, result.disposition)
        assertEquals(AprsControlType.ACK, result.controlType)
        assertEquals("A12", result.messageId)
    }

    @Test
    fun rejectsInvalidMessageText() {
        assertThrows(IllegalArgumentException::class.java) {
            validateAprsMessageText("private{suffix")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateAprsMessageText("x".repeat(68))
        }
    }
}

