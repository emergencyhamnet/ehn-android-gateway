package org.emergencyham.androidgateway.messaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageGrammarTest {
    @Test
    fun parsesDirectGroupAndSinkForms() {
        assertEquals(MessageScope.DIRECT, parseEhnMessage("@steve hello").getOrThrow().scope)
        assertEquals(MessageScope.GROUP, parseEhnMessage("& hello").getOrThrow().scope)
        assertEquals(MessageScope.SINK, parseEhnMessage("#weather 22C").getOrThrow().scope)
    }

    @Test
    fun rejectsMissingBodyAndInvalidPrefix() {
        assertTrue(parseEhnMessage("@steve").isFailure)
        assertTrue(parseEhnMessage("hello").isFailure)
        assertTrue(parseEhnMessage("#bad/name hello").isFailure)
    }
}

