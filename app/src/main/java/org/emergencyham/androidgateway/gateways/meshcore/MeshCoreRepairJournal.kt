package org.emergencyham.androidgateway.gateways.meshcore

import android.content.Context

internal interface MeshCoreRepairJournal {
    fun load(): Result<String?>
    fun begin(nodePublicKey: String): Result<Unit>
    fun clear(): Result<Unit>
}

internal class PreferencesMeshCoreRepairJournal(context: Context) : MeshCoreRepairJournal {
    private val preferences = context.applicationContext.getSharedPreferences("meshcore_repair", Context.MODE_PRIVATE)

    override fun load(): Result<String?> = runCatching {
        preferences.getString("pending", null)?.also {
            require(it.matches(Regex("[0-9a-f]{64}"))) { "Invalid pending MeshCore repair." }
        }
    }

    override fun begin(nodePublicKey: String): Result<Unit> = runCatching {
        check(preferences.edit().putString("pending", nodePublicKey).commit()) {
            "Could not persist pending MeshCore repair."
        }
    }

    override fun clear(): Result<Unit> = runCatching {
        check(preferences.edit().remove("pending").commit()) { "Could not clear pending MeshCore repair." }
    }
}
