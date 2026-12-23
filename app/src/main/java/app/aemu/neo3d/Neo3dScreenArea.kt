/* Neo 3D, 2026-12-23: hand-set screen area for models without a screen surface. GPL-3.0. */
package app.aemu.neo3d

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.tan

/**
 * Where the firmware screen sits on one device's model, marked by hand in
 * "Ustaw obszar ekranu" for GLB models that have no screen/display surface
 * of their own (or a badly placed one).
 *
 * The four corners (top-left, top-right, bottom-right, bottom-left) are x/y
 * points in "facing space": model units after the device's facing correction
 * has been applied, centred on the origin, largest dimension 2.3 (see
 * [GlbParser.TARGET_SIZE]). The renderer draws a textured quad through them
 * just in front of the model's front face. Storing facing-space points means
 * the area stays glued to the phone face the user marked, whatever the
 * carousel or the AR desk does with the whole model afterwards.
 *
 * Stored per device *and* per model, like facing corrections. Pure logic,
 * no Android types, so it is unit-testable.
 */
data class Neo3dScreenArea(val corners: FloatArray) {

    init { require(corners.size == 8) { "screen area needs 4 corners" } }

    fun corner(i: Int): Pair<Float, Float> = corners[i * 2] to corners[i * 2 + 1]

    fun withCorner(i: Int, x: Float, y: Float): Neo3dScreenArea {
        val next = corners.copyOf()
        next[i * 2] = x.coerceIn(-LIMIT, LIMIT)
        next[i * 2 + 1] = y.coerceIn(-LIMIT, LIMIT)
        return Neo3dScreenArea(next)
    }

    fun rounded(): Neo3dScreenArea =
        Neo3dScreenArea(FloatArray(8) { round(corners[it] * 1000f) / 1000f })

    override fun equals(other: Any?): Boolean =
        other is Neo3dScreenArea && corners.contentEquals(other.corners)

    override fun hashCode(): Int = corners.contentHashCode()

    companion object {
        /** Corners cannot wander further than this from the model centre. */
        const val LIMIT = 1.6f

        /** A centred rectangle, the editor's starting point for a bare model. */
        fun rectangle(halfWidth: Float, halfHeight: Float): Neo3dScreenArea = Neo3dScreenArea(
            floatArrayOf(
                -halfWidth, halfHeight,
                halfWidth, halfHeight,
                halfWidth, -halfHeight,
                -halfWidth, -halfHeight,
            )
        )
    }
}

object Neo3dScreenAreas {

    fun key(deviceId: String, modelId: String): String = "$deviceId|$modelId"

    fun of(map: Map<String, Neo3dScreenArea>, deviceId: String, modelId: String?): Neo3dScreenArea? =
        modelId?.let { map[key(deviceId, it)] }

    /** Sets (or, with null, removes) the area for this device+model only. */
    fun with(
        map: Map<String, Neo3dScreenArea>,
        deviceId: String,
        modelId: String,
        area: Neo3dScreenArea?,
    ): Map<String, Neo3dScreenArea> {
        val next = map.toMutableMap()
        if (area == null) next.remove(key(deviceId, modelId))
        else next[key(deviceId, modelId)] = area.rounded()
        return next
    }

    /** Drops areas for a model that left the library. */
    fun withoutModel(map: Map<String, Neo3dScreenArea>, modelId: String): Map<String, Neo3dScreenArea> =
        map.filterKeys { !it.endsWith("|$modelId") }

    fun encode(map: Map<String, Neo3dScreenArea>): String =
        Json.stringify(map.toSortedMap().mapValues { entry ->
            entry.value.rounded().corners.map { it.toDouble() }
        })

    fun decode(text: String): Map<String, Neo3dScreenArea> = runCatching {
        Json.parse(text).asObj().entries.mapNotNull { entry ->
            val list = (entry.value as? List<*>) ?: return@mapNotNull null
            if (list.size != 8) return@mapNotNull null
            val corners = FloatArray(8)
            for (i in 0 until 8) {
                corners[i] = (list[i] as? Number)?.toFloat() ?: return@mapNotNull null
                if (!corners[i].isFinite()) return@mapNotNull null
            }
            entry.key to Neo3dScreenArea(corners)
        }.toMap()
    }.getOrDefault(emptyMap())
}

/** Axis-aligned bounds of a parsed model (or of its screen primitives only). */
class Neo3dBounds(val min: FloatArray, val max: FloatArray) {
    val width: Float get() = max[0] - min[0]
    val height: Float get() = max[1] - min[1]
    val depth: Float get() = max[2] - min[2]
}

fun neo3dBounds(model: GlbModel, screenOnly: Boolean = false): Neo3dBounds? {
    val min = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
    val max = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
    var any = false
    for (p in model.primitives) {
        if (screenOnly && !p.isScreen) continue
        any = true
        var i = 0
        while (i < p.positions.size) {
            for (axis in 0..2) {
                val v = p.positions[i + axis]
                if (v < min[axis]) min[axis] = v
                if (v > max[axis]) max[axis] = v
            }
            i += 3
        }
    }
    return if (any) Neo3dBounds(min, max) else null
}

fun GlbModel.hasScreenSurface(): Boolean = primitives.any { it.isScreen }

/**
 * The editor's starting area for a model: its own screen surface if it has
 * one (so the user refines instead of starting blind), else a centred
 * rectangle covering most of the front face. Bounds are rotated by the
 * facing correction, because the area lives in facing space.
 */
fun neo3dDefaultScreenArea(model: GlbModel, facing: Neo3dFacing): Neo3dScreenArea {
    val screen = neo3dBounds(model, screenOnly = true)
    val whole = neo3dBounds(model)
    val b = screen ?: whole ?: return Neo3dScreenArea.rectangle(0.42f, 0.85f)
    val corners = facingSpaceCorners(b, facing)
    val xs = corners.map { it.first }
    val ys = corners.map { it.second }
    var x0 = xs.min(); var x1 = xs.max(); var y0 = ys.min(); var y1 = ys.max()
    if (screen == null && whole != null) {
        // a bare front face: leave a bezel around the marked rectangle
        val mx = (x1 - x0) * 0.09f
        val my = (y1 - y0) * 0.07f
        x0 += mx; x1 -= mx; y0 += my; y1 -= my
    }
    if (x1 - x0 < 0.05f || y1 - y0 < 0.05f) return Neo3dScreenArea.rectangle(0.42f, 0.85f)
    return Neo3dScreenArea(floatArrayOf(x0, y1, x1, y1, x1, y0, x0, y0))
}

/** The 8 bounding-box corners rotated by the facing correction (yaw then pitch, as rendered). */
fun facingSpaceCorners(b: Neo3dBounds, facing: Neo3dFacing): List<Pair<Float, Float>> =
    facingSpaceBox(b, facing).map { it[0] to it[1] }

/** Bounding-box corners in facing space, xyz each. */
fun facingSpaceBox(b: Neo3dBounds, facing: Neo3dFacing): List<FloatArray> {
    val yaw = Math.toRadians(facing.yawDeg.toDouble())
    val pitch = Math.toRadians(facing.pitchDeg.toDouble())
    val cy = cos(yaw).toFloat(); val sy = sin(yaw).toFloat()
    val cx = cos(pitch).toFloat(); val sx = sin(pitch).toFloat()
    val out = ArrayList<FloatArray>(8)
    for (x in floatArrayOf(b.min[0], b.max[0]))
        for (y in floatArrayOf(b.min[1], b.max[1]))
            for (z in floatArrayOf(b.min[2], b.max[2])) {
                // renderer order: pitch about X applied after yaw about Y
                val x1 = x * cy + z * sy
                val z1 = -x * sy + z * cy
                val y2 = y * cx - z1 * sx
                val z2 = y * sx + z1 * cx
                out.add(floatArrayOf(x1, y2, z2))
            }
    return out
}

/** Z of the model's front face in facing space; the screen quad sits just ahead of it. */
fun neo3dFrontZ(model: GlbModel, facing: Neo3dFacing): Float {
    val b = neo3dBounds(model) ?: return 0.1f
    return facingSpaceBox(b, facing).maxOf { it[2] }
}

/** Height of the model in facing space (for sizing it on the AR desk). */
fun neo3dFacingHeight(model: GlbModel, facing: Neo3dFacing): Float {
    val b = neo3dBounds(model) ?: return GlbParser.TARGET_SIZE
    val ys = facingSpaceBox(b, facing).map { it[1] }
    return (ys.max() - ys.min()).coerceAtLeast(0.1f)
}

/**
 * Editor stage geometry. The stage camera is the renderer's: 34° vertical
 * field of view, eye 4.6 units from the origin. A point at depth [z] projects
 * larger by 4.6/(4.6-z); these convert between stage fractions (0..1, origin
 * top-left) and facing-space x/y on the screen plane.
 */
object Neo3dStage {
    const val EYE = 4.6f
    private val visibleHeight = (2.0 * tan(Math.toRadians(17.0)) * EYE).toFloat()

    fun toFacing(u: Float, v: Float, aspect: Float, z: Float): Pair<Float, Float> {
        val f = EYE / (EYE - z).coerceAtLeast(0.5f)
        val w = visibleHeight * aspect
        return ((u - 0.5f) * w / f) to ((0.5f - v) * visibleHeight / f)
    }

    fun toStage(x: Float, y: Float, aspect: Float, z: Float): Pair<Float, Float> {
        val f = EYE / (EYE - z).coerceAtLeast(0.5f)
        val w = visibleHeight * aspect
        return (0.5f + x * f / w) to (0.5f - y * f / visibleHeight)
    }
}

/**
 * Where a tap inside a projected quad falls, as (u, v) in 0..1 across the
 * quad (two triangles), or null outside. Used to pass AR taps on the model
 * screen through to the guest. [quad] is 4 screen points, TL TR BR BL.
 */
fun neo3dQuadUv(quad: List<Pair<Float, Float>>, px: Float, py: Float): Pair<Float, Float>? {
    fun bary(a: Pair<Float, Float>, b: Pair<Float, Float>, c: Pair<Float, Float>): Triple<Float, Float, Float>? {
        val d = (b.second - c.second) * (a.first - c.first) + (c.first - b.first) * (a.second - c.second)
        if (abs(d) < 1e-6f) return null
        val w0 = ((b.second - c.second) * (px - c.first) + (c.first - b.first) * (py - c.second)) / d
        val w1 = ((c.second - a.second) * (px - c.first) + (a.first - c.first) * (py - c.second)) / d
        val w2 = 1f - w0 - w1
        return if (w0 >= -0.001f && w1 >= -0.001f && w2 >= -0.001f) Triple(w0, w1, w2) else null
    }
    // triangle TL,TR,BR with uv (0,0),(1,0),(1,1)
    bary(quad[0], quad[1], quad[2])?.let { (w0, w1, w2) ->
        return (w1 + w2) to w2
    }
    // triangle TL,BR,BL with uv (0,0),(1,1),(0,1)
    bary(quad[0], quad[2], quad[3])?.let { (w0, w1, w2) ->
        return w1 to (w1 + w2)
    }
    return null
}
