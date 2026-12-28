package org.emergencyham.androidgateway.messaging

import org.emergencyham.androidgateway.data.Contact

fun Contact.canSend(scope: MessageScope): Boolean =
    enabled &&
        when (scope) {
            MessageScope.DIRECT -> messagingMode in setOf("DIRECT", "BOTH")
            MessageScope.GROUP -> messagingMode in setOf("GROUP", "BOTH")
            MessageScope.SINK -> false
        }


