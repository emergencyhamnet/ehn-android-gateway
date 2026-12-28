package org.emergencyham.androidgateway.gateways.meshtastic

import android.content.Context

internal data class PendingMeshtasticRepair(val nodeNumber: Int, val rebootCount: Int)

internal interface MeshtasticRepairJournal {
    fun load(): Result<PendingMeshtasticRepair?>
    fun begin(repair: PendingMeshtasticRepair): Result<Unit>
    fun clear(): Result<Unit>
}

internal object UnavailableMeshtasticRepairJournal : MeshtasticRepairJournal {
    override fun load(): Result<PendingMeshtasticRepair?> = Result.success(null)
    override fun begin(repair: PendingMeshtasticRepair): Result<Unit> =
        Result.failure(IllegalStateException("Persistent repair tracking is unavailable."))
    override fun clear(): Result<Unit> =
        Result.failure(IllegalStateException("Persistent repair tracking is unavailable."))
}

internal class PreferencesMeshtasticRepairJournal(context: Context) : MeshtasticRepairJournal {
    private val preferences = context.applicationContext.getSharedPreferences("meshtastic_repair", Context.MODE_PRIVATE)

    override fun load(): Result<PendingMeshtasticRepair?> = runCatching {
        val stored = preferences.getString("pending", null) ?: return@runCatching null
        val fields = stored.split(":")
        require(fields.size == 2) { "Invalid pending repair record." }
        PendingMeshtasticRepair(fields[0].toInt(), fields[1].toInt())
    }

    override fun begin(repair: PendingMeshtasticRepair): Result<Unit> = runCatching {
        check(preferences.edit().putString("pending", "${repair.nodeNumber}:${repair.rebootCount}").commit()) {
            "Could not persist pending repair."
        }
    }

    override fun clear(): Result<Unit> = runCatching {
        check(preferences.edit().remove("pending").commit()) { "Could not clear pending repair." }
    }
}
