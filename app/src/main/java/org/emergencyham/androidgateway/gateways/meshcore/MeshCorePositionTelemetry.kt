package org.emergencyham.androidgateway.gateways.meshcore

internal sealed interface MeshCorePositionTelemetry {
    data class Position(val latitude: Double, val longitude: Double) : MeshCorePositionTelemetry
    data object NoPosition : MeshCorePositionTelemetry
    data object Invalid : MeshCorePositionTelemetry
}

internal fun parseMeshCorePositionTelemetry(data: ByteArray): MeshCorePositionTelemetry {
    var offset = 0
    var fields = 0
    var position: MeshCorePositionTelemetry.Position? = null
    while (offset < data.size) {
        val channel = data[offset].toInt() and 0xff
        if (channel == 0) {
            if ((offset until data.size).any { data[it] != 0.toByte() }) return MeshCorePositionTelemetry.Invalid
            break
        }
        if (offset + 2 > data.size) return MeshCorePositionTelemetry.Invalid
        val type = data[offset + 1].toInt() and 0xff
        val size = when (type) {
            0, 1, 102, 104, 120, 142 -> 1
            2, 3, 101, 103, 115, 116, 117, 121, 125, 128, 132 -> 2
            122, 135 -> 3
            100, 118, 130, 131, 133 -> 4
            113, 134 -> 6
            136 -> 9
            else -> return MeshCorePositionTelemetry.Invalid
        }
        offset += 2
        if (offset + size > data.size) return MeshCorePositionTelemetry.Invalid
        fields++
        if (type == 136) {
            if (position != null) return MeshCorePositionTelemetry.Invalid
            fun signed24(index: Int): Int {
                val value = ((data[index].toInt() and 0xff) shl 16) or
                    ((data[index + 1].toInt() and 0xff) shl 8) or (data[index + 2].toInt() and 0xff)
                return if (value and 0x800000 != 0) value - 0x1000000 else value
            }
            val latitude = signed24(offset) / 10_000.0
            val longitude = signed24(offset + 3) / 10_000.0
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return MeshCorePositionTelemetry.Invalid
            position = MeshCorePositionTelemetry.Position(latitude, longitude)
        }
        offset += size
    }
    return position ?: if (fields > 0) MeshCorePositionTelemetry.NoPosition else MeshCorePositionTelemetry.Invalid
}
