package org.emergencyham.androidgateway.messaging

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.emergencyham.androidgateway.aprs.AprsReceivedPosition
import org.emergencyham.androidgateway.data.Contact
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.ProximityRule
import org.emergencyham.androidgateway.data.newId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProximityQueueRuntimeTest {
    @Test
    fun positionCommitWakesRuntimeAndWaitsForUnavailableRadio() = runBlocking {
        val dao = GatewayDatabase.get(InstrumentationRegistry.getInstrumentation().targetContext).gatewayDao()
        val id = newId("runtime-test")
        val contact = Contact(
            id = id, displayName = "Runtime test", ehnHandle = id, aprsAddress = "N0CALL-9",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        val rule = ProximityRule(
            id = "$id-rule", contactId = id, name = "Runtime test", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@$id Arrived", exitMessage = "",
            enabled = true, allowUnknownFixTime = true, configuredAt = 0, entryAutoEnabled = true,
        )
        try {
            dao.insertContact(contact)
            dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
            dao.configureProximityRule(rule, null)
            delay(20)
            dao.recordAprsPosition(contact.aprsAddress!!, AprsReceivedPosition(0.002, 0.0, null), System.currentTimeMillis())
            delay(20)
            dao.recordAprsPosition(contact.aprsAddress, AprsReceivedPosition(0.0, 0.0, null), System.currentTimeMillis())
            val action = dao.getProximityActions(rule.id).single()
            val delivery = withTimeout(10_000) {
                while (true) {
                    val target = dao.getProximityDeliveries(action.id).singleOrNull()
                    if (target?.detail != null) return@withTimeout target
                    delay(20)
                }
                error("Unreachable")
            }
            assertEquals("PENDING", delivery.state)
            assertTrue(requireNotNull(delivery.detail).contains("APRS service is unavailable"))
        } finally {
            dao.deleteProximityRule(rule.id)
            dao.getContact(id)?.let { dao.deleteContact(it) }
        }
    }
}
