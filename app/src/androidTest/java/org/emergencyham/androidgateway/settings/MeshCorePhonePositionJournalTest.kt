package org.emergencyham.androidgateway.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MeshCorePhonePositionJournalTest {
    @Test
    fun attemptsAndUncertainOutcomesSurviveStoreRecreation() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = StationSettingsStore(context)
        assertFalse(store.settings.first().meshCorePhonePositionEnabled)
        assertFalse(store.settings.first().meshCoreScheduledAdvertEnabled)
        store.setMeshCoreAdvertIntervalMinutes(30)
        store.setMeshCoreScheduledAdvertEnabled(true)
        val schedule = StationSettingsStore(context).settings.first()
        assertTrue(schedule.meshCoreScheduledAdvertEnabled)
        assertEquals(30, schedule.meshCoreAdvertIntervalMinutes)
        assertFalse(schedule.meshCorePhonePositionEnabled)
        try {
            store.setMeshCoreAdvertIntervalMinutes(3)
            fail("Unsupported interval should be rejected.")
        } catch (_: IllegalArgumentException) {
            assertEquals(30, store.settings.first().meshCoreAdvertIntervalMinutes)
        }
        store.save("N0CALL-5", "", false, 10, 30, false, "MESHCORE")
        store.setMeshCorePhonePositionEnabled(true)
        store.beginMeshCorePhonePositionAttempt(1000)
        val reopened = StationSettingsStore(context)
        assertTrue(reopened.meshCorePhonePositionJournal().third)
        reopened.cancelMeshCorePhonePositionAttempt(1000, null)
        assertNull(reopened.meshCorePhonePositionJournal().first)

        reopened.beginMeshCorePhonePositionAttempt(2000)
        assertTrue(reopened.completeMeshCorePhonePositionAttempt(2000, "node", 40.0, -74.0))
        val completed = store.meshCorePhonePositionJournal()
        assertEquals(2000L, completed.first)
        assertEquals(40.0, requireNotNull(completed.second).latitude, 0.0)
        assertFalse(completed.third)

        store.setMeshCorePhonePositionEnabled(false)
        store.setMeshCorePhonePositionEnabled(true)
        val reenabled = reopened.meshCorePhonePositionJournal()
        assertEquals(2000L, reenabled.first)
        assertNull(reenabled.second)
        reopened.beginMeshCorePhonePositionAttempt(4000)
        store.setMeshCorePhonePositionEnabled(false)
        store.setMeshCorePhonePositionEnabled(true)
        val acknowledged = reopened.meshCorePhonePositionJournal()
        assertEquals(4000L, acknowledged.first)
        assertFalse(acknowledged.third)
        assertFalse(reopened.completeMeshCorePhonePositionAttempt(4000, "node", 40.0, -74.0))
        assertNull(reopened.meshCorePhonePositionJournal().second)
        reopened.beginMeshCorePhonePositionAttempt(5000)
        assertFalse(store.completeMeshCorePhonePositionAttempt(4000, "node", 40.0, -74.0))
        val newer = reopened.meshCorePhonePositionJournal()
        assertEquals(5000L, newer.first)
        assertTrue(newer.third)
        assertNull(newer.second)
    }
}
