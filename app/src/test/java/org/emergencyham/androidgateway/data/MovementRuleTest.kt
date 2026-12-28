package org.emergencyham.androidgateway.data

import org.junit.Assert.*
import org.junit.Test

class MovementRuleTest {
    private val rule = MovementRule(
        contactId = "c", enabled = true, thresholdMeters = 100, configuredAt = 1_000,
        allowUnknownFixTime = true, allowUnknownPrecision = true,
    )

    private fun position(metres: Double, time: Long, fix: Long? = null, bits: Int? = null) =
        ParticipantPosition(
            contactId = "c", transport = "MESHCORE", endpoint = "key",
            latitude = metres / 111_195.0, longitude = 0.0,
            receivedAt = time, acquiredAt = fix, provenance = "SIGNED_ADVERTISEMENT", precisionBits = bits,
        )

    @Test
    fun movementAccumulatesAndCooldownDoesNotAdvanceBaseline() {
        var state = evaluateMovement(rule, position(0.0, 2_000), 2_000)
        state = evaluateMovement(state, position(40.0, 3_000), 3_000)
        state = evaluateMovement(state, position(80.0, 4_000), 4_000)
        assertNull(state.lastAlertAt)
        state = evaluateMovement(state, position(110.0, 5_000), 5_000)
        assertEquals(5_000L, state.lastAlertAt)
        val baseline = state.baselineLatitude
        state = evaluateMovement(state, position(250.0, 6_000), 6_000)
        assertEquals(baseline, state.baselineLatitude)
        state = evaluateMovement(state, position(250.0, 305_000), 305_000)
        assertEquals(305_000L, state.lastAlertAt)
    }

    @Test
    fun requiresOptInForUnknownFixAndAccuracyAndRejectsStaleOrReplayedFix() {
        val strict = rule.copy(allowUnknownFixTime = false, allowUnknownPrecision = false)
        assertEquals(strict, evaluateMovement(strict, position(0.0, 2_000), 2_000))
        assertEquals(strict, evaluateMovement(strict, position(0.0, 2_000, 1_900, 32), 2_000))
        val baseline = evaluateMovement(strict.copy(allowUnknownPrecision = true), position(0.0, 2_000, 1_900, 32), 2_000)
        assertEquals(baseline, evaluateMovement(baseline, position(200.0, 3_000, 1_900, 32), 3_000))
        assertEquals(baseline, evaluateMovement(baseline, position(200.0, 3_000, 2_500, 32), 3_603_001))
        assertEquals(baseline, evaluateMovement(baseline, position(200.0, 1_999, 1_999, 32), 3_000))
    }

    @Test
    fun gapResetsBaselineAndCoarsePrecisionSuppressesAmbiguousMovement() {
        var state = evaluateMovement(rule, position(0.0, 2_000, bits = 16), 2_000)
        state = evaluateMovement(state, position(200.0, 3_000, bits = 16), 3_000)
        assertNull(state.lastAlertAt)
        val later = 3_000L + 86_400_001L
        state = evaluateMovement(state, position(3_000.0, later, bits = 32), later)
        assertNull(state.lastAlertAt)
        assertEquals(position(3_000.0, later).latitude, state.baselineLatitude)
    }
}
