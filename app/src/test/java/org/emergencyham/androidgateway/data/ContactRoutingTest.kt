package org.emergencyham.androidgateway.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ContactRoutingTest {
    private val base = Contact("contact", "Test", createdAt = 0, updatedAt = 0)

    @Test
    fun existingSmsAndAprsContactsRemainIdentifiableWithoutChangingTheirEndpoints() {
        val sms = base.copy(smsNumber = "+15555550100")
        val aprs = base.copy(aprsAddress = "N0CALL-1")
        assertEquals(ContactTransport.SMS, sms.transport)
        assertEquals(ContactTransport.APRS, aprs.transport)
        assertTrue(sms.isVisibleForGateway("APRS"))
        assertTrue(sms.isVisibleForGateway("MESHTASTIC"))
        assertTrue(aprs.isVisibleForGateway("APRS"))
        assertFalse(aprs.isVisibleForGateway("MESHTASTIC"))
        val mesh = base.copy(meshtasticNodeId = "!1234abcd")
        assertTrue(mesh.isVisibleForGateway("MESHTASTIC"))
        assertFalse(mesh.isVisibleForGateway("APRS"))
        assertEquals("N0CALL-1", aprs.transportAddress)
    }

    @Test
    fun savingATransportKeepsOnlyItsOwnEndpointAndMatchingEnableFlags() {
        val original = base.copy(aprsAddress = "N0CALL", smsNumber = "+15555550100", rcsName = "Test")
        val mesh = original.withTransportEndpoint(ContactTransport.MESHTASTIC, " 1234ABCD ")
        mesh.validateSingleTransport()
        assertEquals("!1234abcd", mesh.meshtasticNodeId)
        assertNull(mesh.smsNumber)
        assertNull(mesh.rcsName)
        assertNull(mesh.aprsAddress)
        assertFalse(mesh.smsEnabled)
        assertTrue(mesh.gatewayEnabled)
        val sms = mesh.withTransportEndpoint(ContactTransport.SMS, "+15555550100", " Test ")
        sms.validateSingleTransport()
        assertNull(sms.meshtasticNodeId)
        assertEquals("Test", sms.rcsName)
        assertTrue(sms.smsEnabled)
        assertFalse(sms.gatewayEnabled)
        val aprs = sms.withTransportEndpoint(ContactTransport.APRS, "n0call-1")
        aprs.validateSingleTransport()
        assertEquals("N0CALL-1", aprs.aprsAddress)
        assertNull(aprs.smsNumber)
        assertNull(aprs.rcsName)
    }

    @Test
    fun nodeIdsRejectBroadcastMissingAndMalformedAddresses() {
        for (invalid in listOf("", "^all", "!ffffffff", "00000000", "!123", "Node Name", "!1234abcd00")) {
            assertThrows(IllegalArgumentException::class.java) {
                normalizeMeshtasticNodeId(invalid)
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            base.copy(aprsAddress = "N0CALL", smsNumber = "+15555550100").validateSingleTransport()
        }
        assertThrows(IllegalArgumentException::class.java) { base.validateSingleTransport() }
    }

    @Test
    fun meshCoreContactUsesOneNormalizedFullPublicKey() {
        val key = "aB".repeat(32)
        val meshCore = base.withTransportEndpoint(ContactTransport.MESHCORE, " $key ")
        meshCore.validateSingleTransport()
        assertEquals(key.lowercase(), meshCore.meshCorePublicKey)
        assertEquals(ContactTransport.MESHCORE, meshCore.transport)
        assertTrue(meshCore.isVisibleForGateway("MESHCORE"))
        assertFalse(meshCore.isVisibleForGateway("MESHTASTIC"))
        assertNull(meshCore.withTransportEndpoint(ContactTransport.SMS, "+15555550100").meshCorePublicKey)
        for (invalid in listOf("", "a".repeat(63), "0".repeat(64), "z".repeat(64))) {
            assertThrows(IllegalArgumentException::class.java) { normalizeMeshCorePublicKey(invalid) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            meshCore.copy(aprsAddress = "N0CALL").validateSingleTransport()
        }
    }

    @Test
    fun databaseRecordIdsAreDistinctAndPrefixed() {
        val first = newId("message")
        val second = newId("message")

        assertTrue(first.startsWith("message-"))
        assertTrue(second.startsWith("message-"))
        assertEquals(false, first == second)
    }
}

