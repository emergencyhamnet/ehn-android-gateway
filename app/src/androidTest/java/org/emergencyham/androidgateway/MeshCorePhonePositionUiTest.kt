package org.emergencyham.androidgateway

import androidx.compose.ui.test.assertIsOff
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.runtime.collectAsState
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreState
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreRadioSnapshot
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreConfiguration
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreChannel
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreExpectedGroupKey
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreGroupKeyStatus
import org.emergencyham.androidgateway.data.Conversation
import org.emergencyham.androidgateway.data.GatewayDatabase
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.settings.StationSettings
import org.emergencyham.androidgateway.settings.StationSettingsStore
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.Base64

@RunWith(AndroidJUnit4::class)
class MeshCorePhonePositionUiTest {
    @get:Rule val compose = createComposeRule()

    private fun logMessage(
        id: String, destination: String, createdAt: Long,
        direction: String = "INBOUND", source: String? = null,
        conversation: String = "log-meshcore",
    ) = Message(
        id = id, conversationId = conversation, direction = direction, sourceTransport = "MESHCORE",
        sourceAddress = source, destinationTransport = "MESHCORE", destinationAddress = destination,
        body = id, state = "RECEIVED", createdAt = createdAt, updatedAt = createdAt,
    )

    @Test
    fun channelLogQueriesReceivedRadioMessagesWithoutRelayCopiesOrLogLimit() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build()
        try {
            val dao = db.gatewayDao()
            dao.insertConversation(Conversation("log-meshcore", "Log", createdAt = 0, updatedAt = 0))
            dao.insertConversation(Conversation("mesh-group:test", "Group", createdAt = 0, updatedAt = 0))
            dao.insertMessage(logMessage("public", "channel 0", 1))
            dao.insertMessage(logMessage("private", "channel 2", 2))
            dao.insertMessage(logMessage("queued-copy", "channel 2", 3, source = "node"))
            dao.insertMessage(logMessage("outgoing", "channel 2", 4, direction = "OUTBOUND"))
            dao.insertMessage(logMessage("inbox-copy", "channel 2", 5, conversation = "mesh-group:test"))
            dao.insertMessage(logMessage("bad-channel", "channel 2x", 6))
            repeat(201) { dao.insertMessage(logMessage("direct-$it", "local", 10L + it, source = "prefix")) }
            assertEquals(listOf("private", "public"), dao.observeMeshCoreChannelMessages().first().map { it.id })
        } finally {
            db.close()
        }
    }

    @Test
    fun channelMessagesAreGroupedAndChannelInventoryIsInConfig() {
        val channelMessages = listOf(
            logMessage("private received", "channel 2", 2),
            logMessage("public received", "channel 0", 1),
        )
        compose.setContent {
            MeshCoreGatewayScreen(
                MeshCoreState(channels = listOf(MeshCoreChannel(0, "Public"), MeshCoreChannel(2, "Team"))),
                emptyList(), emptyList(), StationSettings(), {}, { "" }, channelLog = channelMessages,
            )
        }
        compose.onNodeWithText("Channels").performClick()
        compose.onNodeWithText("Channel 0").assertExists()
        compose.onNodeWithText("Channel 2").assertExists()
        compose.onNodeWithText("public received", substring = true).assertExists()
        compose.onNodeWithText("private received", substring = true).assertExists()
        compose.onNodeWithText("0: Public").assertDoesNotExist()
        compose.onNodeWithText("Config").performClick()
        compose.onNodeWithText("0: Public").performScrollTo().assertExists()
        compose.onNodeWithText("2: Team").performScrollTo().assertExists()
    }

    @Test
    fun firmwareVersionsPersistSeparatelyForEachNode() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val firstNode = UUID.randomUUID().toString().replace("-", "").repeat(2)
        val secondNode = UUID.randomUUID().toString().replace("-", "").repeat(2)
        val store = StationSettingsStore(context)
        assertNull(store.recordMeshCoreFirmware(firstNode, "v1"))
        assertNull(store.recordMeshCoreFirmware(secondNode, "v2"))
        val reopened = StationSettingsStore(context)
        assertEquals("v1", reopened.recordMeshCoreFirmware(firstNode, "v3"))
        assertEquals("v2", reopened.recordMeshCoreFirmware(secondNode, "v2"))
        assertEquals("v3", reopened.recordMeshCoreFirmware(firstNode, "v3"))
    }

    @Test
    fun profilePersistsThroughSettingsStore() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val profile = MeshCoreConfiguration(
            "2a" + "00".repeat(31), "Test node", 915_000, 62_500, 8, 5, 1, 0, 1, 2,
        )
        StationSettingsStore(context).saveMeshCoreProfile(profile)
        assertEquals(profile, StationSettingsStore(context).settings.first().meshCoreProfile)
    }

    @Test
    fun selectedGroupKeyPersistsAndRejectsChangedSelection() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = StationSettingsStore(context)
        store.save("N2DH-5", "KEYTEST", false, 10, 30, false, "APRS", meshCoreGroupChannelIndex = 7)
        val key = MeshCoreExpectedGroupKey(
            "2a" + "00".repeat(31), 7, "KEYTEST",
            Base64.getEncoder().encodeToString(ByteArray(16) { (it + 1).toByte() }),
        )
        store.saveMeshCoreExpectedGroupKey(key)
        assertEquals(key.encode(), StationSettingsStore(context).settings.first().meshCoreExpectedGroupKey?.encode())
        val differentKey = MeshCoreExpectedGroupKey(
            key.nodePublicKey, key.channelIndex, key.channelName,
            Base64.getEncoder().encodeToString(ByteArray(16) { (it + 2).toByte() }),
        )
        assertFalse(store.saveMeshCoreExpectedGroupKey(differentKey, onlyIfMissing = true))
        assertEquals(key.encode(), store.settings.first().meshCoreExpectedGroupKey?.encode())
        val other = MeshCoreExpectedGroupKey(key.nodePublicKey, 6, "KEYTEST", key.keyBase64())
        try {
            store.saveMeshCoreExpectedGroupKey(other)
            fail("A changed selection must be rejected.")
        } catch (_: IllegalArgumentException) {
            assertEquals(key.encode(), store.settings.first().meshCoreExpectedGroupKey?.encode())
        }
    }

    @Test
    fun groupKeyCanBeLoadedAndEditedBeforeSaving() {
        var saved: String? = null
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                MeshCoreGroupKeyPanel(
                    MeshCoreState(
                        phase = "VERIFIED", verificationId = "current", channelsComplete = true,
                        groupKeyStatus = MeshCoreGroupKeyStatus.MISSING,
                    ),
                    StationSettings(defaultGroup = "Test", meshCoreGroupChannelIndex = 0),
                    onLoad = { "node-value" }, onSave = { saved = it },
                )
            }
        }
        compose.onNodeWithText("Load current node key").performScrollTo().performClick()
        compose.onNodeWithText("node-value").assertExists()
        compose.onNodeWithText("Group channel key (Base64)").performScrollTo().performTextReplacement("manual-value")
        compose.onNodeWithText("Save group key").performScrollTo().performClick()
        compose.waitUntil(5_000) { saved != null }
        assertEquals("manual-value", saved)
    }

    @Test
    fun profileControlsLoadEditAndSaveNodeValues() {
        var saved: MeshCoreConfiguration? = null
        val node = "2a" + "00".repeat(31)
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                MeshCoreProfilePanel(
                    MeshCoreState(
                        phase = "VERIFIED", nodePublicKey = node, nodeName = "Test node",
                        radioSnapshot = MeshCoreRadioSnapshot(915_000, 62_500, 8, 5, 20, 22, 1, 0, 1, 2, true),
                    ),
                    null, null, onSave = { saved = it },
                )
            }
        }
        compose.onNodeWithText("Load current node values").performScrollTo().performClick()
        compose.onNodeWithText("Node name").performScrollTo().performTextReplacement("Updated node")
        compose.onNodeWithText("Base telemetry: Denied").performScrollTo().performClick()
        compose.onNodeWithText("Per contact").performClick()
        compose.onNodeWithText("Save intended profile").performScrollTo().performClick()
        compose.waitUntil(5_000) { saved != null }
        assertEquals(node, saved?.nodePublicKey)
        assertEquals("Updated node", saved?.name)
        assertEquals(915_000L, saved?.frequencyKhz)
        assertEquals(1, saved?.telemetryBase)
        assertEquals(1, saved?.telemetryLocation)
        assertEquals(2, saved?.telemetryEnvironment)
    }

    @Test
    fun configShowsReadOnlyNodeRadioValues() {
        compose.setContent {
            MeshCoreGatewayScreen(
                MeshCoreState(
                    phase = "VERIFIED", nodeName = "Test node",
                    radioSnapshot = MeshCoreRadioSnapshot(915_000, 62_500, 8, 5, 20, 22, 1, 0, 1, 2, true),
                ),
                emptyList(), emptyList(), StationSettings(), {}, { "" },
            )
        }
        compose.onNodeWithText("Config").performClick()
        compose.onNodeWithText("Frequency: 915.0 MHz").assertExists()
        compose.onNodeWithText("Transmit power: 20 dBm (node maximum 22 dBm)").assertExists()
        compose.onNodeWithText("Client repeat: on").assertExists()
        compose.onNodeWithText("Load current node values").assertExists()
    }

    @Test
    fun configShowsDisabledSyncAndNodeAdvertPolicy() {
        compose.setContent {
            MeshCoreGatewayScreen(
                MeshCoreState(phase = "VERIFIED", advertLocationPolicy = 0),
                emptyList(), emptyList(), StationSettings(), {}, { "" },
            )
        }
        compose.onNodeWithText("Config").performClick()
        compose.onNodeWithText("Use phone GPS for this node").assertExists()
        compose.onNodeWithContentDescription("Use phone GPS for this node").performScrollTo().assertIsOff()
        compose.onNodeWithContentDescription("Send scheduled zero-hop adverts").performScrollTo().assertIsOff()
        compose.onNodeWithText("Send scheduled zero-hop adverts").assertExists()
        compose.onNodeWithText("Position reporting interval minutes").assertExists()
        compose.onNodeWithText("Node advert location sharing at connection: off.", substring = true).assertExists()
    }

    @Test
    fun scheduleCanBeEnabledAndConfiguredWithoutPhoneGps() {
        val store = StationSettingsStore(InstrumentationRegistry.getInstrumentation().targetContext)
        runBlocking {
            store.setMeshCorePhonePositionEnabled(false)
            store.setMeshCoreScheduledAdvertEnabled(false)
            store.setMeshCoreAdvertIntervalMinutes(10)
        }
        try {
            compose.setContent {
                val settings = store.settings.collectAsState(initial = StationSettings())
                MeshCoreGatewayScreen(
                    MeshCoreState(phase = "VERIFIED", advertLocationPolicy = 1),
                    emptyList(), emptyList(), settings.value, {}, { "" },
                )
            }
            compose.onNodeWithText("Config").performClick()
            compose.onNodeWithContentDescription("Send scheduled zero-hop adverts").performScrollTo().performClick()
            compose.waitUntil(5_000) { runBlocking { store.settings.first().meshCoreScheduledAdvertEnabled } }
            compose.onNodeWithText("Position reporting interval minutes").performScrollTo().performTextReplacement("30")
            compose.onNodeWithText("Save reporting interval").performScrollTo().performClick()
            compose.waitUntil(5_000) { runBlocking { store.settings.first().meshCoreAdvertIntervalMinutes == 30 } }
            assertFalse(runBlocking { store.settings.first().meshCorePhonePositionEnabled })
        } finally {
            runBlocking { store.setMeshCoreScheduledAdvertEnabled(false) }
        }
    }
}
