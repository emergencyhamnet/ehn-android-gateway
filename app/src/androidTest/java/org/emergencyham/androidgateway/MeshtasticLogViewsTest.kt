package org.emergencyham.androidgateway

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.ContactTransport
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.ParticipantPosition
import org.emergencyham.androidgateway.gateways.meshtastic.MeshChannel
import org.emergencyham.androidgateway.gateways.meshtastic.MeshtasticState
import org.emergencyham.androidgateway.settings.StationSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MeshtasticLogViewsTest {
    @get:Rule val compose = createComposeRule()

    private fun message(
        id: String, channel: Int, time: Long, destination: String = "broadcast",
        state: String = "TEXT_RX", direction: String = "INBOUND",
        conversation: String = "log-meshtastic",
    ) = Message(
        id = id, conversationId = conversation, direction = direction, sourceTransport = "MESHTASTIC",
        sourceAddress = "!12345678", destinationTransport = "MESHTASTIC", destinationAddress = destination,
        body = "ch=$channel RSSI=-30 | $id", state = state, createdAt = time, updatedAt = time,
    )

    @Test
    fun channelQueryReturnsRetainedBroadcastTextWithoutCopiesOrLogLimit() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build()
        try {
            val dao = db.gatewayDao()
            dao.insertConversation(Conversation("log-meshtastic", "Log", createdAt = 0, updatedAt = 0))
            dao.insertConversation(Conversation("mesh-group:test", "Group", createdAt = 0, updatedAt = 0))
            dao.insertMessage(message("public", 0, 1))
            dao.insertMessage(message("private", 2, 2))
            dao.insertMessage(message("registration", 1, 3, state = "REGISTRATION_IGNORED"))
            dao.insertMessage(message("direct", 2, 4, destination = "!87654321"))
            dao.insertMessage(message("position", 2, 5, state = "POSITION_RX"))
            dao.insertMessage(message("outgoing", 2, 6, direction = "OUTBOUND"))
            dao.insertMessage(message("inbox-copy", 2, 7, conversation = "mesh-group:test"))
            repeat(201) { dao.insertMessage(message("direct-$it", 0, 10L + it, destination = "!87654321")) }
            assertEquals(
                listOf("registration", "private", "public"),
                dao.observeMeshtasticChannelMessages().first().map { it.id },
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun channelMessagesAreGroupedAndInventoryIsInConfig() {
        val messages = listOf(message("private received", 2, 2), message("public received", 0, 1))
        val state = MeshtasticState(channels = listOf(
            MeshChannel(0, "Public", "PRIMARY", "Encrypted", false, false),
            MeshChannel(2, "Team", "SECONDARY", "Encrypted", false, false),
        ))
        compose.setContent {
            MeshtasticGatewayScreen(
                state, emptyList(), {}, { "" }, emptyList(),
                { _, _, _, _ -> Result.success(Unit) }, { _, _ -> Result.success(Unit) },
                StationSettings(), {}, channelLog = messages,
            )
        }
        compose.onNodeWithText("Logs").performClick()
        compose.onNodeWithText("Channels").performClick()
        compose.onNodeWithText("Channel 0").assertExists()
        compose.onNodeWithText("Channel 2").assertExists()
        compose.onNodeWithText("public received", substring = true).assertExists()
        compose.onNodeWithText("private received", substring = true).assertExists()
        compose.onNodeWithText("0: Public (PRIMARY)").assertDoesNotExist()
        compose.onNodeWithText("Config").performClick()
        compose.onNodeWithText("0: Public (PRIMARY)").performScrollTo().assertExists()
        compose.onNodeWithText("2: Team (SECONDARY)").performScrollTo().assertExists()
        assertNull(meshtasticChannelIndex(messages[0].copy(body = "ch=2x | invalid")))
        assertNull(meshtasticChannelIndex(messages[0].copy(body = "ch=8 | invalid")))
    }

    @Test
    fun contactPositionShowsUsableCoordinatesAndWarnsAboutReportedPrecision() {
        val position = ParticipantPosition(
            contactId = "example", transport = "MESHTASTIC", endpoint = "!12345678",
            latitude = 40.7746666, longitude = -74.1777777, receivedAt = 1,
            provenance = "RADIO", precisionBits = 13,
        )
        compose.setContent { Column { ParticipantPositionSummary(ContactTransport.MESHTASTIC, position) } }
        compose.onNodeWithText("Last Meshtastic position: 40.774667, -74.177778").assertExists()
        compose.onNodeWithText("Reported precision: 13 bits. Coordinates may be approximate.").assertExists()
    }

    @Test
    fun emptyChannelLogIsExplicit() {
        compose.setContent {
            MeshtasticGatewayScreen(
                MeshtasticState(), emptyList(), {}, { "" }, emptyList(),
                { _, _, _, _ -> Result.success(Unit) }, { _, _ -> Result.success(Unit) },
                StationSettings(), {},
            )
        }
        compose.onNodeWithText("Logs").performClick()
        compose.onNodeWithText("Channels").performClick()
        compose.onNodeWithText("No received channel messages.").assertExists()
    }
}
