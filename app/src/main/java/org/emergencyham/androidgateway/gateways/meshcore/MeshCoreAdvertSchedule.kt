package org.emergencyham.androidgateway.gateways.meshcore

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.emergencyham.androidgateway.settings.StationSettings
import org.emergencyham.androidgateway.settings.StationSettingsStore

internal fun meshCoreScheduledAdvertBlockReason(settings: StationSettings, state: MeshCoreState): String? =
    when {
        settings.activeGateway != "MESHCORE" || !settings.meshCoreScheduledAdvertEnabled ->
            "Scheduled position reporting is off."
        settings.meshCoreAdvertIntervalMinutes !in StationSettingsStore.SUPPORTED_INTERVALS ->
            "Scheduled position reporting has an invalid interval."
        state.phase != "VERIFIED" || state.verificationId.isBlank() ->
            "Scheduled position reporting is waiting for a verified node."
        state.advertLocationPolicy != 1 ->
            "Scheduled position reporting is paused: node advert location sharing was not reported on."
        else -> null
    }

internal suspend fun runMeshCoreAdvertSchedule(
    intervalMinutes: Int,
    wait: suspend (Long) -> Unit = { delay(it) },
    report: suspend () -> Unit,
) {
    require(intervalMinutes in StationSettingsStore.SUPPORTED_INTERVALS)
    while (currentCoroutineContext().isActive) {
        wait(intervalMinutes * 60_000L)
        report()
    }
}
