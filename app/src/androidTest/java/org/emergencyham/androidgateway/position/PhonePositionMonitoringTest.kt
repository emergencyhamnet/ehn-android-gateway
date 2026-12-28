package org.emergencyham.androidgateway.position

import android.Manifest
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.emergencyham.androidgateway.MainActivity
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.ProximityRule
import org.emergencyham.androidgateway.settings.StationSettingsStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhonePositionMonitoringTest {
    @Test
    fun onlyEnabledPhoneOrPhoneReferenceRulesRequestMonitoring() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = GatewayDatabase.get(context).gatewayDao()
        val contact = Contact(
            id = "shared-phone-contact", displayName = "Test", ehnHandle = "test",
            createdAt = 0, updatedAt = 0,
        )
        val rule = ProximityRule(
            id = "shared-phone-reference", contactId = contact.id, name = "Test",
            latitude = 40.0, longitude = -74.0, radiusMeters = 100,
            maxAgeSeconds = 300, entryMessage = "", exitMessage = "",
            enabled = true, allowUnknownFixTime = false, configuredAt = 0,
        )
        dao.insertContact(contact)
        try {
            dao.saveProximityRule(rule)
            assertFalse(dao.observePhonePositionNeeded().first())
            dao.saveProximityRule(rule.copy(referenceType = "PHONE"))
            assertTrue(dao.observePhonePositionNeeded().first())
            dao.saveProximityRule(rule.copy(referenceType = "PHONE", enabled = false))
            assertFalse(dao.observePhonePositionNeeded().first())
        } finally {
            dao.deleteProximityRuleRow(rule.id)
            dao.deleteContact(contact)
        }
    }

    @Test
    fun phoneRuleStartsSharedMonitoringWithoutAConnectedGatewayAndStopsWhenDisabled() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_FINE_LOCATION)
        val store = StationSettingsStore(context)
        store.save("N0CALL-5", "", false, 10, 30, false, "APRS")
        store.setMeshtasticPhonePositionEnabled(false)
        store.setMeshCorePhonePositionEnabled(false)
        val dao = GatewayDatabase.get(context).gatewayDao()
        val rule = ProximityRule(
            id = "shared-phone-test", contactId = null, name = "Test",
            latitude = 40.0, longitude = -74.0, radiusMeters = 100,
            maxAgeSeconds = 300, entryMessage = "", exitMessage = "",
            enabled = false, allowUnknownFixTime = false, configuredAt = 0,
        )
        dao.saveProximityRule(rule)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                assertFalse(dao.observePhonePositionNeeded().first())
                dao.saveProximityRule(rule.copy(enabled = true))
                assertTrue(dao.observePhonePositionNeeded().first())
                withTimeout(20_000) { PhonePositionStore.state.first { it.monitoring } }
                val position = withTimeout(45_000) {
                    PhonePositionStore.state.first { it.position != null }.position
                }
                assertNotNull(position)
                scenario.moveToState(Lifecycle.State.CREATED)
                dao.saveProximityRule(rule)
                withTimeout(20_000) { PhonePositionStore.state.first { !it.monitoring } }
                assertFalse(dao.observePhonePositionNeeded().first())
            }
        } finally {
            dao.deleteProximityRuleRow(rule.id)
        }
    }
}
