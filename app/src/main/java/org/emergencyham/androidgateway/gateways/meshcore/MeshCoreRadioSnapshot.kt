package org.emergencyham.androidgateway.gateways.meshcore

data class MeshCoreRadioSnapshot(
    val frequencyKhz: Long,
    val bandwidthHz: Long,
    val spreadingFactor: Int,
    val codingRate: Int,
    val transmitPowerDbm: Int,
    val maximumPowerDbm: Int,
    val advertLocationPolicy: Int,
    val telemetryBase: Int,
    val telemetryLocation: Int,
    val telemetryEnvironment: Int,
    val clientRepeat: Boolean? = null,
    val manualContactAdd: Int = 0,
)

internal fun meshCoreRadioSnapshot(frame: ByteArray): MeshCoreRadioSnapshot? {
    if (frame.size < 58 || frame[0].toInt() != 5) return null
    fun unsigned(index: Int) = frame[index].toInt() and 0xff
    fun uint32(index: Int): Long =
        (0..3).fold(0L) { value, offset -> value or (unsigned(index + offset).toLong() shl (8 * offset)) }
    val frequency = uint32(48)
    val bandwidth = uint32(52)
    val spreading = unsigned(56)
    val coding = unsigned(57)
    if (frequency !in 150_000L..2_500_000L || bandwidth !in 7_000L..500_000L ||
        spreading !in 5..12 || coding !in 5..8
    ) return null
    val telemetry = unsigned(46)
    return MeshCoreRadioSnapshot(
        frequency, bandwidth, spreading, coding, frame[2].toInt(), frame[3].toInt(),
        unsigned(45), telemetry and 3, (telemetry shr 2) and 3, (telemetry shr 4) and 3,
        manualContactAdd = unsigned(47),
    )
}
