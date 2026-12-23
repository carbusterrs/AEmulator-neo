/* Neo 3D, 2026-12-23: per-device correction of a model's facing. GPL-3.0. */
package app.aemu.neo3d

import kotlin.math.round

/**
 * A hand-made correction of how one device's model faces the viewer, in
 * degrees. Imported GLB models do not all agree on which way is "front"
 * (some stand sideways, some upside down), so the user can rotate the model
 * in "Fix model facing" and keep the result.
 *
 * Corrections are stored per device *and* per model: fixing an imported
 * model on one device must not turn the same model on another device, and
 * switching a device to a different model must not inherit the old model's
 * correction (coming back to the model restores its own correction).
 * Pure logic, no Android types, so it is unit-testable.
 */
data class Neo3dFacing(val yawDeg: Float = 0f, val pitchDeg: Float = 0f) {

    /** Yaw wrapped to (-180, 180], pitch clamped so the phone cannot somersault. */
    fun normalized(): Neo3dFacing {
        var yaw = yawDeg % 360f
        if (yaw > 180f) yaw -= 360f
        if (yaw <= -180f) yaw += 360f
        return Neo3dFacing(
            yawDeg = round(yaw * 10f) / 10f,
            pitchDeg = round(pitchDeg.coerceIn(-90f, 90f) * 10f) / 10f,
        )
    }

    val isIdentity: Boolean get() = normalized().let { it.yawDeg == 0f && it.pitchDeg == 0f }
}

object Neo3dFacings {

    /** Storage key: one correction per (device, model) pair. */
    fun key(deviceId: String, modelId: String): String = "$deviceId|$modelId"

    fun of(map: Map<String, Neo3dFacing>, deviceId: String, modelId: String?): Neo3dFacing =
        modelId?.let { map[key(deviceId, it)] } ?: Neo3dFacing()

    /**
     * Returns [map] with the correction for this device+model set; an identity
     * correction removes the entry instead of storing zeroes. Other devices
     * and other models are never touched.
     */
    fun with(
        map: Map<String, Neo3dFacing>,
        deviceId: String,
        modelId: String,
        facing: Neo3dFacing,
    ): Map<String, Neo3dFacing> {
        val next = map.toMutableMap()
        val n = facing.normalized()
        if (n.isIdentity) next.remove(key(deviceId, modelId))
        else next[key(deviceId, modelId)] = n
        return next
    }

    /** Drops corrections for a model that left the library. */
    fun withoutModel(map: Map<String, Neo3dFacing>, modelId: String): Map<String, Neo3dFacing> =
        map.filterKeys { !it.endsWith("|$modelId") }

    fun encode(map: Map<String, Neo3dFacing>): String =
        Json.stringify(map.toSortedMap().mapValues { entry ->
            val n = entry.value.normalized()
            listOf(n.yawDeg.toDouble(), n.pitchDeg.toDouble())
        })

    fun decode(text: String): Map<String, Neo3dFacing> = runCatching {
        Json.parse(text).asObj().entries.mapNotNull { entry ->
            val pair = (entry.value as? List<*>) ?: return@mapNotNull null
            val yaw = (pair.getOrNull(0) as? Number)?.toFloat() ?: return@mapNotNull null
            val pitch = (pair.getOrNull(1) as? Number)?.toFloat() ?: return@mapNotNull null
            entry.key to Neo3dFacing(yaw, pitch).normalized()
        }.toMap()
    }.getOrDefault(emptyMap())
}
