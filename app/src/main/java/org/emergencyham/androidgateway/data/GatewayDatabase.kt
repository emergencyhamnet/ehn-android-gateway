package org.emergencyham.androidgateway.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Contact::class,
        ParticipantPosition::class,
        MovementRule::class,
        ProximityRule::class,
        ProximityAction::class,
        ProximityDelivery::class,
        MeshCorePositionRequest::class,
        Group::class,
        GroupMember::class,
        GroupDelivery::class,
        ReplyContext::class,
        Conversation::class,
        Message::class,
        PendingMeshCoreInbox::class,
        DeliveryAttempt::class,
        ReceivedPacket::class,
        SmsMeshRelayReceipt::class,
    ],
    version = 29,
    exportSchema = true,
)
abstract class GatewayDatabase : RoomDatabase() {
    abstract fun gatewayDao(): GatewayDao

    companion object {
        @Volatile
        private var instance: GatewayDatabase? = null

        fun get(context: Context): GatewayDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    GatewayDatabase::class.java,
                    "ehn-android-gateway.db",
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15,
                        MIGRATION_15_16,
                        MIGRATION_16_17,
                        MIGRATION_17_18,
                        MIGRATION_18_19,
                        MIGRATION_19_20,
                        MIGRATION_20_21,
                        MIGRATION_21_22,
                        MIGRATION_22_23,
                        MIGRATION_23_24,
                        MIGRATION_24_25,
                        MIGRATION_25_26,
                        MIGRATION_26_27,
                        MIGRATION_27_28,
                        MIGRATION_28_29,
                    )
                    .build()
                    .also { instance = it }
            }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE contacts ADD COLUMN ehnHandle TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "UPDATE contacts SET ehnHandle = lower(replace(trim(displayName), ' ', '_')) " +
                        "WHERE ehnHandle = ''"
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE contacts ADD COLUMN preferredRoute TEXT NOT NULL DEFAULT 'ACTIVE_GATEWAY'"
                )
                db.execSQL("ALTER TABLE contacts ADD COLUMN smsEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE contacts ADD COLUMN gatewayEnabled INTEGER NOT NULL DEFAULT 1")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS groups (
                        id TEXT NOT NULL PRIMARY KEY,
                        groupKey TEXT NOT NULL,
                        displayName TEXT NOT NULL,
                        isDefault INTEGER NOT NULL,
                        enabled INTEGER NOT NULL DEFAULT 1,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_groups_groupKey ON groups(groupKey)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS group_members (
                        groupId TEXT NOT NULL,
                        contactId TEXT NOT NULL,
                        PRIMARY KEY(groupId, contactId),
                        FOREIGN KEY(groupId) REFERENCES groups(id) ON DELETE CASCADE,
                        FOREIGN KEY(contactId) REFERENCES contacts(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_group_members_contactId ON group_members(contactId)"
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE messages ADD COLUMN conversationScope TEXT NOT NULL DEFAULT 'DIRECT'"
                )
                db.execSQL("ALTER TABLE messages ADD COLUMN groupKey TEXT")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE messages ADD COLUMN isEhnTraffic INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "UPDATE messages SET isEhnTraffic = 1 " +
                        "WHERE direction = 'OUTBOUND' AND body <> ''"
                )
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE contacts ADD COLUMN rcsName TEXT")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE contacts ADD COLUMN reviewStatus TEXT NOT NULL DEFAULT 'APPROVED'"
                )
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS group_deliveries (
                        id TEXT NOT NULL PRIMARY KEY,
                        groupKey TEXT NOT NULL,
                        body TEXT NOT NULL,
                        recipientCount INTEGER NOT NULL,
                        completedCount INTEGER NOT NULL DEFAULT 0,
                        successfulCount INTEGER NOT NULL DEFAULT 0,
                        failedCount INTEGER NOT NULL DEFAULT 0,
                        uncertainCount INTEGER NOT NULL DEFAULT 0,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_group_deliveries_groupKey " +
                        "ON group_deliveries(groupKey)"
                )
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_contacts_ehnHandle ON contacts(ehnHandle)")
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN groupDeliveryId TEXT")
            }
        }

        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reply_contexts (
                        aprsAddress TEXT NOT NULL PRIMARY KEY,
                        contactId TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        expiresAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE contacts ADD COLUMN meshtasticNodeId TEXT")
            }
        }

        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE contacts ADD COLUMN meshCorePublicKey TEXT")
            }
        }

        private val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS pending_meshcore_inbox (" +
                        "logMessageId TEXT NOT NULL PRIMARY KEY, localNodeKey TEXT NOT NULL, " +
                        "senderPrefix TEXT NOT NULL, text TEXT NOT NULL, " +
                        "FOREIGN KEY(logMessageId) REFERENCES messages(id) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
            }
        }

        private val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE pending_meshcore_inbox ADD COLUMN senderTimestamp INTEGER")
            }
        }

        internal val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE contacts ADD COLUMN positionEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE contacts ADD COLUMN positionEnabledAt INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS participant_positions (" +
                        "contactId TEXT NOT NULL PRIMARY KEY, transport TEXT NOT NULL, " +
                        "endpoint TEXT NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL, " +
                        "receivedAt INTEGER NOT NULL, acquiredAt INTEGER, provenance TEXT NOT NULL, " +
                        "reportedTimestamp TEXT, FOREIGN KEY(contactId) REFERENCES contacts(id) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
            }
        }

        internal val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE participant_positions ADD COLUMN precisionBits INTEGER")
            }
        }

        internal val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE contacts ADD COLUMN meshCoreRequestsEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE contacts ADD COLUMN meshCoreRequestsEnabledAt INTEGER")
                db.execSQL("ALTER TABLE contacts ADD COLUMN meshCoreRequestStatus TEXT")
                db.execSQL("ALTER TABLE participant_positions ADD COLUMN lastMeshCoreAdvertTimestamp INTEGER")
                db.execSQL(
                    "UPDATE participant_positions SET lastMeshCoreAdvertTimestamp = CAST(reportedTimestamp AS INTEGER) " +
                        "WHERE transport = 'MESHCORE' AND provenance = 'SIGNED_ADVERTISEMENT' AND reportedTimestamp IS NOT NULL",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS meshcore_position_requests (" +
                        "id TEXT NOT NULL PRIMARY KEY, contactId TEXT NOT NULL, endpoint TEXT NOT NULL, " +
                        "permissionAt INTEGER NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, state TEXT NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_meshcore_position_requests_createdAt ON meshcore_position_requests(createdAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_meshcore_position_requests_endpoint ON meshcore_position_requests(endpoint)")
            }
        }

        internal val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS movement_rules (" +
                        "contactId TEXT NOT NULL PRIMARY KEY, enabled INTEGER NOT NULL, thresholdMeters INTEGER NOT NULL, " +
                        "allowUnknownFixTime INTEGER NOT NULL, allowUnknownPrecision INTEGER NOT NULL, configuredAt INTEGER NOT NULL, " +
                        "baselineLatitude REAL, baselineLongitude REAL, baselinePrecisionBits INTEGER, lastObservationAt INTEGER, " +
                        "lastFixAt INTEGER, lastAlertAt INTEGER, lastAlertDistanceMeters INTEGER, " +
                        "FOREIGN KEY(contactId) REFERENCES contacts(id) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
            }
        }

        internal val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS proximity_rules (" +
                        "id TEXT NOT NULL PRIMARY KEY, contactId TEXT, name TEXT NOT NULL, " +
                        "latitude REAL NOT NULL, longitude REAL NOT NULL, radiusMeters INTEGER NOT NULL, maxAgeSeconds INTEGER NOT NULL, " +
                        "entryMessage TEXT NOT NULL, exitMessage TEXT NOT NULL, enabled INTEGER NOT NULL, allowUnknownFixTime INTEGER NOT NULL, " +
                        "configuredAt INTEGER NOT NULL, inside INTEGER, lastObservationAt INTEGER, lastFixAt INTEGER, " +
                        "lastEventAt INTEGER, lastEvent TEXT, lastEventMessage TEXT, " +
                        "FOREIGN KEY(contactId) REFERENCES contacts(id) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_proximity_rules_contactId ON proximity_rules(contactId)")
            }
        }

        internal val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE proximity_rules ADD COLUMN referenceType TEXT NOT NULL DEFAULT 'FIXED'")
                db.execSQL("ALTER TABLE proximity_rules ADD COLUMN lastReferenceReceivedAt INTEGER")
                db.execSQL("ALTER TABLE proximity_rules ADD COLUMN lastReferenceFixAt INTEGER")
            }
        }

        internal val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE proximity_rules ADD COLUMN entryAutoEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE proximity_rules ADD COLUMN exitAutoEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS proximity_actions (" +
                        "id TEXT NOT NULL PRIMARY KEY, ruleId TEXT NOT NULL, ruleConfiguredAt INTEGER NOT NULL, " +
                        "event TEXT NOT NULL, message TEXT NOT NULL, eventAt INTEGER NOT NULL, expiresAt INTEGER NOT NULL, " +
                        "state TEXT NOT NULL, updatedAt INTEGER NOT NULL, detail TEXT)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_proximity_actions_ruleId ON proximity_actions(ruleId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_proximity_actions_state_expiresAt ON proximity_actions(state, expiresAt)")
            }
        }

        internal val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS proximity_deliveries (" +
                        "actionId TEXT NOT NULL, targetKey TEXT NOT NULL, gateway TEXT NOT NULL, " +
                        "transport TEXT NOT NULL, address TEXT NOT NULL, contactId TEXT, groupKey TEXT, " +
                        "channelIndex INTEGER, state TEXT NOT NULL, updatedAt INTEGER NOT NULL, detail TEXT, " +
                        "senderHandle TEXT NOT NULL, groupName TEXT, " +
                        "PRIMARY KEY(actionId, targetKey), FOREIGN KEY(actionId) REFERENCES proximity_actions(id) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_proximity_deliveries_actionId ON proximity_deliveries(actionId)")
            }
        }

        internal val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE proximity_deliveries ADD COLUMN transportMessageId TEXT")
            }
        }

        internal val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE proximity_rules ADD COLUMN minReportingIntervalSeconds INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE movement_rules ADD COLUMN message TEXT NOT NULL DEFAULT ''")
            }
        }

        internal val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE contacts ADD COLUMN meshCorePollingEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE contacts ADD COLUMN meshCorePollingIntervalMinutes INTEGER NOT NULL DEFAULT 10")
            }
        }

        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS sms_mesh_relay_receipts (" +
                        "id TEXT NOT NULL PRIMARY KEY, contactId TEXT NOT NULL, " +
                        "bodyHash TEXT NOT NULL, receivedAt INTEGER NOT NULL, eventKey TEXT NOT NULL)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_sms_mesh_relay_receipts_contactId_bodyHash_receivedAt " +
                        "ON sms_mesh_relay_receipts(contactId, bodyHash, receivedAt)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_sms_mesh_relay_receipts_eventKey " +
                        "ON sms_mesh_relay_receipts(eventKey)",
                )
            }
        }
    }
}

