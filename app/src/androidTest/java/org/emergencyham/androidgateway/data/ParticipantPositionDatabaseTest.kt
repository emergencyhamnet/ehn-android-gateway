package org.emergencyham.androidgateway.data

import android.content.Context
import android.Manifest
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.crypto.tink.subtle.Ed25519Sign
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.emergencyham.androidgateway.aprs.AprsReceivedPosition
import org.emergencyham.androidgateway.aprs.encodeAx25UiFrame
import org.emergencyham.androidgateway.aprs.encodeKissDataFrame
import org.emergencyham.androidgateway.gateways.kv4p.Kv4pAprsSession
import org.emergencyham.androidgateway.gateways.meshtastic.MeshtasticParticipantPosition
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreParticipantPosition
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreSession
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreContact
import org.emergencyham.androidgateway.gateways.meshcore.MeshCoreState
import org.emergencyham.androidgateway.gateways.meshcore.nextMeshCorePollingContact
import org.emergencyham.androidgateway.gateways.meshcore.parseMeshCoreParticipantPosition
import org.emergencyham.androidgateway.position.PhonePosition
import org.emergencyham.androidgateway.position.PhonePositionCache
import org.emergencyham.androidgateway.messaging.ProximityActionProcessor
import org.emergencyham.androidgateway.messaging.ProximityDeliveryProcessor
import org.emergencyham.androidgateway.messaging.ProximityDeliveryPlanner
import org.emergencyham.androidgateway.messaging.ProximityPlan
import org.emergencyham.androidgateway.messaging.ProximityPreparation
import org.emergencyham.androidgateway.messaging.ProximitySubmission
import org.emergencyham.androidgateway.settings.StationSettings
import org.emergencyham.androidgateway.transport.ByteStreamConnectionPhase
import org.emergencyham.androidgateway.transport.ByteStreamConnectionState
import org.emergencyham.androidgateway.transport.ByteStreamListener
import org.emergencyham.androidgateway.transport.ByteStreamTransport
import org.emergencyham.androidgateway.transport.ByteStreamTransportKind
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ParticipantPositionDatabaseTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val testDatabaseName = "participant-position-migration-test.db"
    private var database: GatewayDatabase? = null

    @Test
    fun meshCorePositionRequiresConsentAndRejectsDuplicateAndReplayedAdverts() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java)
            .build().also { database = it }
        val dao = db.gatewayDao()
        val key = "ab".repeat(32)
        val contact = Contact(
            id = "meshcore", displayName = "MeshCore", ehnHandle = "meshcore",
            meshCorePublicKey = key, verified = true, createdAt = 0, updatedAt = 0,
        )
        val observation = MeshCoreParticipantPosition(key, 40.0, -74.0, System.currentTimeMillis(), 100)
        dao.insertContact(contact)
        dao.recordMeshCorePosition(observation)
        assertNull(dao.getParticipantPosition(contact.id))
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        val enabled = requireNotNull(dao.getContact(contact.id))
        val enabledAt = requireNotNull(enabled.positionEnabledAt)
        dao.recordMeshCorePosition(observation.copy(receivedAt = enabledAt))
        assertNull(dao.getParticipantPosition(contact.id))
        dao.recordMeshCorePosition(observation.copy(receivedAt = enabledAt + 1))
        assertEquals(-74.0, requireNotNull(dao.getParticipantPosition(contact.id)).longitude, 0.0)
        dao.recordMeshCorePosition(observation.copy(longitude = -73.0, receivedAt = enabledAt + 1, advertTimestamp = 101))
        assertEquals(-73.0, requireNotNull(dao.getParticipantPosition(contact.id)).longitude, 0.0)
        dao.recordMeshCorePosition(observation.copy(longitude = -74.0, receivedAt = enabledAt + 2, advertTimestamp = 101))
        assertEquals(enabledAt + 1, requireNotNull(dao.getParticipantPosition(contact.id)).receivedAt)
        dao.insertContact(contact.copy(id = "duplicate", ehnHandle = "duplicate", enabled = false))
        dao.recordMeshCorePosition(observation.copy(longitude = -72.0, receivedAt = enabledAt + 3, advertTimestamp = 102))
        assertEquals(-73.0, requireNotNull(dao.getParticipantPosition(contact.id)).longitude, 0.0)
        dao.deleteContact(requireNotNull(dao.getContact("duplicate")))
        dao.recordMeshCorePosition(observation.copy(longitude = -72.0, receivedAt = enabledAt + 3, advertTimestamp = 102))
        assertEquals(-72.0, requireNotNull(dao.getParticipantPosition(contact.id)).longitude, 0.0)
        dao.updateContactWithPositionPolicy(enabled.copy(positionEnabled = false))
        assertNull(dao.getParticipantPosition(contact.id))
        dao.recordMeshCorePosition(observation.copy(receivedAt = enabledAt + 4, advertTimestamp = 103))
        assertNull(dao.getParticipantPosition(contact.id))
    }

    @Test
    fun signedMeshCoreAdvertReachesContactButPositionlessAdvertDoesNotRefreshIt() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java)
            .build().also { database = it }
        val dao = db.gatewayDao()
        val keys = Ed25519Sign.KeyPair.newKeyPair()
        val key = keys.publicKey.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val contact = Contact(
            id = "mesh", displayName = "Mesh", ehnHandle = "mesh",
            meshCorePublicKey = key, verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        val transport = FakeTransport()
        val session = MeshCoreSession(
            transport,
            onState = {},
            saveMessage = { _, _ -> },
            onRawReceived = { frame, receivedAt, _ ->
                parseMeshCoreParticipantPosition(frame, receivedAt)?.let { position ->
                    runBlocking { dao.recordMeshCorePosition(position) }
                }
            },
        )
        fun inbound(frame: ByteArray) = byteArrayOf(0x3e, frame.size.toByte(), (frame.size shr 8).toByte()) + frame
        fun advert(withPosition: Boolean, timestamp: Int): ByteArray {
            val time = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(timestamp).array()
            val data = if (withPosition) {
                byteArrayOf(0x91.toByte()) +
                    ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                        .putInt(40_123_456).putInt(-74_123_456).array() + "Station".toByteArray()
            } else byteArrayOf(0x81.toByte()) + "Station".toByteArray()
            val signature = Ed25519Sign(keys.privateKey).sign(keys.publicKey + time + data)
            return byteArrayOf(0x88.toByte(), 0, 0, 0x11, 0) + keys.publicKey + time + signature + data
        }
        try {
            session.connect()
            transport.listener.onBytesReceived(inbound(ByteArray(58).also { it[0] = 5; it[4] = 42 }))
            transport.listener.onBytesReceived(inbound(ByteArray(76).also { it[0] = 13; it[1] = 3 }))
            val writesBefore = transport.writes
            delay(10)
            transport.listener.onBytesReceived(inbound(advert(true, 100)))
            val saved = requireNotNull(dao.getParticipantPosition(contact.id))
            assertEquals(40.123456, saved.latitude, 0.0000001)
            assertEquals("SIGNED_ADVERTISEMENT", saved.provenance)
            transport.listener.onBytesReceived(inbound(advert(false, 101)))
            assertEquals(saved, dao.getParticipantPosition(contact.id))
            delay(10)
            transport.listener.onBytesReceived(inbound(advert(true, 102)))
            val refreshed = requireNotNull(dao.getParticipantPosition(contact.id))
            assertEquals(saved.latitude, refreshed.latitude, 0.0)
            assertTrue(refreshed.receivedAt > saved.receivedAt)
            assertEquals(writesBefore, transport.writes)
        } finally {
            session.close()
        }
    }

    @After
    fun cleanup() {
        PhonePositionCache.clear()
        database?.close()
        context.deleteDatabase(testDatabaseName)
    }

    @Test
    fun migrationPreservesContactsAndMessagesAndDefaultsPositionOff() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        context.openOrCreateDatabase(testDatabaseName, Context.MODE_PRIVATE, null).use { db ->
            createSchema(db, 17)
            db.execSQL(
                "INSERT INTO contacts(id, displayName, ehnHandle, preferredRoute, reviewStatus, " +
                    "aprsAddress, smsEnabled, gatewayEnabled, messagingMode, groupEnabled, verified, enabled, " +
                    "createdAt, updatedAt) VALUES ('old', 'Existing', 'existing', 'ACTIVE_GATEWAY', 'APPROVED', " +
                    "'N0CALL-1', 0, 1, 'BOTH', 1, 1, 1, 1, 1)",
            )
            db.execSQL("INSERT INTO conversations(id, title, createdAt, updatedAt) VALUES ('c', 'Existing', 1, 1)")
            db.execSQL(
                "INSERT INTO messages(id, conversationId, direction, sourceTransport, body, state, createdAt, " +
                    "updatedAt, conversationScope, isEhnTraffic) VALUES " +
                    "('m', 'c', 'INBOUND', 'APRS', 'preserved', 'RECEIVED', 1, 1, 'DIRECT', 1)",
            )
            db.version = 17
        }
        val migrated = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .addMigrations(GatewayDatabase.MIGRATION_17_18, GatewayDatabase.MIGRATION_18_19, GatewayDatabase.MIGRATION_19_20, GatewayDatabase.MIGRATION_20_21, GatewayDatabase.MIGRATION_21_22, GatewayDatabase.MIGRATION_22_23, GatewayDatabase.MIGRATION_23_24, GatewayDatabase.MIGRATION_24_25, GatewayDatabase.MIGRATION_25_26, GatewayDatabase.MIGRATION_26_27, GatewayDatabase.MIGRATION_27_28, GatewayDatabase.MIGRATION_28_29)
            .build().also { database = it }
        val dao = migrated.gatewayDao()
        val contact = requireNotNull(dao.getContact("old"))
        assertEquals("N0CALL-1", contact.aprsAddress)
        assertFalse(contact.positionEnabled)
        assertNull(contact.positionEnabledAt)
        assertEquals("preserved", dao.getMessage("m")?.body)
        assertNull(dao.getParticipantPosition("old"))
    }

    @Test
    fun migrationPreservesExistingAprsPosition() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        context.openOrCreateDatabase(testDatabaseName, Context.MODE_PRIVATE, null).use { db ->
            createSchema(db, 18)
            db.execSQL(
                "INSERT INTO contacts(id, displayName, ehnHandle, preferredRoute, reviewStatus, " +
                    "aprsAddress, smsEnabled, gatewayEnabled, messagingMode, groupEnabled, verified, enabled, " +
                    "createdAt, updatedAt, positionEnabled, positionEnabledAt) VALUES " +
                    "('old', 'Existing', 'existing', 'ACTIVE_GATEWAY', 'APPROVED', " +
                    "'N0CALL-1', 0, 1, 'BOTH', 1, 1, 1, 1, 1, 1, 2)",
            )
            db.execSQL(
                "INSERT INTO participant_positions(contactId, transport, endpoint, latitude, longitude, " +
                    "receivedAt, provenance) VALUES ('old', 'APRS', 'N0CALL-1', 40.0, -74.0, 3, 'LIVE_RF')",
            )
            db.version = 18
        }
        val migrated = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .addMigrations(GatewayDatabase.MIGRATION_18_19, GatewayDatabase.MIGRATION_19_20, GatewayDatabase.MIGRATION_20_21, GatewayDatabase.MIGRATION_21_22, GatewayDatabase.MIGRATION_22_23, GatewayDatabase.MIGRATION_23_24, GatewayDatabase.MIGRATION_24_25, GatewayDatabase.MIGRATION_25_26, GatewayDatabase.MIGRATION_26_27, GatewayDatabase.MIGRATION_27_28, GatewayDatabase.MIGRATION_28_29)
            .build().also { database = it }
        val position = requireNotNull(migrated.gatewayDao().getParticipantPosition("old"))
        assertEquals(-74.0, position.longitude, 0.0)
        assertEquals(3L, position.receivedAt)
        assertNull(position.precisionBits)
        assertTrue(requireNotNull(migrated.gatewayDao().getContact("old")).positionEnabled)
    }

    @Test
    fun migrationPreservesMeshCoreAdvertAndDefaultsRequestPermissionOff() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        val key = "ab".repeat(32)
        context.openOrCreateDatabase(testDatabaseName, Context.MODE_PRIVATE, null).use { db ->
            createSchema(db, 19)
            db.execSQL(
                "INSERT INTO contacts(id, displayName, ehnHandle, preferredRoute, reviewStatus, " +
                    "meshCorePublicKey, smsEnabled, gatewayEnabled, messagingMode, groupEnabled, verified, enabled, " +
                    "createdAt, updatedAt, positionEnabled, positionEnabledAt) VALUES " +
                    "('mesh', 'Mesh', 'mesh', 'ACTIVE_GATEWAY', 'APPROVED', ?, 0, 1, 'BOTH', 1, 1, 1, 1, 1, 1, 2)",
                arrayOf(key),
            )
            db.execSQL(
                "INSERT INTO participant_positions(contactId, transport, endpoint, latitude, longitude, " +
                    "receivedAt, provenance, reportedTimestamp) VALUES ('mesh', 'MESHCORE', ?, 40.0, -74.0, " +
                    "3, 'SIGNED_ADVERTISEMENT', '12345')",
                arrayOf(key),
            )
            db.version = 19
        }
        val migrated = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .addMigrations(GatewayDatabase.MIGRATION_19_20, GatewayDatabase.MIGRATION_20_21, GatewayDatabase.MIGRATION_21_22, GatewayDatabase.MIGRATION_22_23, GatewayDatabase.MIGRATION_23_24, GatewayDatabase.MIGRATION_24_25, GatewayDatabase.MIGRATION_25_26, GatewayDatabase.MIGRATION_26_27, GatewayDatabase.MIGRATION_27_28, GatewayDatabase.MIGRATION_28_29)
            .build().also { database = it }
        val dao = migrated.gatewayDao()
        val contact = requireNotNull(dao.getContact("mesh"))
        assertTrue(contact.positionEnabled)
        assertFalse(contact.meshCoreRequestsEnabled)
        assertNull(contact.meshCoreRequestsEnabledAt)
        val position = requireNotNull(dao.getParticipantPosition("mesh"))
        assertEquals(-74.0, position.longitude, 0.0)
        assertEquals(12345L, position.lastMeshCoreAdvertTimestamp)
    }

    @Test
    fun movementEventPersistsAndConsentRevocationDeletesRule() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        var db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .build().also { database = it }
        var dao = db.gatewayDao()
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        dao.configureMovementRule(contact.id, true, 100, true, true, null)
        delay(10)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.0, 0.0, null), System.currentTimeMillis())
        delay(10)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.002, 0.0, null), System.currentTimeMillis())
        assertTrue(requireNotNull(dao.getMovementRule(contact.id)).lastAlertDistanceMeters!! >= 100)
        db.close()
        db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .build().also { database = it }
        dao = db.gatewayDao()
        assertTrue(requireNotNull(dao.getMovementRule(contact.id)).lastAlertAt != null)
        dao.updateContactWithPositionPolicy(requireNotNull(dao.getContact(contact.id)).copy(positionEnabled = false))
        assertNull(dao.getMovementRule(contact.id))
        assertNull(dao.getParticipantPosition(contact.id))
    }

    @Test
    fun movementMigrationKeepsExistingPositionAndStartsWithNoRule() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        context.openOrCreateDatabase(testDatabaseName, Context.MODE_PRIVATE, null).use { db ->
            createSchema(db, 20)
            db.execSQL(
                "INSERT INTO contacts(id, displayName, ehnHandle, preferredRoute, reviewStatus, " +
                    "aprsAddress, smsEnabled, gatewayEnabled, messagingMode, groupEnabled, verified, enabled, " +
                    "createdAt, updatedAt, positionEnabled, positionEnabledAt) VALUES " +
                    "('old', 'Existing', 'existing', 'ACTIVE_GATEWAY', 'APPROVED', " +
                    "'N0CALL-1', 0, 1, 'BOTH', 1, 1, 1, 1, 1, 1, 2)",
            )
            db.execSQL(
                "INSERT INTO participant_positions(contactId, transport, endpoint, latitude, longitude, receivedAt, provenance) " +
                    "VALUES ('old', 'APRS', 'N0CALL-1', 40.0, -74.0, 3, 'LIVE_RF')",
            )
            db.version = 20
        }
        val db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .addMigrations(GatewayDatabase.MIGRATION_20_21, GatewayDatabase.MIGRATION_21_22, GatewayDatabase.MIGRATION_22_23, GatewayDatabase.MIGRATION_23_24, GatewayDatabase.MIGRATION_24_25, GatewayDatabase.MIGRATION_25_26, GatewayDatabase.MIGRATION_26_27, GatewayDatabase.MIGRATION_27_28, GatewayDatabase.MIGRATION_28_29).build().also { database = it }
        assertEquals(-74.0, requireNotNull(db.gatewayDao().getParticipantPosition("old")).longitude, 0.0)
        assertNull(db.gatewayDao().getMovementRule("old"))
    }

    @Test
    fun duplicateIdentityForcesNewMovementBaseline() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java)
            .build().also { database = it }
        val dao = db.gatewayDao()
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        dao.configureMovementRule(contact.id, true, 100, true, true, null)
        delay(10)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.0, 0.0, null), System.currentTimeMillis())
        assertTrue(requireNotNull(dao.getMovementRule(contact.id)).baselineLatitude != null)
        val duplicate = contact.copy(id = "duplicate", ehnHandle = "duplicate", enabled = false)
        dao.insertContact(duplicate)
        delay(10)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.002, 0.0, null), System.currentTimeMillis())
        assertNull(requireNotNull(dao.getMovementRule(contact.id)).baselineLatitude)
        dao.deleteContact(duplicate)
        delay(10)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.002, 0.0, null), System.currentTimeMillis())
        assertNull(requireNotNull(dao.getMovementRule(contact.id)).lastAlertAt)
    }

    @Test
    fun movementThresholdAcceptsOnlyConfiguredBounds() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java)
            .build().also { database = it }
        val dao = db.gatewayDao()
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        for (invalid in listOf(24, 5001)) {
            try {
                dao.configureMovementRule(contact.id, true, invalid, true, true, null)
                throw AssertionError("Invalid movement threshold accepted: $invalid")
            } catch (_: IllegalArgumentException) { }
        }
        dao.configureMovementRule(contact.id, true, 25, true, true, null)
        val first = requireNotNull(dao.getMovementRule(contact.id))
        assertEquals(25, first.thresholdMeters)
        dao.configureMovementRule(contact.id, true, 5000, true, true, first.configuredAt)
        assertEquals(5000, requireNotNull(dao.getMovementRule(contact.id)).thresholdMeters)
    }

    @Test
    fun existingMessageFreeMovementRuleRemainsLocalOnly() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        dao.configureMovementRule(contact.id, true, 100, true, true, null)
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.0, 0.0, null), System.currentTimeMillis())
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.002, 0.0, null), System.currentTimeMillis())
        assertTrue(requireNotNull(dao.getMovementRule(contact.id)).lastAlertAt != null)
        assertNull(dao.observeLatestMovementAction(contact.id).first())
    }

    @Test
    fun proximityMigrationPreservesMovementRule() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        context.openOrCreateDatabase(testDatabaseName, Context.MODE_PRIVATE, null).use { db ->
            createSchema(db, 21)
            db.execSQL(
                "INSERT INTO contacts(id, displayName, ehnHandle, preferredRoute, reviewStatus, " +
                    "aprsAddress, smsEnabled, gatewayEnabled, messagingMode, groupEnabled, verified, enabled, " +
                    "createdAt, updatedAt, positionEnabled, positionEnabledAt) VALUES " +
                    "('old', 'Existing', 'existing', 'ACTIVE_GATEWAY', 'APPROVED', " +
                    "'N0CALL-1', 0, 1, 'BOTH', 1, 1, 1, 1, 1, 1, 2)",
            )
            db.execSQL(
                "INSERT INTO movement_rules(contactId, enabled, thresholdMeters, allowUnknownFixTime, " +
                    "allowUnknownPrecision, configuredAt, baselineLatitude, baselineLongitude) " +
                    "VALUES ('old', 1, 125, 1, 1, 10, 40.0, -74.0)",
            )
            db.version = 21
        }
        val db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .addMigrations(GatewayDatabase.MIGRATION_21_22, GatewayDatabase.MIGRATION_22_23, GatewayDatabase.MIGRATION_23_24, GatewayDatabase.MIGRATION_24_25, GatewayDatabase.MIGRATION_25_26, GatewayDatabase.MIGRATION_26_27, GatewayDatabase.MIGRATION_27_28, GatewayDatabase.MIGRATION_28_29).build().also { database = it }
        val rule = requireNotNull(db.gatewayDao().getMovementRule("old"))
        assertEquals(125, rule.thresholdMeters)
        assertEquals("", rule.message)
        assertEquals(40.0, requireNotNull(rule.baselineLatitude), 0.0)
        assertTrue(db.gatewayDao().getProximityRules("old").isEmpty())
    }

    @Test
    fun phoneReferenceMigrationPreservesFixedRules() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        context.openOrCreateDatabase(testDatabaseName, Context.MODE_PRIVATE, null).use { db ->
            createSchema(db, 22)
            db.execSQL(
                "INSERT INTO proximity_rules(id, name, latitude, longitude, radiusMeters, maxAgeSeconds, " +
                    "entryMessage, exitMessage, enabled, allowUnknownFixTime, configuredAt, inside, lastEvent) " +
                    "VALUES ('fixed', 'Base', 40.0, -74.0, 1000, 300, '@x Arrived', '', 1, 0, 10, 1, 'ENTERED')",
            )
            db.version = 22
        }
        val db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .addMigrations(GatewayDatabase.MIGRATION_22_23, GatewayDatabase.MIGRATION_23_24, GatewayDatabase.MIGRATION_24_25, GatewayDatabase.MIGRATION_25_26, GatewayDatabase.MIGRATION_26_27, GatewayDatabase.MIGRATION_27_28, GatewayDatabase.MIGRATION_28_29).build().also { database = it }
        val rule = requireNotNull(db.gatewayDao().getProximityRule("fixed"))
        assertEquals("FIXED", rule.referenceType)
        assertEquals(true, rule.inside)
        assertEquals("ENTERED", rule.lastEvent)
        assertEquals(40.0, rule.latitude, 0.0)
    }

    @Test
    fun proximityActionQueuePersistsExpiresAndCancels() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        var db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName).build().also { database = it }
        var dao = db.gatewayDao()
        val now = System.currentTimeMillis()
        val rule = ProximityRule(
            id = "phone", contactId = null, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@test Arrived",
            exitMessage = "@test Left", enabled = true, allowUnknownFixTime = false,
            configuredAt = 0, entryAutoEnabled = true, exitAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        val configured = requireNotNull(dao.getProximityRule(rule.id))
        val start = maxOf(now, configured.configuredAt) + 1
        dao.evaluateProximityRules(null, ProximityObservation(0.002, 0.0, start, start, 1.0), start)
        assertTrue(dao.getProximityActions(rule.id).isEmpty())
        dao.evaluateProximityRules(null, ProximityObservation(0.0, 0.0, start + 1, start + 1, 1.0), start + 1)
        val action = dao.getProximityActions(rule.id).single()
        assertEquals("ENTERED", action.event)
        assertEquals("@test Arrived", action.message)
        assertEquals(action.eventAt + 600_000L, action.expiresAt)
        db.close()
        db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName).build().also { database = it }
        dao = db.gatewayDao()
        assertEquals(action, dao.getProximityAction(action.id))
        dao.expirePendingProximityActions(action.expiresAt - 1)
        assertEquals("PENDING", requireNotNull(dao.getProximityAction(action.id)).state)
        dao.expirePendingProximityActions(action.expiresAt)
        assertEquals("EXPIRED", requireNotNull(dao.getProximityAction(action.id)).state)
        dao.evaluateProximityRules(null, ProximityObservation(0.002, 0.0, start + 2, start + 2, 1.0), start + 2)
        val leaving = dao.getProximityActions(rule.id).single { it.event == "LEFT" }
        dao.deleteProximityRule(rule.id)
        assertEquals("CANCELLED", requireNotNull(dao.getProximityAction(leaving.id)).state)
    }

    @Test
    fun proximityMigrationKeepsExistingActionsDisabled() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        context.openOrCreateDatabase(testDatabaseName, Context.MODE_PRIVATE, null).use { db ->
            createSchema(db, 23)
            db.execSQL(
                "INSERT INTO proximity_rules(id, name, latitude, longitude, radiusMeters, maxAgeSeconds, " +
                    "entryMessage, exitMessage, enabled, allowUnknownFixTime, configuredAt) " +
                    "VALUES ('fixed', 'Base', 40.0, -74.0, 1000, 300, '@x Arrived', '@x Left', 1, 0, 10)",
            )
            db.version = 23
        }
        val db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .addMigrations(GatewayDatabase.MIGRATION_23_24, GatewayDatabase.MIGRATION_24_25, GatewayDatabase.MIGRATION_25_26, GatewayDatabase.MIGRATION_26_27, GatewayDatabase.MIGRATION_27_28, GatewayDatabase.MIGRATION_28_29).build().also { database = it }
        val rule = requireNotNull(db.gatewayDao().getProximityRule("fixed"))
        assertFalse(rule.entryAutoEnabled)
        assertFalse(rule.exitAutoEnabled)
        assertEquals("@x Arrived", rule.entryMessage)
        assertTrue(db.gatewayDao().getProximityActions(rule.id).isEmpty())
    }

    @Test
    fun proximityDeliveryPlansPreservePartialAndUncertainOutcomes() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val sms = Contact(
            id = "sms", displayName = "SMS", ehnHandle = "sms", preferredRoute = "SMS",
            smsNumber = "15550000001", verified = true, createdAt = 0, updatedAt = 0,
        )
        val aprs = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(sms)
        dao.insertContact(aprs)
        val rule = ProximityRule(
            id = "phone", contactId = null, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "& Arrived",
            exitMessage = "", enabled = true, allowUnknownFixTime = false, configuredAt = 0,
            entryAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        val configured = requireNotNull(dao.getProximityRule(rule.id))
        val now = configured.configuredAt + 1
        suspend fun plan(id: String) {
            dao.insertProximityAction(ProximityAction(
                id = id, ruleId = rule.id, ruleConfiguredAt = configured.configuredAt,
                event = "ENTERED", message = rule.entryMessage, eventAt = now,
                expiresAt = now + 600_000L, state = "PENDING", updatedAt = now,
            ))
            val deliveries = listOf(
                ProximityDelivery(id, "sms", "APRS", "SMS", "15550000001", sms.id, "&", null, "PENDING", now, senderHandle = "BASE"),
                ProximityDelivery(id, "aprs", "APRS", "APRS", "N0CALL-1", aprs.id, "&", null, "PENDING", now, senderHandle = "BASE"),
            )
            assertTrue(dao.createProximityDeliveryPlan(id, deliveries, now))
            assertFalse(dao.createProximityDeliveryPlan(id, deliveries, now))
        }
        plan("partial")
        assertTrue(dao.claimProximityDelivery("partial", "sms", now))
        assertFalse(dao.claimProximityDelivery("partial", "sms", now))
        assertTrue(dao.finishProximityDelivery("partial", "sms", "SUBMITTED", now, "Accepted locally"))
        dao.expirePendingProximityActions(now + 600_000L)
        assertEquals("PARTIAL", requireNotNull(dao.getProximityAction("partial")).state)
        assertEquals("EXPIRED", requireNotNull(dao.getProximityDelivery("partial", "aprs")).state)

        plan("interrupted")
        assertTrue(dao.claimProximityDelivery("interrupted", "aprs", now))
        dao.recoverInterruptedProximityActions(now + 1)
        assertEquals("UNCERTAIN", requireNotNull(dao.getProximityDelivery("interrupted", "aprs")).state)
        assertFalse(dao.claimProximityDelivery("interrupted", "aprs", now + 1))
        assertTrue(dao.claimProximityDelivery("interrupted", "sms", now + 1))
        assertTrue(dao.finishProximityDelivery("interrupted", "sms", "SUBMITTED", now + 1, "Accepted locally"))
        assertEquals("UNCERTAIN", requireNotNull(dao.getProximityAction("interrupted")).state)

        plan("processor")
        var radioReady = false
        val submissions = mutableListOf<String>()
        val processor = ProximityDeliveryProcessor(dao, { _, delivery ->
            if (delivery.targetKey == "aprs" && !radioReady) {
                ProximityPreparation.Waiting("Radio unavailable")
            } else {
                ProximityPreparation.Ready {
                    submissions.add(delivery.targetKey)
                    ProximitySubmission.Submitted("Accepted locally")
                }
            }
        }, { now })
        processor.processPending()
        assertEquals(listOf("sms"), submissions)
        assertEquals("PENDING", requireNotNull(dao.getProximityAction("processor")).state)
        radioReady = true
        processor.processPending()
        processor.processPending()
        assertEquals(listOf("sms", "aprs"), submissions)
        assertEquals("SUBMITTED", requireNotNull(dao.getProximityAction("processor")).state)

        plan("inflight")
        assertTrue(dao.claimProximityDelivery("inflight", "sms", now))
        dao.expirePendingProximityActions(now + 600_000L)
        assertEquals("PENDING", requireNotNull(dao.getProximityAction("inflight")).state)
        assertFalse(dao.claimProximityDelivery("inflight", "aprs", now + 600_000L))
        assertTrue(dao.finishProximityDelivery("inflight", "sms", "SUBMITTED", now + 600_001L, "Accepted locally"))
        assertEquals("PARTIAL", requireNotNull(dao.getProximityAction("inflight")).state)

        plan("uncertain")
        val attempts = mutableListOf<String>()
        val uncertainProcessor = ProximityDeliveryProcessor(dao, { _, delivery ->
            ProximityPreparation.Ready {
                attempts.add(delivery.targetKey)
                if (delivery.targetKey == "aprs") ProximitySubmission.Uncertain("Outcome unknown")
                else ProximitySubmission.Submitted("Accepted locally")
            }
        }, { now })
        uncertainProcessor.processPending()
        uncertainProcessor.processPending()
        assertEquals(listOf("aprs", "sms"), attempts)
        assertEquals("UNCERTAIN", requireNotNull(dao.getProximityAction("uncertain")).state)

        plan("changed")
        dao.updateContact(aprs.copy(aprsAddress = "N0CALL-2"))
        assertFalse(dao.claimProximityDelivery("changed", "aprs", now))
        assertEquals("CANCELLED", requireNotNull(dao.getProximityDelivery("changed", "aprs")).state)
        dao.deleteProximityRule(rule.id)
        assertEquals("CANCELLED", requireNotNull(dao.getProximityDelivery("changed", "sms")).state)
        assertEquals("CANCELLED", requireNotNull(dao.getProximityAction("changed")).state)
    }

    @Test
    fun proximityDeliveryMigrationPreservesPendingActions() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        context.openOrCreateDatabase(testDatabaseName, Context.MODE_PRIVATE, null).use { db ->
            createSchema(db, 24)
            db.execSQL(
                "INSERT INTO proximity_actions(id, ruleId, ruleConfiguredAt, event, message, eventAt, expiresAt, state, updatedAt) " +
                    "VALUES ('action', 'rule', 10, 'ENTERED', '@x Arrived', 20, 600020, 'PENDING', 20)",
            )
            db.version = 24
        }
        val db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .addMigrations(GatewayDatabase.MIGRATION_24_25, GatewayDatabase.MIGRATION_25_26, GatewayDatabase.MIGRATION_26_27, GatewayDatabase.MIGRATION_27_28, GatewayDatabase.MIGRATION_28_29).build().also { database = it }
        assertEquals("PENDING", requireNotNull(db.gatewayDao().getProximityAction("action")).state)
        assertTrue(db.gatewayDao().getProximityDeliveries("action").isEmpty())
    }

    @Test
    fun proximityMessageMigrationPreservesExistingDelivery() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        context.openOrCreateDatabase(testDatabaseName, Context.MODE_PRIVATE, null).use { db ->
            createSchema(db, 25)
            db.execSQL(
                "INSERT INTO proximity_actions(id, ruleId, ruleConfiguredAt, event, message, eventAt, expiresAt, state, updatedAt) " +
                    "VALUES ('action', 'rule', 10, 'ENTERED', '@x Arrived', 20, 600020, 'PENDING', 20)",
            )
            db.execSQL(
                "INSERT INTO proximity_deliveries(actionId, targetKey, gateway, transport, address, state, updatedAt, senderHandle) " +
                    "VALUES ('action', 'target', 'APRS', 'APRS', 'N0CALL-1', 'PENDING', 20, 'BASE')",
            )
            db.version = 25
        }
        val db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .addMigrations(GatewayDatabase.MIGRATION_25_26, GatewayDatabase.MIGRATION_26_27, GatewayDatabase.MIGRATION_27_28, GatewayDatabase.MIGRATION_28_29).build().also { database = it }
        val delivery = requireNotNull(db.gatewayDao().getProximityDelivery("action", "target"))
        assertEquals("PENDING", delivery.state)
        assertNull(delivery.transportMessageId)
    }

    @Test
    fun reportingIntervalMigrationPreservesRules() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        context.openOrCreateDatabase(testDatabaseName, Context.MODE_PRIVATE, null).use { db ->
            createSchema(db, 26)
            db.execSQL(
                "INSERT INTO proximity_rules(id, name, latitude, longitude, radiusMeters, maxAgeSeconds, " +
                    "entryMessage, exitMessage, enabled, allowUnknownFixTime, configuredAt, entryAutoEnabled) " +
                    "VALUES ('rule', 'Base', 0, 0, 100, 300, '@x Arrived', '', 1, 0, 10, 1)",
            )
            db.version = 26
        }
        val db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .addMigrations(GatewayDatabase.MIGRATION_26_27, GatewayDatabase.MIGRATION_27_28, GatewayDatabase.MIGRATION_28_29).build().also { database = it }
        val rule = requireNotNull(db.gatewayDao().getProximityRule("rule"))
        assertTrue(rule.entryAutoEnabled)
        assertEquals(0, rule.minReportingIntervalSeconds)
    }

    @Test
    fun reportingIntervalLimitsAutomaticMessagesButKeepsLocalTransitions() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val rule = ProximityRule(
            id = "phone", contactId = null, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@x Arrived", exitMessage = "@x Left",
            enabled = true, allowUnknownFixTime = false, configuredAt = 0,
            entryAutoEnabled = true, exitAutoEnabled = true, minReportingIntervalSeconds = 60,
        )
        dao.configureProximityRule(rule, null)
        val now = requireNotNull(dao.getProximityRule(rule.id)).configuredAt + 1
        suspend fun observe(distance: Double, time: Long) =
            dao.evaluateProximityRules(null, ProximityObservation(distance, 0.0, time, time, 1.0), time)
        observe(0.002, now)
        observe(0.0, now + 1)
        observe(0.002, now + 59_999)
        assertEquals("LEFT", requireNotNull(dao.getProximityRule(rule.id)).lastEvent)
        assertEquals(listOf("ENTERED"), dao.getProximityActions(rule.id).map { it.event })
        observe(0.0, now + 60_001)
        assertEquals(listOf("ENTERED", "ENTERED"), dao.getProximityActions(rule.id).map { it.event })
    }

    @Test
    fun proximityMessageIsLinkedAtomicallyAndSurvivesInterruptedSubmission() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        val rule = ProximityRule(
            id = "phone", contactId = null, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@aprs Arrived", exitMessage = "",
            enabled = true, allowUnknownFixTime = false, configuredAt = 0, entryAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        val configured = requireNotNull(dao.getProximityRule(rule.id))
        val now = configured.configuredAt + 1
        val action = ProximityAction(
            "action", rule.id, configured.configuredAt, "ENTERED", rule.entryMessage,
            now, now + 600_000, "PENDING", now,
        )
        dao.insertProximityAction(action)
        val delivery = ProximityDelivery(
            action.id, "target", "APRS", "APRS", "N0CALL-1", contact.id, null, null,
            "PENDING", now, senderHandle = "BASE",
        )
        assertTrue(dao.createProximityDeliveryPlan(action.id, listOf(delivery), now))
        val conversation = Conversation("aprs-out:N0CALL-1", "APRS", createdAt = now, updatedAt = now)
        val message = Message(
            id = "message", conversationId = conversation.id, direction = "OUTBOUND",
            sourceTransport = "APRS", sourceAddress = "BASE", destinationTransport = "APRS",
            destinationAddress = delivery.address, body = "@BASE: Arrived", state = "QUEUED",
            createdAt = now, updatedAt = now,
        )
        assertFalse(dao.stageProximityMessage(action.id, delivery.targetKey, conversation, message, now))
        assertNull(dao.getMessage(message.id))
        assertTrue(dao.claimProximityDelivery(action.id, delivery.targetKey, now))
        assertTrue(runCatching {
            dao.stageProximityMessage(action.id, delivery.targetKey, conversation, message.copy(destinationAddress = "N0CALL-2"), now)
        }.isFailure)
        assertNull(dao.getMessage(message.id))
        assertTrue(dao.stageProximityMessage(action.id, delivery.targetKey, conversation, message, now))
        assertEquals(message.id, requireNotNull(dao.getProximityDelivery(action.id, delivery.targetKey)).transportMessageId)
        assertEquals(message, dao.getMessage(message.id))
        dao.recoverInterruptedProximityActions(now + 1)
        assertEquals("UNCERTAIN", requireNotNull(dao.getProximityDelivery(action.id, delivery.targetKey)).state)
        assertEquals(message.id, requireNotNull(dao.getProximityDelivery(action.id, delivery.targetKey)).transportMessageId)
        assertEquals("UNCERTAIN", requireNotNull(dao.getMessage(message.id)).state)
        assertFalse(dao.claimProximityDelivery(action.id, delivery.targetKey, now + 1))
    }

    @Test
    fun proximityDeliveryCancelsWhenMonitoredAddressBecomesAmbiguous() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        val enabledAt = requireNotNull(requireNotNull(dao.getContact(contact.id)).positionEnabledAt)
        val rule = ProximityRule(
            id = "participant", contactId = contact.id, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@aprs Arrived", exitMessage = "",
            enabled = true, allowUnknownFixTime = true, configuredAt = 0, entryAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        val configured = requireNotNull(dao.getProximityRule(rule.id))
        val now = maxOf(configured.configuredAt, enabledAt) + 1
        dao.recordAprsPosition(contact.aprsAddress!!, AprsReceivedPosition(0.0, 0.0, null), now)
        val action = ProximityAction(
            id = "action", ruleId = rule.id, ruleConfiguredAt = configured.configuredAt,
            event = "ENTERED", message = rule.entryMessage, eventAt = now, expiresAt = now + 600_000,
            state = "PENDING", updatedAt = now,
        )
        dao.insertProximityAction(action)
        val delivery = ProximityDelivery(
            action.id, "aprs", "APRS", "APRS", "N0CALL-1", contact.id, null, null,
            "PENDING", now, senderHandle = "BASE",
        )
        assertTrue(dao.createProximityDeliveryPlan(action.id, listOf(delivery), now))
        dao.insertContact(contact.copy(id = "duplicate", ehnHandle = "duplicate", enabled = false))
        assertFalse(dao.claimProximityDelivery(action.id, delivery.targetKey, now))
        assertEquals("CANCELLED", requireNotNull(dao.getProximityAction(action.id)).state)
    }

    @Test
    fun proximityPlannerSnapshotsExistingEhnRoutes() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val sms = Contact(
            id = "sms", displayName = "SMS", ehnHandle = "sms", preferredRoute = "SMS",
            smsNumber = "15550000001", verified = true, createdAt = 0, updatedAt = 0,
        )
        val aprs = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(sms)
        dao.insertContact(aprs)
        val action = ProximityAction(
            id = "action", ruleId = "rule", ruleConfiguredAt = 1, event = "ENTERED",
            message = "& Arrived", eventAt = 20, expiresAt = 600020, state = "PENDING", updatedAt = 20,
        )
        val planner = ProximityDeliveryPlanner(dao)
        val aprsPlan = planner.plan(action, StationSettings(activeGateway = "APRS", stationAddress = "N0CALL-5"), 20).getOrThrow()
        assertEquals(setOf("CONTACT:sms", "CONTACT:aprs"), aprsPlan.map { it.targetKey }.toSet())
        assertTrue(aprsPlan.all { it.gateway == "APRS" && it.senderHandle == "N0CALL-5" })
        assertEquals("N0CALL-1", aprsPlan.single { it.contactId == aprs.id }.address)
        val directPlan = planner.plan(action.copy(message = "@sms Test"), StationSettings(
            activeGateway = "APRS", stationAddress = "N0CALL-5",
        ), 20).getOrThrow().single()
        assertEquals("SMS", directPlan.transport)
        assertEquals("15550000001", directPlan.address)
        val meshPlan = planner.plan(action, StationSettings(
            activeGateway = "MESHCORE", defaultGroup = "TEAM", meshCoreGroupChannelIndex = 2,
            gatewayEhnHandles = mapOf("MESHCORE" to "base"),
        ), 20).getOrThrow()
        assertEquals(setOf("CHANNEL:MESHCORE:2", "CONTACT:sms"), meshPlan.map { it.targetKey }.toSet())
        assertTrue(meshPlan.all { it.gateway == "MESHCORE" && it.senderHandle == "base" })
        assertTrue(planner.plan(action.copy(message = "@unknown Test"), StationSettings(), 20).isFailure)
    }

    @Test
    fun simulatedProximityEventPlansAndSubmitsEachGroupDestinationOnce() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        dao.insertContact(Contact(
            id = "sms", displayName = "SMS", ehnHandle = "sms", preferredRoute = "SMS",
            smsNumber = "15550000001", verified = true, createdAt = 0, updatedAt = 0,
        ))
        dao.insertContact(Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        ))
        val rule = ProximityRule(
            id = "phone", contactId = null, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "& Arrived", exitMessage = "",
            enabled = true, allowUnknownFixTime = false, configuredAt = 0, entryAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        val now = requireNotNull(dao.getProximityRule(rule.id)).configuredAt + 1
        dao.evaluateProximityRules(null, ProximityObservation(0.002, 0.0, now, now, 1.0), now)
        dao.evaluateProximityRules(null, ProximityObservation(0.0, 0.0, now + 1, now + 1, 1.0), now + 1)
        val action = dao.getProximityActions(rule.id).single()
        val planner = ProximityDeliveryPlanner(dao)
        val settings = StationSettings(activeGateway = "APRS", stationAddress = "N0CALL-5")
        val planning = ProximityActionProcessor(dao, { pending ->
            planner.plan(pending, settings, now + 1).fold(
                onSuccess = { ProximityPlan.Ready(it) },
                onFailure = { ProximityPlan.Rejected(requireNotNull(it.message)) },
            )
        }, { now + 1 })
        planning.processPending()
        val sent = mutableListOf<String>()
        var radioReady = false
        val delivery = ProximityDeliveryProcessor(dao, { _, target ->
            if (target.transport == "APRS" && !radioReady) ProximityPreparation.Waiting("Radio unavailable")
            else ProximityPreparation.Ready {
                sent.add(target.targetKey)
                ProximitySubmission.Submitted("Simulated local submission")
            }
        }, { now + 1 })
        delivery.processPending()
        assertEquals(listOf("CONTACT:sms"), sent)
        assertEquals("PENDING", requireNotNull(dao.getProximityAction(action.id)).state)
        radioReady = true
        delivery.processPending()
        planning.processPending()
        delivery.processPending()
        assertEquals(listOf("CONTACT:sms", "CONTACT:aprs"), sent)
        assertEquals("SUBMITTED", requireNotNull(dao.getProximityAction(action.id)).state)
    }

    @Test
    fun proximityPlanProcessorWaitsAndDoesNotPlanExpiredActions() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val rule = ProximityRule(
            id = "phone", contactId = null, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@test Arrived",
            exitMessage = "", enabled = true, allowUnknownFixTime = false, configuredAt = 0,
            entryAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        val configured = requireNotNull(dao.getProximityRule(rule.id))
        var now = configured.configuredAt + 1
        suspend fun enqueue(id: String) {
            dao.insertProximityAction(ProximityAction(
                id = id, ruleId = rule.id, ruleConfiguredAt = configured.configuredAt,
                event = "ENTERED", message = "@test Arrived", eventAt = now,
                expiresAt = now + 600_000L, state = "PENDING", updatedAt = now,
            ))
        }
        var ready = false
        fun delivery(action: ProximityAction) = ProximityDelivery(
            action.id, "sms", "APRS", "SMS", "15550000001", "sms", null, null,
            "PENDING", now, senderHandle = "BASE",
        )
        val processor = ProximityActionProcessor(dao, { action ->
            if (!ready) ProximityPlan.Waiting("Gateway unavailable")
            else ProximityPlan.Ready(listOf(delivery(action)))
        }, { now })
        enqueue("wait")
        processor.processPending()
        assertEquals("PENDING", requireNotNull(dao.getProximityAction("wait")).state)
        assertEquals("Gateway unavailable", requireNotNull(dao.getProximityAction("wait")).detail)
        ready = true
        processor.processPending()
        processor.processPending()
        assertEquals(1, dao.getProximityDeliveries("wait").size)
        assertEquals("PENDING", requireNotNull(dao.getProximityAction("wait")).state)

        enqueue("late")
        val late = ProximityActionProcessor(dao, { action ->
            val target = delivery(action)
            now += 600_000L
            ProximityPlan.Ready(listOf(target))
        }, { now })
        late.processPending()
        assertEquals("EXPIRED", requireNotNull(dao.getProximityAction("late")).state)
        assertTrue(dao.getProximityDeliveries("late").isEmpty())

        enqueue("late-wait")
        val lateWait = ProximityActionProcessor(dao, {
            now += 600_000L
            ProximityPlan.Waiting("Gateway unavailable")
        }, { now })
        lateWait.processPending()
        assertEquals("EXPIRED", requireNotNull(dao.getProximityAction("late-wait")).state)

        enqueue("invalid")
        ProximityActionProcessor(dao, { ProximityPlan.Ready(emptyList()) }, { now }).processPending()
        assertEquals("FAILED", requireNotNull(dao.getProximityAction("invalid")).state)
    }

    @Test
    fun proximityProcessorCancelsIfRuleChangesDuringPreparation() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val rule = ProximityRule(
            id = "phone", contactId = null, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@test Arrived",
            exitMessage = "", enabled = true, allowUnknownFixTime = false, configuredAt = 0,
            entryAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        val configured = requireNotNull(dao.getProximityRule(rule.id))
        val now = configured.configuredAt + 1
        dao.insertProximityAction(ProximityAction(
            id = "cancel", ruleId = rule.id, ruleConfiguredAt = configured.configuredAt,
            event = "ENTERED", message = rule.entryMessage, eventAt = now,
            expiresAt = now + 600_000L, state = "PENDING", updatedAt = now,
        ))
        ProximityActionProcessor(dao, { action ->
            dao.configureProximityRule(configured.copy(name = "Changed"), configured.configuredAt)
            ProximityPlan.Ready(listOf(ProximityDelivery(
                action.id, "sms", "APRS", "SMS", "15550000001", "sms", null, null,
                "PENDING", now, senderHandle = "BASE",
            )))
        }, { now }).processPending()
        assertTrue(dao.getProximityDeliveries("cancel").isEmpty())
        assertEquals("CANCELLED", requireNotNull(dao.getProximityAction("cancel")).state)
    }

    @Test
    fun phoneAndContactUpdatesProduceLocalTransitionsAndResetAfterCacheLoss() = runBlocking {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
        automation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_FINE_LOCATION)
        PhonePositionCache.clear()
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        dao.configureProximityRule(ProximityRule(
            id = "dynamic", contactId = contact.id, name = "Phone", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@aprs Arrived",
            exitMessage = "@aprs Left", enabled = true, allowUnknownFixTime = true,
            configuredAt = 0, referenceType = "PHONE",
        ), null)
        delay(20)
        var now = System.currentTimeMillis()
        dao.recordPhonePositionForProximity(context, PhonePosition(0.002, 0.0, 5f, now, "test"), now)
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.0, 0.0, null), System.currentTimeMillis())
        assertEquals(false, requireNotNull(dao.getProximityRule("dynamic")).inside)
        delay(20)
        now = System.currentTimeMillis()
        dao.recordPhonePositionForProximity(context, PhonePosition(0.0, 0.0, 5f, now, "test"), now)
        assertEquals("ENTERED", requireNotNull(dao.getProximityRule("dynamic")).lastEvent)
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(-0.002, 0.0, null), System.currentTimeMillis())
        assertEquals("LEFT", requireNotNull(dao.getProximityRule("dynamic")).lastEvent)
        val oldEventAt = requireNotNull(dao.getProximityRule("dynamic")).lastEventAt
        PhonePositionCache.clear()
        delay(20)
        now = System.currentTimeMillis()
        dao.recordPhonePositionForProximity(context, PhonePosition(-0.002, 0.0, 5f, now, "test"), now)
        assertEquals(true, requireNotNull(dao.getProximityRule("dynamic")).inside)
        assertEquals(oldEventAt, requireNotNull(dao.getProximityRule("dynamic")).lastEventAt)
        val duplicate = contact.copy(id = "duplicate", ehnHandle = "duplicate", enabled = false)
        dao.insertContact(duplicate)
        delay(20)
        now = System.currentTimeMillis()
        dao.recordPhonePositionForProximity(context, PhonePosition(0.002, 0.0, 5f, now, "test"), now)
        assertNull(requireNotNull(dao.getProximityRule("dynamic")).inside)
        dao.deleteContact(duplicate)
        delay(20)
        now = System.currentTimeMillis()
        dao.recordPhonePositionForProximity(context, PhonePosition(0.002, 0.0, 5f, now, "test"), now)
        assertEquals(false, requireNotNull(dao.getProximityRule("dynamic")).inside)
        assertEquals(oldEventAt, requireNotNull(dao.getProximityRule("dynamic")).lastEventAt)
    }

    @Test
    fun proximityRulesUseParticipantAndPhoneObservationsAndRevokeWithConsent() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        var db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .build().also { database = it }
        var dao = db.gatewayDao()
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        val participantRule = ProximityRule(
            id = "participant", contactId = contact.id, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@aprs Arrived", exitMessage = "@aprs Left",
            enabled = true, allowUnknownFixTime = true, configuredAt = 0,
        )
        dao.configureProximityRule(participantRule, null)
        dao.configureProximityRule(participantRule.copy(id = "phone", contactId = null), null)
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.002, 0.0, null), System.currentTimeMillis())
        var now = System.currentTimeMillis()
        dao.recordPhonePositionForProximity(context, PhonePosition(0.002, 0.0, 5f, now, "test"), now)
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.0, 0.0, null), System.currentTimeMillis())
        now = System.currentTimeMillis()
        dao.recordPhonePositionForProximity(context, PhonePosition(0.0, 0.0, 5f, now, "test"), now)
        assertEquals("ENTERED", requireNotNull(dao.getProximityRule("participant")).lastEvent)
        assertEquals("@aprs Arrived", requireNotNull(dao.getProximityRule("phone")).lastEventMessage)
        db.close()
        db = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .build().also { database = it }
        dao = db.gatewayDao()
        assertEquals("ENTERED", requireNotNull(dao.getProximityRule("participant")).lastEvent)
        assertEquals("@aprs Arrived", requireNotNull(dao.getProximityRule("phone")).lastEventMessage)
        val saved = requireNotNull(dao.getProximityRule("participant"))
        dao.configureProximityRule(saved.copy(name = "Updated base"), saved.configuredAt)
        assertNull(requireNotNull(dao.getProximityRule("participant")).lastEvent)
        assertEquals(true, requireNotNull(dao.getProximityRule("participant")).inside)
        dao.updateContactWithPositionPolicy(requireNotNull(dao.getContact(contact.id)).copy(positionEnabled = false))
        assertNull(dao.getProximityRule("participant"))
        assertTrue(dao.getProximityRule("phone") != null)
    }

    @Test
    fun savingParticipantRuleUsesOnlyFreshEligiblePositionWithoutSending() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.002, 0.0, null), System.currentTimeMillis())
        val rule = ProximityRule(
            id = "existing", contactId = contact.id, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@aprs Arrived", exitMessage = "@aprs Left",
            enabled = true, allowUnknownFixTime = true, configuredAt = 0, entryAutoEnabled = true, exitAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        var saved = requireNotNull(dao.getProximityRule(rule.id))
        assertEquals(false, saved.inside)
        assertNull(saved.lastEvent)
        assertTrue(dao.getProximityActions(rule.id).isEmpty())

        dao.configureProximityRule(saved.copy(latitude = 0.002), saved.configuredAt)
        saved = requireNotNull(dao.getProximityRule(rule.id))
        assertEquals(true, saved.inside)
        assertNull(saved.lastEvent)
        assertTrue(dao.getProximityActions(rule.id).isEmpty())
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.0, 0.0, null), System.currentTimeMillis())
        assertEquals("LEFT", requireNotNull(dao.getProximityRule(rule.id)).lastEvent)
        assertEquals("LEFT", dao.getProximityActions(rule.id).single().event)

        dao.configureProximityRule(rule.copy(id = "unknown", allowUnknownFixTime = false), null)
        assertNull(requireNotNull(dao.getProximityRule("unknown")).inside)
        val currentContact = requireNotNull(dao.getContact(contact.id))
        dao.updateContact(currentContact.copy(positionEnabledAt = System.currentTimeMillis() - 600_000))
        val position = requireNotNull(dao.getParticipantPosition(contact.id))
        dao.saveParticipantPosition(position.copy(receivedAt = System.currentTimeMillis() - 301_000))
        dao.configureProximityRule(rule.copy(id = "stale"), null)
        assertNull(requireNotNull(dao.getProximityRule("stale")).inside)
        dao.saveParticipantPosition(position)
        dao.insertContact(contact.copy(id = "duplicate", ehnHandle = "duplicate", enabled = false))
        dao.configureProximityRule(rule.copy(id = "ambiguous"), null)
        assertNull(requireNotNull(dao.getProximityRule("ambiguous")).inside)
    }

    @Test
    fun dayLongAgeKeepsOldReportAsBaselineForDeparture() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val now = System.currentTimeMillis()
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, positionEnabled = true, positionEnabledAt = now - 26 * 3_600_000L,
            createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.saveParticipantPosition(ParticipantPosition(
            contactId = contact.id, transport = "APRS", endpoint = "N0CALL-1",
            latitude = 0.0, longitude = 0.0, receivedAt = now - 23 * 3_600_000L, provenance = "LIVE_RF",
        ))
        val rule = ProximityRule(
            id = "day", contactId = contact.id, name = "Base", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 86_400, entryMessage = "", exitMessage = "@aprs Left",
            enabled = true, allowUnknownFixTime = true, configuredAt = 0, exitAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        assertEquals(true, requireNotNull(dao.getProximityRule(rule.id)).inside)
        assertTrue(dao.getProximityActions(rule.id).isEmpty())
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.002, 0.0, null), System.currentTimeMillis())
        assertEquals("LEFT", dao.getProximityActions(rule.id).single().event)
        val failure = runCatching { dao.configureProximityRule(rule.copy(id = "too-old", maxAgeSeconds = 86_401), null) }
        assertTrue(failure.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun existingPhoneAndParticipantPositionsSeedRulesAndBothCanTriggerLater() = runBlocking {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
        automation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_FINE_LOCATION)
        PhonePositionCache.clear()
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.0, 0.0, null), System.currentTimeMillis())
        var now = System.currentTimeMillis()
        dao.recordPhonePositionForProximity(context, PhonePosition(0.002, 0.0, 5f, now, "test"), now)
        delay(20)
        val rule = ProximityRule(
            id = "dynamic", contactId = contact.id, name = "Phone", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@aprs Arrived", exitMessage = "@aprs Left",
            enabled = true, allowUnknownFixTime = true, configuredAt = 0, referenceType = "PHONE",
            entryAutoEnabled = true, exitAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        dao.configureProximityRule(rule.copy(id = "phone-fixed", contactId = null, referenceType = "FIXED"), null)
        assertEquals(false, requireNotNull(dao.getProximityRule(rule.id)).inside)
        assertEquals(false, requireNotNull(dao.getProximityRule("phone-fixed")).inside)
        assertTrue(dao.getProximityActions(rule.id).isEmpty())
        delay(20)
        now = System.currentTimeMillis()
        dao.recordPhonePositionForProximity(context, PhonePosition(0.0, 0.0, 5f, now, "test"), now)
        assertEquals("ENTERED", requireNotNull(dao.getProximityRule(rule.id)).lastEvent)
        assertEquals("ENTERED", requireNotNull(dao.getProximityRule("phone-fixed")).lastEvent)
        val saved = requireNotNull(dao.getProximityRule(rule.id))
        dao.configureProximityRule(saved.copy(name = "Updated phone"), saved.configuredAt)
        assertEquals(true, requireNotNull(dao.getProximityRule(rule.id)).inside)
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.002, 0.0, null), System.currentTimeMillis())
        assertEquals("LEFT", requireNotNull(dao.getProximityRule(rule.id)).lastEvent)
    }

    @Test
    fun freshExistingParticipantCanWaitForPhonePositionToEstablishBaseline() = runBlocking {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        automation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_COARSE_LOCATION)
        automation.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_FINE_LOCATION)
        PhonePositionCache.clear()
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val contact = Contact(
            id = "aprs", displayName = "APRS", ehnHandle = "aprs", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        delay(20)
        dao.recordAprsPosition("N0CALL-1", AprsReceivedPosition(0.0, 0.0, null), System.currentTimeMillis())
        val rule = ProximityRule(
            id = "waiting", contactId = contact.id, name = "Phone", latitude = 0.0, longitude = 0.0,
            radiusMeters = 100, maxAgeSeconds = 300, entryMessage = "@aprs Arrived", exitMessage = "",
            enabled = true, allowUnknownFixTime = true, configuredAt = 0, referenceType = "PHONE",
            entryAutoEnabled = true,
        )
        dao.configureProximityRule(rule, null)
        assertNull(requireNotNull(dao.getProximityRule(rule.id)).inside)
        delay(20)
        val now = System.currentTimeMillis()
        dao.recordPhonePositionForProximity(context, PhonePosition(0.002, 0.0, 5f, now, "test"), now)
        assertEquals(false, requireNotNull(dao.getProximityRule(rule.id)).inside)
        assertTrue(dao.getProximityActions(rule.id).isEmpty())

        val second = contact.copy(id = "second", ehnHandle = "second", aprsAddress = "N0CALL-2")
        dao.insertContact(second)
        dao.updateContactWithPositionPolicy(second.copy(positionEnabled = true))
        dao.configureProximityRule(rule.copy(id = "waiting-contact", contactId = second.id), null)
        assertNull(requireNotNull(dao.getProximityRule("waiting-contact")).inside)
        delay(20)
        dao.recordAprsPosition("N0CALL-2", AprsReceivedPosition(0.0, 0.0, null), System.currentTimeMillis())
        assertEquals(false, requireNotNull(dao.getProximityRule("waiting-contact")).inside)
        assertTrue(dao.getProximityActions("waiting-contact").isEmpty())
    }

    @Test
    fun meshCoreRequestsEnforceLimitsDisableWithoutPositionAndPreserveAdvertReplayGuard() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java)
            .build().also { database = it }
        val dao = db.gatewayDao()
        val key = "ab".repeat(32)
        val contact = Contact(
            id = "mesh", displayName = "Mesh", ehnHandle = "mesh", meshCorePublicKey = key,
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true, meshCoreRequestsEnabled = true))
        val enabled = requireNotNull(dao.getContact(contact.id))
        val t = requireNotNull(enabled.meshCoreRequestsEnabledAt) + 10
        dao.recordMeshCorePosition(MeshCoreParticipantPosition(key, 40.0, -74.0, t, 100))
        val first = dao.beginMeshCorePositionRequest(contact.id, key, t)
        dao.markMeshCorePositionRequestSubmitted(first, t + 1)
        assertTrue(requireNotNull(dao.getContact(contact.id)).meshCoreRequestStatus.orEmpty().contains("waiting"))
        dao.finishMeshCorePositionResponse(first, 41.0, -73.0, t + 2)
        var saved = requireNotNull(dao.getParticipantPosition(contact.id))
        assertEquals("REQUEST_RESPONSE", saved.provenance)
        assertEquals(100L, saved.lastMeshCoreAdvertTimestamp)
        dao.recordMeshCorePosition(MeshCoreParticipantPosition(key, 42.0, -72.0, t + 3, 100))
        assertEquals(41.0, requireNotNull(dao.getParticipantPosition(contact.id)).latitude, 0.0)
        try {
            dao.beginMeshCorePositionRequest(contact.id, key, t + 299_999)
            throw AssertionError("Per-contact limit did not apply")
        } catch (_: IllegalArgumentException) { }
        val second = dao.beginMeshCorePositionRequest(contact.id, key, t + 300_000)
        dao.finishMeshCorePositionResponse(second, null, null, t + 300_001)
        val stopped = requireNotNull(dao.getContact(contact.id))
        assertFalse(stopped.meshCoreRequestsEnabled)
        assertTrue(stopped.meshCoreRequestStatus.orEmpty().contains("no position"))
        saved = requireNotNull(dao.getParticipantPosition(contact.id))
        assertEquals(41.0, saved.latitude, 0.0)
        try {
            dao.beginMeshCorePositionRequest(contact.id, key, t + 600_000)
            throw AssertionError("Disabled permission did not block request")
        } catch (_: IllegalArgumentException) { }
    }

    @Test
    fun meshCoreRequestRejectsRevokedResponseAndKeepsGatewayLimitAfterRecovery() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java)
            .build().also { database = it }
        val dao = db.gatewayDao()
        val key1 = "ab".repeat(32)
        val key2 = "cd".repeat(32)
        val first = Contact(
            id = "first", displayName = "First", ehnHandle = "first", meshCorePublicKey = key1,
            verified = true, createdAt = 0, updatedAt = 0,
        )
        val second = first.copy(id = "second", ehnHandle = "second", meshCorePublicKey = key2)
        for (contact in listOf(first, second)) {
            dao.insertContact(contact)
            dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true, meshCoreRequestsEnabled = true))
        }
        val enabled = requireNotNull(dao.getContact(first.id))
        val t = maxOf(
            requireNotNull(enabled.meshCoreRequestsEnabledAt),
            requireNotNull(dao.getContact(second.id)?.meshCoreRequestsEnabledAt),
        ) + 10
        val request = dao.beginMeshCorePositionRequest(first.id, key1, t)
        try {
            dao.beginMeshCorePositionRequest(second.id, key2, t + 59_999)
            throw AssertionError("Gateway limit did not apply")
        } catch (_: IllegalArgumentException) { }
        dao.updateContactWithPositionPolicy(enabled.copy(meshCoreRequestsEnabled = false))
        dao.finishMeshCorePositionResponse(request, 40.0, -74.0, t + 1)
        assertNull(dao.getParticipantPosition(first.id))
        assertEquals("REVOKED", dao.getMeshCorePositionRequest(request.id)?.state)
        val next = dao.beginMeshCorePositionRequest(second.id, key2, t + 60_000)
        dao.recoverInterruptedMeshCorePositionRequests(t + 60_001)
        assertEquals("UNCERTAIN", dao.getMeshCorePositionRequest(next.id)?.state)
        assertTrue(requireNotNull(dao.getContact(second.id)).meshCoreRequestStatus.orEmpty().contains("uncertain"))
    }

    @Test
    fun lateNoPositionCannotDisableNewPermissionAfterClockMovesBackwards() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java)
            .build().also { database = it }
        val dao = db.gatewayDao()
        val key = "ef".repeat(32)
        val contact = Contact(
            id = "mesh", displayName = "Mesh", ehnHandle = "mesh", meshCorePublicKey = key,
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true, meshCoreRequestsEnabled = true))
        val futurePermission = System.currentTimeMillis() + 10_000
        dao.updateContact(requireNotNull(dao.getContact(contact.id)).copy(meshCoreRequestsEnabledAt = futurePermission))
        val request = dao.beginMeshCorePositionRequest(contact.id, key, futurePermission + 1)
        dao.updateContactWithPositionPolicy(requireNotNull(dao.getContact(contact.id)).copy(meshCoreRequestsEnabled = false))
        dao.updateContactWithPositionPolicy(requireNotNull(dao.getContact(contact.id)).copy(meshCoreRequestsEnabled = true))
        assertTrue(requireNotNull(dao.getContact(contact.id)).meshCoreRequestsEnabledAt!! > futurePermission)
        dao.finishMeshCorePositionResponse(request, null, null, futurePermission + 2)
        assertTrue(requireNotNull(dao.getContact(contact.id)).meshCoreRequestsEnabled)
        assertEquals("REVOKED", dao.getMeshCorePositionRequest(request.id)?.state)
    }

    @Test
    fun migrationDoesNotTurnManualPermissionIntoScheduledRequests() = runBlocking {
        context.deleteDatabase(testDatabaseName)
        context.openOrCreateDatabase(testDatabaseName, Context.MODE_PRIVATE, null).use { db ->
            createSchema(db, 28)
            db.execSQL(
                "INSERT INTO contacts(id, displayName, ehnHandle, preferredRoute, reviewStatus, " +
                    "meshCorePublicKey, smsEnabled, gatewayEnabled, messagingMode, groupEnabled, verified, enabled, " +
                    "createdAt, updatedAt, positionEnabled, positionEnabledAt, meshCoreRequestsEnabled, " +
                    "meshCoreRequestsEnabledAt) VALUES " +
                    "('mesh', 'Mesh', 'mesh', 'ACTIVE_GATEWAY', 'APPROVED', ?, 0, 1, 'BOTH', 1, 1, 1, 1, 1, 1, 2, 1, 3)",
                arrayOf("ab".repeat(32)),
            )
            db.version = 28
        }
        val migrated = Room.databaseBuilder(context, GatewayDatabase::class.java, testDatabaseName)
            .addMigrations(GatewayDatabase.MIGRATION_28_29).build().also { database = it }
        val contact = requireNotNull(migrated.gatewayDao().getContact("mesh"))
        assertTrue(contact.meshCoreRequestsEnabled)
        assertFalse(contact.meshCorePollingEnabled)
        assertEquals(10, contact.meshCorePollingIntervalMinutes)
    }

    @Test
    fun scheduledRequestsHonorIntervalAndPauseUntilExplicitlyReenabled() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val key = "ef".repeat(32)
        val contact = Contact(
            id = "poll", displayName = "Poll", ehnHandle = "poll", meshCorePublicKey = key,
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(
            positionEnabled = true, meshCoreRequestsEnabled = true,
            meshCorePollingEnabled = true, meshCorePollingIntervalMinutes = 10,
        ))
        val enabled = requireNotNull(dao.getContact(contact.id))
        val t = requireNotNull(enabled.meshCoreRequestsEnabledAt) + 10
        val state = MeshCoreState(
            phase = "VERIFIED", contactsComplete = true,
            contacts = listOf(MeshCoreContact(key, "Poll")), nodePublicKey = "ab".repeat(32),
        )
        assertNull(nextMeshCorePollingContact(dao, state.copy(contactsComplete = false), t))
        assertEquals(contact.id, nextMeshCorePollingContact(dao, state, t))
        val first = dao.beginMeshCorePositionRequest(contact.id, key, t, scheduled = true)
        assertNull(nextMeshCorePollingContact(dao, state, t + 600_000))
        try {
            dao.beginMeshCorePositionRequest(contact.id, key, t + 600_000, scheduled = true)
            throw AssertionError("An active request must block another")
        } catch (_: IllegalArgumentException) { }
        dao.finishMeshCorePositionResponse(first, 40.0, -74.0, t + 1)
        assertNull(nextMeshCorePollingContact(dao, state, t + 599_999))
        try {
            dao.beginMeshCorePositionRequest(contact.id, key, t + 599_999, scheduled = true)
            throw AssertionError("The chosen request interval must be enforced")
        } catch (_: IllegalArgumentException) { }
        val second = dao.beginMeshCorePositionRequest(contact.id, key, t + 600_000, scheduled = true)
        dao.failMeshCorePositionRequest(second, "UNCERTAIN", "Connection lost.", t + 600_001)
        val paused = requireNotNull(dao.getContact(contact.id))
        assertFalse(paused.meshCorePollingEnabled)
        assertFalse(paused.meshCoreRequestsEnabled)
        assertTrue(paused.meshCoreRequestStatus.orEmpty().contains("paused"))
        assertNull(nextMeshCorePollingContact(dao, state, t + 1_200_000))
        try {
            dao.beginMeshCorePositionRequest(contact.id, key, t + 1_200_000, scheduled = true)
            throw AssertionError("Uncertain requests must remain paused")
        } catch (_: IllegalArgumentException) { }
        dao.updateContactWithPositionPolicy(paused.copy(meshCoreRequestsEnabled = true, meshCorePollingEnabled = true))
        val reenabled = requireNotNull(dao.getContact(contact.id))
        assertTrue(reenabled.meshCoreRequestsEnabledAt!! > second.permissionAt)
        assertEquals(contact.id, nextMeshCorePollingContact(dao, state, t + 900_000))
        val third = dao.beginMeshCorePositionRequest(contact.id, key, t + 900_000, scheduled = true)
        dao.finishMeshCorePositionResponse(third, null, null, t + 900_001)
        assertFalse(requireNotNull(dao.getContact(contact.id)).meshCorePollingEnabled)
    }

    @Test
    fun interruptedSchedulePausesAndOldFailureCannotPauseNewPermission() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val key = "ab".repeat(32)
        val contact = Contact(
            id = "poll", displayName = "Poll", ehnHandle = "poll", meshCorePublicKey = key,
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(
            positionEnabled = true, meshCoreRequestsEnabled = true, meshCorePollingEnabled = true,
        ))
        var saved = requireNotNull(dao.getContact(contact.id))
        val t = requireNotNull(saved.meshCoreRequestsEnabledAt) + 10
        val first = dao.beginMeshCorePositionRequest(contact.id, key, t, scheduled = true)
        dao.recoverInterruptedMeshCorePositionRequests(t + 1)
        saved = requireNotNull(dao.getContact(contact.id))
        assertEquals("UNCERTAIN", dao.getMeshCorePositionRequest(first.id)?.state)
        assertFalse(saved.meshCorePollingEnabled)
        assertTrue(saved.meshCoreRequestStatus.orEmpty().contains("uncertain"))
        dao.updateContactWithPositionPolicy(saved.copy(meshCoreRequestsEnabled = true, meshCorePollingEnabled = true))
        saved = requireNotNull(dao.getContact(contact.id))
        val second = dao.beginMeshCorePositionRequest(contact.id, key, t + 300_000, scheduled = true)
        dao.updateContactWithPositionPolicy(saved.copy(meshCoreRequestsEnabled = false, meshCorePollingEnabled = false))
        saved = requireNotNull(dao.getContact(contact.id))
        dao.updateContactWithPositionPolicy(saved.copy(meshCoreRequestsEnabled = true, meshCorePollingEnabled = true))
        dao.failMeshCorePositionRequest(second, "UNCERTAIN", "Connection lost.", t + 300_001)
        assertTrue(requireNotNull(dao.getContact(contact.id)).meshCorePollingEnabled)
    }

    @Test
    fun scheduledSelectionSkipsAmbiguousContactsAndRespectsGatewayCooldown() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java).build().also { database = it }
        val dao = db.gatewayDao()
        val keyA = "aa".repeat(32)
        val keyB = "bb".repeat(32)
        val first = Contact(
            id = "a", displayName = "A", ehnHandle = "a", meshCorePublicKey = keyA,
            verified = true, createdAt = 0, updatedAt = 0,
        )
        val second = first.copy(id = "b", displayName = "B", ehnHandle = "b", meshCorePublicKey = keyB)
        for (contact in listOf(first, second)) {
            dao.insertContact(contact)
            dao.updateContactWithPositionPolicy(contact.copy(
                positionEnabled = true, meshCoreRequestsEnabled = true, meshCorePollingEnabled = true,
            ))
        }
        val duplicate = first.copy(id = "duplicate", ehnHandle = "duplicate", enabled = false)
        dao.insertContact(duplicate)
        val t = maxOf(
            requireNotNull(dao.getContact("a")?.meshCoreRequestsEnabledAt),
            requireNotNull(dao.getContact("b")?.meshCoreRequestsEnabledAt),
        ) + 10
        val state = MeshCoreState(
            phase = "VERIFIED", contactsComplete = true, nodePublicKey = "cc".repeat(32),
            contacts = listOf(MeshCoreContact(keyA, "A"), MeshCoreContact(keyB, "B")),
        )
        assertEquals("b", nextMeshCorePollingContact(dao, state, t))
        val request = dao.beginMeshCorePositionRequest("b", keyB, t, scheduled = true)
        dao.finishMeshCorePositionResponse(request, 40.0, -74.0, t + 1)
        dao.deleteContact(duplicate)
        assertNull(nextMeshCorePollingContact(dao, state, t + 59_999))
        assertEquals("a", nextMeshCorePollingContact(dao, state, t + 60_000))
    }

    private fun createSchema(db: SQLiteDatabase, version: Int) {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val schema = assets.open("org.emergencyham.androidgateway.data.GatewayDatabase/$version.json")
            .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val name = entity.getString("tableName")
            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", name))
            val indices = entity.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", name))
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
    }

    @Test
    fun meshtasticPositionRequiresConsentAndClearsWhenNodeChanges() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java)
            .build().also { database = it }
        val dao = db.gatewayDao()
        val contact = Contact(
            id = "mesh", displayName = "Mesh", ehnHandle = "mesh",
            meshtasticNodeId = "!1234abcd", verified = true, createdAt = 0, updatedAt = 0,
        )
        val observation = MeshtasticParticipantPosition(
            "!1234abcd", 1, 40.0, -74.0, System.currentTimeMillis(), null, 16,
        )
        dao.insertContact(contact)
        dao.recordMeshtasticPosition(observation)
        assertNull(dao.getParticipantPosition(contact.id))
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        val enabled = requireNotNull(dao.getContact(contact.id))
        val enabledAt = requireNotNull(enabled.positionEnabledAt)
        dao.recordMeshtasticPosition(observation.copy(receivedAt = enabledAt))
        assertNull(dao.getParticipantPosition(contact.id))
        dao.recordMeshtasticPosition(observation.copy(receivedAt = enabledAt + 1))
        val saved = requireNotNull(dao.getParticipantPosition(contact.id))
        assertEquals("MESHTASTIC", saved.transport)
        assertEquals(16, saved.precisionBits)
        dao.insertContact(contact.copy(id = "duplicate", ehnHandle = "duplicate", enabled = false))
        dao.recordMeshtasticPosition(observation.copy(longitude = -73.0, receivedAt = enabledAt + 2))
        assertEquals(-74.0, requireNotNull(dao.getParticipantPosition(contact.id)).longitude, 0.0)
        dao.deleteContact(requireNotNull(dao.getContact("duplicate")))
        dao.recordMeshtasticPosition(observation.copy(longitude = -72.0, receivedAt = enabledAt))
        assertEquals(-74.0, requireNotNull(dao.getParticipantPosition(contact.id)).longitude, 0.0)
        dao.updateContactWithPositionPolicy(enabled.copy(meshtasticNodeId = "!1234abce"))
        assertFalse(requireNotNull(dao.getContact(contact.id)).positionEnabled)
        assertNull(dao.getParticipantPosition(contact.id))
    }

    @Test
    fun collectionRequiresConsentAndUniqueEligibleContactAndNeverReplaysOldObservations() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java)
            .build().also { database = it }
        val dao = db.gatewayDao()
        val contact = Contact(
            id = "one", displayName = "One", ehnHandle = "one", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        val observation = AprsReceivedPosition(40.0, -74.0, null)
        dao.insertContact(contact)
        dao.recordAprsPosition("N0CALL-1", observation, System.currentTimeMillis())
        assertNull(dao.getParticipantPosition(contact.id))

        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        val enabled = requireNotNull(dao.getContact(contact.id))
        val enabledAt = requireNotNull(enabled.positionEnabledAt)
        dao.recordAprsPosition("N0CALL-1", observation, enabledAt)
        assertNull(dao.getParticipantPosition(contact.id))
        dao.recordAprsPosition("N0CALL-1", observation, enabledAt + 2)
        assertEquals(-74.0, requireNotNull(dao.getParticipantPosition(contact.id)).longitude, 0.0)
        dao.recordAprsPosition("N0CALL-1", observation.copy(longitude = -73.0), enabledAt + 1)
        assertEquals(-74.0, requireNotNull(dao.getParticipantPosition(contact.id)).longitude, 0.0)

        dao.insertContact(contact.copy(id = "two", ehnHandle = "two", enabled = false))
        dao.recordAprsPosition("N0CALL-1", observation.copy(longitude = -72.0), enabledAt + 3)
        assertEquals(-74.0, requireNotNull(dao.getParticipantPosition(contact.id)).longitude, 0.0)
        dao.deleteContact(requireNotNull(dao.getContact("two")))
        for (blocked in listOf(
            enabled.copy(enabled = false),
            enabled.copy(gatewayEnabled = false),
            enabled.copy(verified = false),
            enabled.copy(reviewStatus = "PENDING_REVIEW"),
        )) {
            dao.updateContactWithPositionPolicy(blocked)
            dao.recordAprsPosition("N0CALL-1", observation.copy(longitude = -71.0), enabledAt + 5)
            assertEquals(-74.0, requireNotNull(dao.getParticipantPosition(contact.id)).longitude, 0.0)
        }
        dao.updateContactWithPositionPolicy(enabled.copy(positionEnabled = false))
        assertNull(dao.getParticipantPosition(contact.id))
        dao.recordAprsPosition("N0CALL-1", observation, enabledAt + 4)
        assertNull(dao.getParticipantPosition(contact.id))
        dao.updateContactWithPositionPolicy(enabled.copy(positionEnabled = true))
        val reenabled = requireNotNull(dao.getContact(contact.id))
        val reenabledAt = requireNotNull(reenabled.positionEnabledAt)
        dao.recordAprsPosition("N0CALL-1", observation, reenabledAt)
        assertNull(dao.getParticipantPosition(contact.id))
        dao.recordAprsPosition("N0CALL-1", observation, reenabledAt + 1)
        assertEquals(-74.0, requireNotNull(dao.getParticipantPosition(contact.id)).longitude, 0.0)
        dao.updateContactWithPositionPolicy(enabled.copy(positionEnabled = true, aprsAddress = "N0CALL-2"))
        val changed = requireNotNull(dao.getContact(contact.id))
        assertFalse(changed.positionEnabled)
        assertNull(changed.positionEnabledAt)
        assertNull(dao.getParticipantPosition(contact.id))
        assertTrue(changed.aprsAddress == "N0CALL-2")
    }

    @Test
    fun receivedKissPositionReachesOnlyConsentingContactWithoutTransmitting() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, GatewayDatabase::class.java)
            .build().also { database = it }
        val dao = db.gatewayDao()
        val contact = Contact(
            id = "one", displayName = "One", ehnHandle = "one", aprsAddress = "N0CALL-1",
            verified = true, createdAt = 0, updatedAt = 0,
        )
        dao.insertContact(contact)
        dao.updateContactWithPositionPolicy(contact.copy(positionEnabled = true))
        val transport = FakeTransport()
        val session = Kv4pAprsSession(context, transport, dao = dao) { }
        try {
            session.connect()
            delay(10)
            transport.listener.onBytesReceived(
                encodeKissDataFrame(
                    encodeAx25UiFrame("N0CALL-2", "APRS", emptyList(), "!4046.48N/07410.66W-Test"),
                ),
            )
            val frame = encodeKissDataFrame(
                encodeAx25UiFrame("N0CALL-1", "APRS", emptyList(), "!4046.48N/07410.66W-Test"),
            )
            transport.listener.onBytesReceived(frame)
            transport.listener.onBytesReceived(
                encodeKissDataFrame(
                    encodeAx25UiFrame("N0CALL-3", "APRS", emptyList(), ">Test status"),
                ),
            )
            val position = withTimeout(1_500) {
                var latest = dao.getParticipantPosition(contact.id)
                while (latest == null) {
                    delay(10)
                    latest = dao.getParticipantPosition(contact.id)
                }
                latest
            }
            assertEquals("N0CALL-1", position.endpoint)
            assertEquals("LIVE_RF", position.provenance)
            assertNull(position.acquiredAt)
            assertEquals(40.7746666667, position.latitude, 0.0000001)
            val traffic = withTimeout(1_500) {
                var events = dao.observeAprsTraffic(false).first()
                while (events.size < 3) {
                    delay(10)
                    events = dao.observeAprsTraffic(false).first()
                }
                events
            }
            assertEquals(3, traffic.size)
            assertEquals(2, dao.observeAprsTraffic(true).first().size)
            assertEquals(2, dao.aprsTrafficSince(true, 0).size)
            assertTrue(dao.observeTransportMessages("APRS").first().isEmpty())
            assertEquals(1, dao.observeContacts().first().size)
            assertEquals(0, transport.writes)
        } finally {
            session.close()
        }
    }

    private class FakeTransport : ByteStreamTransport {
        override val kind = ByteStreamTransportKind.USB_SERIAL
        lateinit var listener: ByteStreamListener
        var writes = 0

        override fun connect(listener: ByteStreamListener) {
            this.listener = listener
            listener.onConnectionStateChanged(ByteStreamConnectionState(phase = ByteStreamConnectionPhase.CONNECTED))
        }

        override fun write(bytes: ByteArray, onComplete: (Result<Unit>) -> Unit): Result<Unit> {
            writes++
            return Result.success(Unit)
        }

        override fun close() = Unit
    }
}
