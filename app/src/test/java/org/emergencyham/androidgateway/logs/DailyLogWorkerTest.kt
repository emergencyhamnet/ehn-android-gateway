package org.emergencyham.androidgateway.logs

import org.emergencyham.androidgateway.settings.StationSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class DailyLogWorkerTest {
    @Test
    fun gatewaySnapshotsIncludeAllGatewayLogsRegardlessOfActiveMode() {
        for (gateway in listOf("APRS", "MESHTASTIC", "MESHCORE")) {
            val settings = StationSettings(activeGateway = gateway, dailyLogExportEnabled = true)
            assertEquals(
                listOf("APRS", "SMS", "MESHTASTIC", "MESHCORE"),
                dailySnapshotTransports(settings),
            )
        }
    }

    @Test
    fun smsAndGatewaySnapshotsAreIndependentAndMasterSwitchStopsBoth() {
        val settings = StationSettings(dailyLogExportEnabled = true)
        assertEquals(listOf("SMS"), dailySnapshotTransports(settings.copy(gatewayLogEnabled = false)))
        assertEquals(
            listOf("APRS", "MESHTASTIC", "MESHCORE"),
            dailySnapshotTransports(settings.copy(smsLogEnabled = false)),
        )
        assertEquals(emptyList<String>(), dailySnapshotTransports(settings.copy(dailyLogExportEnabled = false)))
        assertEquals(
            emptyList<String>(),
            dailySnapshotTransports(settings.copy(gatewayLogEnabled = false, smsLogEnabled = false)),
        )
    }
}
