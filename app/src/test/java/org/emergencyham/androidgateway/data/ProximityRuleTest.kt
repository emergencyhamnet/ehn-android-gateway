package org.emergencyham.androidgateway.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProximityRuleTest {
    private val rule = ProximityRule(
        id = "rule", contactId = "contact", name = "Base", latitude = 0.0, longitude = 0.0,
        radiusMeters = 1000, maxAgeSeconds = 300, entryMessage = "@steve Arrived", exitMessage = "@paul Left",
        enabled = true, allowUnknownFixTime = true, configuredAt = 1_000,
    )

    private fun observation(metres: Double, time: Long, fix: Long? = null, uncertainty: Double? = null) =
        ProximityObservation(metres / 111_195.0, 0.0, time, fix, uncertainty)

    @Test
    fun baselineThenIndependentEntryAndExitWithHysteresis() {
        var state = evaluateProximity(rule, observation(1200.0, 2_000), 2_000)
        assertEquals(false, state.inside)
        assertNull(state.lastEventAt)
        state = evaluateProximity(state, observation(900.0, 3_000), 3_000)
        assertEquals("ENTERED", state.lastEvent)
        assertEquals("@steve Arrived", state.lastEventMessage)
        state = evaluateProximity(state, observation(1050.0, 4_000), 4_000)
        assertEquals(3_000L, state.lastEventAt)
        state = evaluateProximity(state, observation(1200.0, 5_000), 5_000)
        assertEquals("LEFT", state.lastEvent)
        assertEquals("@paul Left", state.lastEventMessage)
        state = evaluateProximity(state, observation(1200.0, 6_000), 6_000)
        assertEquals(5_000L, state.lastEventAt)
    }

    @Test
    fun unknownFixRequiresConsentAndStaleOrReplayedFixCannotTrigger() {
        val strict = rule.copy(allowUnknownFixTime = false)
        val disabled = rule.copy(enabled = false)
        assertEquals(disabled, evaluateProximity(disabled, observation(1200.0, 2_000), 2_000))
        assertEquals(strict, evaluateProximity(strict, observation(1200.0, 2_000), 2_000))
        val baseline = evaluateProximity(strict, observation(1200.0, 2_000, 1_900), 2_000)
        assertEquals(baseline, evaluateProximity(baseline, observation(900.0, 3_000, 1_900), 3_000))
        assertEquals(baseline, evaluateProximity(baseline, observation(900.0, 3_000, 2_500), 303_001))
        assertEquals(baseline, evaluateProximity(baseline, observation(900.0, 4_000, 5_000), 4_000))
        val shortAge = rule.copy(maxAgeSeconds = 10)
        assertEquals(shortAge, evaluateProximity(shortAge, observation(1200.0, 2_000), 12_001))
    }

    @Test
    fun ambiguousBoundaryAndLongGapDoNotInventCrossings() {
        var state = evaluateProximity(rule, observation(1200.0, 2_000), 2_000)
        state = evaluateProximity(state, observation(990.0, 3_000, uncertainty = 30.0), 3_000)
        assertNull(state.lastEventAt)
        val later = 3_000L + 86_400_001L
        state = evaluateProximity(state, observation(900.0, later), later)
        assertEquals(true, state.inside)
        assertNull(state.lastEventAt)
    }

    @Test
    fun dayLongFreshnessAllowsOldBaselineAndLaterDepartureButRejectsOlderReports() {
        val longAge = rule.copy(maxAgeSeconds = 86_400)
        val old = observation(900.0, 2_000)
        assertEquals(true, evaluateProximity(longAge, old, 86_402_000).inside)
        assertEquals(longAge, evaluateProximity(longAge, old, 86_402_001))

        val eventTime = 2_000L + 23 * 60 * 60 * 1_000
        val baseline = evaluateProximity(longAge, old, eventTime - 1_000)
        assertNull(baseline.lastEvent)
        val departed = evaluateProximity(baseline, observation(1200.0, eventTime), eventTime)
        assertEquals("LEFT", departed.lastEvent)
    }

    @Test
    fun phoneAndContactUpdatesBothGenerateTransitionsWithoutDuplicateFixes() {
        val dynamic = rule.copy(referenceType = "PHONE")
        val participant = observation(0.0, 2_000)
        var state = evaluateProximity(dynamic, participant, 2_100, observation(1200.0, 2_100, 2_100, 5.0))
        assertEquals(false, state.inside)
        assertNull(state.lastEvent)
        state = evaluateProximity(state, participant, 3_000, observation(900.0, 3_000, 3_000, 5.0))
        assertEquals("ENTERED", state.lastEvent)
        assertEquals("@steve Arrived", state.lastEventMessage)
        assertEquals(state, evaluateProximity(state, participant, 3_100, observation(900.0, 3_100, 3_000, 5.0)))
        state = evaluateProximity(state, observation(-500.0, 4_000), 4_000, observation(900.0, 3_000, 3_000, 5.0))
        assertEquals("LEFT", state.lastEvent)
        assertEquals("@paul Left", state.lastEventMessage)
    }

    @Test
    fun staleMissingOrOutOfOrderPhoneRequiresNewBaseline() {
        val dynamic = rule.copy(referenceType = "PHONE")
        val participant = observation(0.0, 2_000)
        var state = evaluateProximity(dynamic, participant, 2_100, observation(1200.0, 2_100, 2_100, 5.0))
        state = evaluateProximity(state, observation(0.0, 303_000), 303_000, observation(900.0, 2_100, 2_100, 5.0))
        assertNull(state.inside)
        state = evaluateProximity(state, observation(0.0, 303_000), 303_100, observation(900.0, 303_100, 303_100, 5.0))
        assertEquals(true, state.inside)
        assertNull(state.lastEvent)
        state = evaluateProximity(state, observation(0.0, 304_000), 304_000, null)
        assertNull(state.inside)
    }
}
