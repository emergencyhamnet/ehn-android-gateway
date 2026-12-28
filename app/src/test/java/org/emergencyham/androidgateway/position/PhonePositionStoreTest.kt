package org.emergencyham.androidgateway.position

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.settings.StationSettings
import org.junit.Assert.*
import org.junit.Test

class PhonePositionStoreTest {
    @Test
    fun demandIncludesEnabledPhoneRulesAndOnlyActiveGatewayConsumers() {
        val settings = StationSettings(activeGateway = "MESHCORE")
        assertFalse(phonePositionNeeded(settings, false))
        assertTrue(phonePositionNeeded(settings, true))
        assertTrue(phonePositionNeeded(settings.copy(meshCorePhonePositionEnabled = true), false))
        assertFalse(phonePositionNeeded(settings.copy(meshtasticPhonePositionEnabled = true), false))
        assertTrue(phonePositionNeeded(settings.copy(activeGateway = "MESHTASTIC", meshtasticPhonePositionEnabled = true), false))
        assertFalse(phonePositionNeeded(settings.copy(activeGateway = "APRS", positionBeaconEnabled = true), false))
        assertTrue(phonePositionNeeded(settings.copy(activeGateway = "APRS", positionBeaconEnabled = true, positionSharingConfirmed = true), false))
        assertFalse(phonePositionNeeded(settings.copy(meshCoreScheduledAdvertEnabled = true), false))
    }

    @Test
    fun concurrentRequestsShareOneAcquisitionAndLaterRequestsRefresh() = runBlocking {
        val singleFlight = PhonePositionSingleFlight()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val position = PhonePosition(40.0, -74.0, 5f, 1000, "test")
        var calls = 0
        suspend fun acquire(): Result<PhonePosition> {
            calls++
            started.complete(Unit)
            finish.await()
            return Result.success(position)
        }
        val first = async(start = CoroutineStart.UNDISPATCHED) { singleFlight.run { acquire() } }
        started.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) { singleFlight.run { acquire() } }
        finish.complete(Unit)
        assertEquals(position, first.await().getOrThrow())
        assertEquals(position, second.await().getOrThrow())
        assertEquals(1, calls)
        assertEquals(position, singleFlight.run { acquire() }.getOrThrow())
        assertEquals(2, calls)
    }

    @Test
    fun concurrentRequestsShareFailuresWithoutConvertingThemToSuccess() = runBlocking {
        val singleFlight = PhonePositionSingleFlight()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            singleFlight.run {
                calls++
                release.await()
                Result.failure(IllegalStateException("no fix"))
            }
        }
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            singleFlight.run {
                calls++
                Result.failure(IllegalStateException("unexpected"))
            }
        }
        release.complete(Unit)
        assertEquals("no fix", first.await().exceptionOrNull()?.message)
        assertEquals("no fix", second.await().exceptionOrNull()?.message)
        assertEquals(1, calls)
    }

    @Test
    fun cancelledAcquisitionDoesNotBlockAnotherRequester() = runBlocking {
        val singleFlight = PhonePositionSingleFlight()
        val started = CompletableDeferred<Unit>()
        val position = PhonePosition(40.0, -74.0, 5f, 1000, "test")
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            singleFlight.run {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            singleFlight.run { Result.success(position) }
        }
        first.cancelAndJoin()
        assertEquals(position, second.await().getOrThrow())
    }
}
