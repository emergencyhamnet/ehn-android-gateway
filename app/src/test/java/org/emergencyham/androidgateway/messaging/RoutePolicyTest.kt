package org.emergencyham.androidgateway.messaging

import org.emergencyham.androidgateway.data.Contact
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutePolicyTest {
    @Test
    fun disabledContactCannotSend() {
        val contact = contact(enabled = false, mode = "BOTH")
        assertFalse(contact.canSend(MessageScope.DIRECT))
        assertFalse(contact.canSend(MessageScope.GROUP))
    }

    @Test
    fun messagingModeEnforcesScope() {
        assertTrue(contact(mode = "DIRECT").canSend(MessageScope.DIRECT))
        assertFalse(contact(mode = "DIRECT").canSend(MessageScope.GROUP))
        assertFalse(contact(mode = "GROUP").canSend(MessageScope.DIRECT))
        assertTrue(contact(mode = "GROUP").canSend(MessageScope.GROUP))
        assertTrue(contact(mode = "BOTH").canSend(MessageScope.DIRECT))
        assertTrue(contact(mode = "BOTH").canSend(MessageScope.GROUP))
    }

    private fun contact(enabled: Boolean = true, mode: String) = Contact(
        id = "contact-1",
        displayName = "Test",
        ehnHandle = "test",
        messagingMode = mode,
        enabled = enabled,
        createdAt = 1,
        updatedAt = 1,
    )
}

