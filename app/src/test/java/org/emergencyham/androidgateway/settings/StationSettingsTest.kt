package org.emergencyham.androidgateway.settings

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import org.emergencyham.androidgateway.messaging.formatManualEhnMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class StationSettingsTest {
    private val activeGateway = stringPreferencesKey("active_gateway")
    private val legacyHandle = stringPreferencesKey("gateway_ehn_handle")

    @Test
    fun gatewaySnapshotPreferencePreservesTheOldAprsSetting() {
        val oldAprsPreference = booleanPreferencesKey("aprs_log_enabled")
        val preferences = mutablePreferencesOf(oldAprsPreference to false)
        assertFalse(StationSettingsStore.readGatewayLogEnabled(preferences))
        StationSettingsStore.saveGatewayLogEnabled(preferences, true)
        assertTrue(StationSettingsStore.readGatewayLogEnabled(preferences))
        assertEquals(true, preferences[oldAprsPreference])
        assertTrue(StationSettingsStore.readGatewayLogEnabled(mutablePreferencesOf()))
    }

    @Test
    fun genericAndKv4pTransmitPreferencesAreIndependentAndRemembered() {
        val mode = stringPreferencesKey("aprs_device_mode")
        val preferences = mutablePreferencesOf()
        StationSettingsStore.saveAprsTransmitEnabled(preferences, true)
        preferences[mode] = "GENERIC_KISS"
        assertFalse(StationSettingsStore.readAprsTransmitEnabled(preferences))
        StationSettingsStore.saveAprsTransmitEnabled(preferences, true)
        preferences[mode] = "KV4P"
        StationSettingsStore.saveAprsTransmitEnabled(preferences, false)
        preferences[mode] = "GENERIC_KISS"
        assertTrue(StationSettingsStore.readAprsTransmitEnabled(preferences))
        preferences[mode] = "KV4P"
        assertFalse(StationSettingsStore.readAprsTransmitEnabled(preferences))
    }

    @Test
    fun genericSerialSettingsRejectInvalidValuesBeforeReconfiguration() {
        StationSettingsStore.validateAprsDevice("GENERIC_KISS", 9600, 0, 8, 1, 0)
        assertThrows(IllegalArgumentException::class.java) {
            StationSettingsStore.validateAprsDevice("GENERIC_KISS", 0, 0, 8, 1, 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            StationSettingsStore.validateAprsDevice("GENERIC_KISS", 9600, 0, 8, 1, 3)
        }
    }

    @Test
    fun switchingGatewaysPreservesTheLegacyHandleOnlyForItsOriginalGateway() {
        val preferences = mutablePreferencesOf(activeGateway to "MESHTASTIC", legacyHandle to "burner")
        assertEquals(
            mapOf("MESHTASTIC" to "burner", "MESHCORE" to ""),
            StationSettingsStore.readGatewayEhnHandles(preferences),
        )
        StationSettingsStore.saveGatewayEhnHandle(preferences, "MESHCORE", "core")
        preferences[activeGateway] = "MESHCORE"
        assertNull(preferences[legacyHandle])
        assertEquals(
            mapOf("MESHTASTIC" to "burner", "MESHCORE" to "core"),
            StationSettingsStore.readGatewayEhnHandles(preferences),
        )
        StationSettingsStore.saveGatewayEhnHandle(preferences, "MESHTASTIC", "lilygo")
        preferences[activeGateway] = "MESHTASTIC"
        assertEquals(
            mapOf("MESHTASTIC" to "lilygo", "MESHCORE" to "core"),
            StationSettingsStore.readGatewayEhnHandles(preferences),
        )
    }

    @Test
    fun aprsUsesTheStationCallsignWithoutOverwritingMeshHandles() {
        val preferences = mutablePreferencesOf(activeGateway to "MESHTASTIC", legacyHandle to "burner")
        StationSettingsStore.saveGatewayEhnHandle(preferences, "APRS", "")
        preferences[activeGateway] = "APRS"
        val settings = StationSettings(
            stationAddress = "N0CALL-5",
            gatewayEhnHandles = StationSettingsStore.readGatewayEhnHandles(preferences),
        )
        assertEquals("@N0CALL-5: hello", formatManualEhnMessage(settings.gatewayEhnHandle, "hello").getOrThrow())
        assertEquals("burner", settings.copy(activeGateway = "MESHTASTIC").gatewayEhnHandle)
        assertEquals("", settings.copy(activeGateway = "MESHCORE").gatewayEhnHandle)
    }

    @Test
    fun clearingOneMeshHandleDoesNotRestoreTheLegacyValueOrClearTheOther() {
        val preferences = mutablePreferencesOf(activeGateway to "MESHCORE", legacyHandle to "old-core")
        StationSettingsStore.saveGatewayEhnHandle(preferences, "MESHTASTIC", "mesh")
        StationSettingsStore.saveGatewayEhnHandle(preferences, "MESHCORE", "")
        assertEquals(
            mapOf("MESHTASTIC" to "mesh", "MESHCORE" to ""),
            StationSettingsStore.readGatewayEhnHandles(preferences),
        )
    }
}
