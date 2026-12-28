package org.emergencyham.androidgateway.gateways.meshcore

import java.security.MessageDigest
import java.util.Base64

class MeshCoreExpectedGroupKey(
    val nodePublicKey: String,
    val channelIndex: Int,
    val channelName: String,
    keyBase64: String,
) {
    private val key = try {
        Base64.getDecoder().decode(keyBase64.trim())
    } catch (_: IllegalArgumentException) {
        throw IllegalArgumentException("The group channel key must be valid Base64.")
    }

    init {
        require(nodePublicKey.matches(Regex("[0-9a-f]{64}"))) { "Invalid MeshCore node identity." }
        require(channelIndex in 0..255) { "Invalid MeshCore channel index." }
        require(meshCoreGroupChannelEligible(channelName, key)) {
            "The group channel key must be a valid 16-byte private channel key."
        }
    }

    fun keyBase64(): String = Base64.getEncoder().encodeToString(key)

    internal fun fingerprint(): ByteArray = MessageDigest.getInstance("SHA-256").apply {
        update(channelName.toByteArray(Charsets.UTF_8))
        update(key)
    }.digest()

    fun encode(): String = listOf(nodePublicKey, channelIndex.toString(), channelName, keyBase64()).joinToString("|")

    companion object {
        fun decode(encoded: String): MeshCoreExpectedGroupKey {
            val parts = encoded.split('|')
            require(parts.size == 4) { "Invalid saved MeshCore group key." }
            val index = parts[1].toIntOrNull() ?: throw IllegalArgumentException("Invalid saved MeshCore group key.")
            return MeshCoreExpectedGroupKey(parts[0], index, parts[2], parts[3])
        }
    }
}
