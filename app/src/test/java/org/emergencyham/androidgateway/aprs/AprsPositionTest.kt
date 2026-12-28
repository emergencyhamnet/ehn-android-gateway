package org.emergencyham.androidgateway.aprs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AprsPositionTest {
    @Test
    fun formatsPositionWithAprsCoordinateConventions() {
        assertEquals(
            "!4046.48N/07410.66W-EHN Android Gateway",
            formatAprsPosition(40.7747, -74.1777),
        )
    }

    @Test
    fun parsesUncompressedReportsAndPreservesUnresolvedTimestamp() {
        val report = requireNotNull(parseAprsPosition("!4046.48N/07410.66W-Test"))
        assertEquals(40.7746666667, report.latitude, 0.0000001)
        assertEquals(-74.1776666667, report.longitude, 0.0000001)
        assertNull(report.reportedTimestamp)
        val timed = requireNotNull(parseAprsPosition("/161234z0000.00S\\00000.00E>"))
        assertEquals(0.0, timed.latitude, 0.0)
        assertEquals(0.0, timed.longitude, 0.0)
        assertEquals("161234z", timed.reportedTimestamp)
        assertEquals("235959h", parseAprsPosition("@235959h9000.00N/18000.00E-")?.reportedTimestamp)
    }

    @Test
    fun rejectsInvalidAmbiguousAndUnsupportedPositions() {
        for (frame in listOf(
            "!4060.00N/07410.66W-",
            "!9000.01N/07410.66W-",
            "!4046.48N/18000.01W-",
            "!4046.  N/07410.66W-",
            "!/5L!!<*e7>7P[",
            "/321234z4046.48N/07410.66W-",
            "@246000h4046.48N/07410.66W-",
            ":N0CALL   :hello",
            ";OBJECT   *161234z4046.48N/07410.66W-",
        )) {
            assertNull(frame, parseAprsPosition(frame))
        }
    }
}

