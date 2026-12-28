package org.emergencyham.androidgateway

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.emergencyham.androidgateway.data.Message
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AprsLogViewsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun tabsShowTheirOwnTraffic() {
        fun message(id: String, body: String) = Message(
            id = id, conversationId = "test", direction = "INBOUND", sourceTransport = "APRS",
            sourceAddress = "N0CALL", destinationTransport = "APRS", destinationAddress = "APRS",
            body = body, state = "RECEIVED", createdAt = 1, updatedAt = 1,
        )
        val position = message("position", "position frame")
        val other = message("other", "other frame")
        val directed = message("message", "directed message")
        compose.setContent {
            AprsLogViews(listOf(position, other), listOf(position), listOf(directed), { "" })
        }
        compose.onNodeWithText("directed message", substring = true).assertExists()
        compose.onNodeWithText("Full").performClick()
        compose.onNodeWithText("other frame", substring = true).assertExists()
        compose.onNodeWithText("position frame", substring = true).assertExists()
        compose.onNodeWithText("Position").performClick()
        compose.onNodeWithText("position frame", substring = true).assertExists()
        compose.onNodeWithText("other frame", substring = true).assertDoesNotExist()
        compose.onNodeWithText("directed message", substring = true).assertDoesNotExist()
    }
}
