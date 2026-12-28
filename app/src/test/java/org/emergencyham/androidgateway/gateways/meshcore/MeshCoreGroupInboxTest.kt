package org.emergencyham.androidgateway.gateways.meshcore

import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.emergencyham.androidgateway.data.GatewayDao
import org.emergencyham.androidgateway.data.Message
import org.emergencyham.androidgateway.data.ReceivedPacket
import org.junit.Assert.*
import org.junit.Test

class MeshCoreGroupInboxTest {
    private val messages = mutableListOf<Message>()
    private val receipts = mutableListOf<ReceivedPacket>()
    private val dao = requireNotNull(GatewayDao::class.java.cast(
        Proxy.newProxyInstance(GatewayDao::class.java.classLoader, arrayOf(GatewayDao::class.java)) { _, method, args ->
            when (method.name) {
                "insertConversation" -> 0L
                "insertMessage" -> { messages.add(args!![0] as Message); Unit }
                "updateMessage" -> {
                    val message = args!![0] as Message
                    messages[messages.indexOfFirst { it.id == message.id }] = message
                    Unit
                }
                "pendingMeshCoreGroupMessages" -> messages.filter {
                    it.state == "GROUP_WAITING" && it.sourceAddress == args!![0]
                }.toList()
                "insertReceivedPacket" -> {
                    val packet = args!![0] as ReceivedPacket
                    if (receipts.any { it.deduplicationKey == packet.deduplicationKey }) -1L
                    else { receipts.add(packet); receipts.size.toLong() }
                }
                else -> error("Unexpected DAO call ${method.name}")
            }
        },
    ))
    private val inbox = MeshCoreGroupInbox(dao)
    private val node = "34".repeat(32)
    private val state = MeshCoreState(
        phase = "VERIFIED", nodePublicKey = node, verificationId = "session",
        channelsComplete = true, channels = listOf(MeshCoreChannel(1, "FIELD", groupEligible = true)),
        groupKeyChannelIndex = 1, groupKeyName = "FIELD", groupKeyStatus = MeshCoreGroupKeyStatus.MATCH,
    )

    private fun channel(text: String, timestamp: Int = 42, slot: Int = 1): MeshCoreInbound =
        decodeMeshCoreInbound(byteArrayOf(8, slot.toByte(), 0, 0, timestamp.toByte(), 0, 0, 0) + text.toByteArray())

    @Test
    fun queuedMessagesWaitForInventoryAndDuplicatesAreNotRelayed() = runBlocking {
        inbox.stage(channel("field: hello"), node, 1, "FIELD", 10)
        assertTrue(inbox.resolve(state.copy(channelsComplete = false), 1, "FIELD", 11).isEmpty())
        assertEquals(1, messages.count { it.state == "GROUP_WAITING" })
        val relay = inbox.resolve(state, 1, "FIELD", 12).single()
        assertEquals("field: hello", relay.body)
        assertEquals("GROUP", relay.conversationScope)
        assertEquals("RELAY_PENDING", relay.state)
        inbox.stage(channel("field: hello"), node, 1, "FIELD", 13)
        assertTrue(inbox.resolve(state, 1, "FIELD", 14).isEmpty())
        assertEquals(1, messages.count { it.isEhnTraffic })
        assertEquals(1, messages.count { it.state == "GROUP_DUPLICATE" })
    }

    @Test
    fun onlySelectedChannelStagesAndChangedSettingsBlockQueuedRelay() = runBlocking {
        inbox.stage(channel("other", slot = 2), node, 1, "FIELD", 10)
        inbox.stage(channel("disabled"), node, null, "FIELD", 10)
        assertTrue(messages.isEmpty())
        inbox.stage(channel("queued"), node, 1, "FIELD", 10)
        assertTrue(inbox.resolve(state, 1, "OTHER", 11).isEmpty())
        assertEquals("GROUP_BLOCKED", messages.single().state)
    }

    @Test
    fun mismatchedKeyBlocksGroupResolutionAndSending() = runBlocking {
        val mismatched = state.copy(groupKeyStatus = MeshCoreGroupKeyStatus.MISMATCH)
        assertTrue(state.groupChannelMatchesSession(1, "FIELD", "session"))
        assertFalse(state.groupChannelMatchesSession(1, "FIELD", "old-session"))
        assertFalse(mismatched.groupChannelMatchesSession(1, "FIELD", "session"))
        inbox.stage(channel("not trusted"), node, 1, "FIELD", 10)
        assertTrue(inbox.resolve(mismatched, 1, "FIELD", 11).isEmpty())
        assertEquals("GROUP_BLOCKED", messages.single().state)
        assertTrue(prepareMeshCoreInboxSend(dao, mismatched, "&", "hello", 1, "FIELD").isFailure)
    }

    @Test
    fun missingTimestampDisplaysGroupMessageButDoesNotRelay() = runBlocking {
        inbox.stage(channel("hello", timestamp = 0), node, 1, "FIELD", 10)
        assertTrue(inbox.resolve(state, 1, "FIELD", 11).isEmpty())
        assertEquals("RELAY_BLOCKED", messages.single { it.isEhnTraffic }.state)
        assertTrue(receipts.isEmpty())
    }

    @Test
    fun inboxGroupSendRequiresSelectedChannelAndConfiguredAlias() = runBlocking {
        assertEquals(
            MeshCoreTransmit.Channel(1, "FIELD", "@gateway: hello"),
            prepareMeshCoreInboxSend(dao, state, "&field", "@gateway: hello", 1, "FIELD").getOrThrow(),
        )
        assertTrue(prepareMeshCoreInboxSend(dao, state, "&other", "hello", 1, "FIELD").isFailure)
        assertTrue(prepareMeshCoreInboxSend(dao, state, "&", "hello", null, "FIELD").isFailure)
        assertTrue(prepareMeshCoreInboxSend(dao, state.copy(channelsComplete = false), "&", "hello", 1, "FIELD").isFailure)
    }

    @Test
    fun publicZeroAndHashtagChannelsAreNotEligibleForGroup() {
        val publicKey = byteArrayOf(
            0x8b.toByte(), 0x33, 0x87.toByte(), 0xe9.toByte(), 0xc5.toByte(), 0xcd.toByte(),
            0xea.toByte(), 0x6a, 0xc9.toByte(), 0xe5.toByte(), 0xed.toByte(), 0xba.toByte(),
            0xa1.toByte(), 0x15, 0xcd.toByte(), 0x72,
        )
        val privateKey = ByteArray(16) { (it + 1).toByte() }
        assertFalse(meshCoreGroupChannelEligible("Public", publicKey))
        assertFalse(meshCoreGroupChannelEligible("renamed", publicKey))
        assertFalse(meshCoreGroupChannelEligible("private-test", ByteArray(16)))
        assertFalse(meshCoreGroupChannelEligible("#topic", privateKey))
        assertTrue(meshCoreGroupChannelEligible("private-test", privateKey))
        assertNull(state.copy(channels = listOf(MeshCoreChannel(1, "FIELD"))).groupChannel(1, "FIELD"))
        assertNull(state.groupChannel(1, "OTHER"))
    }
}
