/* Neo 3D, 2026-12-22: binary glTF (.glb) loader. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.neo3d

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * One drawable piece of a [GlbModel]: baked world-space vertices (node transforms
 * already applied, model centred and scaled to a known height) plus its material.
 * [textureBytes] is an embedded PNG/JPEG from the GLB, or null. A primitive whose
 * material is named "screen" (any case) is the phone's display: the renderer puts
 * the firmware's last screen there instead of the model's own texture.
 */
class GlbPrimitive(
    val positions: FloatArray,
    val normals: FloatArray,
    val uvs: FloatArray?,
    val indices: IntArray,
    val color: FloatArray,          // RGBA base colour factor
    val textureBytes: ByteArray?,
    val wrapS: Int,                 // glTF wrap modes: 10497 repeat, 33071 clamp, 33648 mirror
    val wrapT: Int,
    val emissive: FloatArray,       // RGB
    val metallic: Float,
    val roughness: Float,
    val doubleSided: Boolean,
    val alphaBlend: Boolean,
    val alphaCutoff: Float,         // >0 for alphaMode MASK
    val unlit: Boolean,
    val isScreen: Boolean,
    val materialName: String,
)

class GlbModel(
    val primitives: List<GlbPrimitive>,
    /** Model size in its own units, before normalisation (width, height, depth). */
    val size: FloatArray,
    val triangleCount: Int,
)

/**
 * Loader for binary glTF 2.0 (.glb) — the format Neo 3D models use, built-in and
 * imported alike. It reads the scene graph (node TRS/matrix, children), meshes with
 * POSITION/NORMAL/TEXCOORD_0 and indices, PBR base colour + embedded textures,
 * emissive, alpha modes and double-sided materials.
 *
 * Deliberate limits (documented in docs/neo-3d.md): no skinning, morph targets or
 * animations (a phone model is rigid), no external .gltf resources (GLB is
 * self-contained), vertex colours are ignored, and only the first UV set is used.
 * The model is centred on the origin and scaled so its largest dimension is
 * [TARGET_SIZE], whatever proportions the author used.
 */
object GlbParser {
    const val TARGET_SIZE = 2.3f
    private const val MAGIC = 0x46546C67 // "glTF"
    private const val CHUNK_JSON = 0x4E4F534A
    private const val CHUNK_BIN = 0x004E4942

    fun isGlb(bytes: ByteArray): Boolean =
        bytes.size >= 12 && ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(0) == MAGIC

    fun parse(bytes: ByteArray): GlbModel {
        require(isGlb(bytes)) { "Not a binary glTF (.glb) file" }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val version = buf.getInt(4)
        require(version == 2) { "Unsupported glTF version $version (need 2)" }
        var json: String? = null
        var bin: ByteArray? = null
        var off = 12
        while (off + 8 <= bytes.size) {
            val len = buf.getInt(off)
            val type = buf.getInt(off + 4)
            require(len >= 0 && off + 8 + len <= bytes.size) { "Truncated GLB chunk" }
            when (type) {
                CHUNK_JSON -> json = String(bytes, off + 8, len, Charsets.UTF_8)
                CHUNK_BIN -> bin = bytes.copyOfRange(off + 8, off + 8 + len)
            }
            off += 8 + len
        }
        val root = Json.parse(json ?: throw IllegalArgumentException("GLB has no JSON chunk")).asObj()
        val binary = bin ?: ByteArray(0)
        return Loader(root, binary).load()
    }

    private class Loader(private val root: Map<String, Any?>, private val bin: ByteArray) {
        private val bufferViews = root["bufferViews"].asArr().map { it.asObj() }
        private val accessors = root["accessors"].asArr().map { it.asObj() }
        private val materials = root["materials"].asArr().map { it.asObj() }
        private val textures = root["textures"].asArr().map { it.asObj() }
        private val images = root["images"].asArr().map { it.asObj() }
        private val samplers = root["samplers"].asArr().map { it.asObj() }
        private val meshes = root["meshes"].asArr().map { it.asObj() }
        private val nodes = root["nodes"].asArr().map { it.asObj() }
        private val out = ArrayList<GlbPrimitive>()
        private val lo = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
        private val hi = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)

        fun load(): GlbModel {
            require(meshes.isNotEmpty()) { "GLB contains no meshes" }
            val scenes = root["scenes"].asArr()
            val sceneIdx = root["scene"].asInt() ?: 0
            val roots = scenes.getOrNull(sceneIdx).asObj()["nodes"].asArr()
                .mapNotNull { it.asInt() }
                .ifEmpty { nodes.indices.filter { i -> nodes.none { n -> n["children"].asArr().any { it.asInt() == i } } } }
            for (r in roots) visit(r, identity(), 0)
            require(out.isNotEmpty()) { "GLB scene contains no drawable primitives" }
            val size = FloatArray(3) { hi[it] - lo[it] }
            normalise(size)
            return GlbModel(out, size, out.sumOf { it.indices.size / 3 })
        }

        /** Centre on the origin and scale the largest dimension to TARGET_SIZE. */
        private fun normalise(size: FloatArray) {
            val centre = FloatArray(3) { (hi[it] + lo[it]) / 2f }
            val largest = max(size[0], max(size[1], size[2])).takeIf { it > 0f } ?: 1f
            val s = TARGET_SIZE / largest
            for (p in out) {
                val pos = p.positions
                for (i in pos.indices step 3) {
                    pos[i] = (pos[i] - centre[0]) * s
                    pos[i + 1] = (pos[i + 1] - centre[1]) * s
                    pos[i + 2] = (pos[i + 2] - centre[2]) * s
                }
            }
        }

        private fun visit(index: Int, parent: FloatArray, depth: Int) {
            if (depth > 64) return
            val node = nodes.getOrNull(index) ?: return
            val world = multiply(parent, nodeMatrix(node))
            node["mesh"].asInt()?.let { meshIdx ->
                val mesh = meshes.getOrNull(meshIdx) ?: return@let
                val nodeName = node["name"].asStr() ?: ""
                for (prim in mesh["primitives"].asArr()) addPrimitive(prim.asObj(), world, nodeName)
            }
            for (child in node["children"].asArr()) child.asInt()?.let { visit(it, world, depth + 1) }
        }

        private fun addPrimitive(prim: Map<String, Any?>, world: FloatArray, nodeName: String = "") {
            val mode = prim["mode"].asInt() ?: 4
            if (mode != 4) return // only triangles; lines/points are not a phone
            val attrs = prim["attributes"].asObj()
            val posIdx = attrs["POSITION"].asInt() ?: return
            val rawPos = readFloats(posIdx, 3)
            val count = rawPos.size / 3
            if (count == 0) return
            val rawNor = attrs["NORMAL"].asInt()?.let { readFloats(it, 3) }
            val uvs = attrs["TEXCOORD_0"].asInt()?.let { readFloats(it, 2) }
            val indices = prim["indices"].asInt()?.let { readIndices(it) }
                ?: IntArray(count) { it }

            val positions = FloatArray(rawPos.size)
            val normals = FloatArray(rawPos.size)
            val nMat = normalMatrix(world)
            for (v in 0 until count) {
                val x = rawPos[v * 3]; val y = rawPos[v * 3 + 1]; val z = rawPos[v * 3 + 2]
                val px = world[0] * x + world[4] * y + world[8] * z + world[12]
                val py = world[1] * x + world[5] * y + world[9] * z + world[13]
                val pz = world[2] * x + world[6] * y + world[10] * z + world[14]
                positions[v * 3] = px; positions[v * 3 + 1] = py; positions[v * 3 + 2] = pz
                lo[0] = min(lo[0], px); lo[1] = min(lo[1], py); lo[2] = min(lo[2], pz)
                hi[0] = max(hi[0], px); hi[1] = max(hi[1], py); hi[2] = max(hi[2], pz)
                if (rawNor != null && rawNor.size >= rawPos.size) {
                    var nx = nMat[0] * rawNor[v * 3] + nMat[3] * rawNor[v * 3 + 1] + nMat[6] * rawNor[v * 3 + 2]
                    var ny = nMat[1] * rawNor[v * 3] + nMat[4] * rawNor[v * 3 + 1] + nMat[7] * rawNor[v * 3 + 2]
                    var nz = nMat[2] * rawNor[v * 3] + nMat[5] * rawNor[v * 3 + 1] + nMat[8] * rawNor[v * 3 + 2]
                    val l = sqrt(nx * nx + ny * ny + nz * nz).takeIf { it > 0f } ?: 1f
                    nx /= l; ny /= l; nz /= l
                    normals[v * 3] = nx; normals[v * 3 + 1] = ny; normals[v * 3 + 2] = nz
                } else {
                    normals[v * 3 + 2] = 1f
                }
            }
            // a mirrored node (negative determinant) flips triangle winding
            val idx = if (determinant3(world) < 0f) {
                indices.copyOf().also { for (i in it.indices step 3) { val t = it[i + 1]; it[i + 1] = it[i + 2]; it[i + 2] = t } }
            } else indices

            val mat = prim["material"].asInt()?.let { materials.getOrNull(it) } ?: emptyMap()
            val pbr = mat["pbrMetallicRoughness"].asObj()
            val color = pbr["baseColorFactor"].asFloats().let {
                if (it.size >= 4) it.copyOf(4) else floatArrayOf(1f, 1f, 1f, 1f)
            }
            var textureBytes: ByteArray? = null
            var wrapS = 10497; var wrapT = 10497
            pbr["baseColorTexture"].asObj()["index"].asInt()?.let { texIdx ->
                val tex = textures.getOrNull(texIdx) ?: return@let
                tex["sampler"].asInt()?.let { s ->
                    samplers.getOrNull(s)?.let { sampler ->
                        wrapS = sampler["wrapS"].asInt() ?: wrapS
                        wrapT = sampler["wrapT"].asInt() ?: wrapT
                    }
                }
                val image = tex["source"].asInt()?.let { images.getOrNull(it) }
                textureBytes = image?.let { imageBytes(it) }
            }
            val name = mat["name"].asStr() ?: ""
            val alphaMode = mat["alphaMode"].asStr() ?: "OPAQUE"
            out.add(
                GlbPrimitive(
                    positions = positions,
                    normals = normals,
                    uvs = if (uvs != null && uvs.size >= count * 2) uvs.copyOf(count * 2) else null,
                    indices = idx,
                    color = color,
                    textureBytes = textureBytes,
                    wrapS = wrapS, wrapT = wrapT,
                    emissive = mat["emissiveFactor"].asFloats().let {
                        if (it.size >= 3) it.copyOf(3) else FloatArray(3)
                    },
                    metallic = pbr["metallicFactor"].asNum()?.toFloat() ?: 1f,
                    roughness = pbr["roughnessFactor"].asNum()?.toFloat() ?: 1f,
                    doubleSided = mat["doubleSided"].asBool() ?: false,
                    alphaBlend = alphaMode == "BLEND",
                    alphaCutoff = if (alphaMode == "MASK") (mat["alphaCutoff"].asNum()?.toFloat() ?: 0.5f) else 0f,
                    unlit = mat["extensions"].asObj().containsKey("KHR_materials_unlit"),
                    isScreen = isScreenName(name) || isScreenName(nodeName),
                    materialName = name,
                )
            )
        }

        /**
         * The display surface: our own models name the material "screen", but
         * models from elsewhere say display/lcd/active area (e.g. a Nexus 6P
         * "huawei_nexus6_display", an S22 Ultra "Display_ActiveArea"). Glass
         * over the display is not the display, so it is excluded.
         */
        private fun isScreenName(raw: String): Boolean {
            val n = raw.lowercase().replace(Regex("[^a-z0-9]+"), "")
            if (n.isEmpty() || "glass" in n) return false
            return n == "screen" || n.endsWith("screen") || n.endsWith("display") ||
                "activearea" in n || n.endsWith("lcd")
        }

        private fun imageBytes(image: Map<String, Any?>): ByteArray? {
            image["bufferView"].asInt()?.let { viewIdx ->
                val view = bufferViews.getOrNull(viewIdx) ?: return null
                val off = view["byteOffset"].asInt() ?: 0
                val len = view["byteLength"].asInt() ?: return null
                if (off < 0 || len < 0 || off + len > bin.size) return null
                return bin.copyOfRange(off, off + len)
            }
            val uri = image["uri"].asStr() ?: return null
            if (uri.startsWith("data:")) {
                val comma = uri.indexOf(',')
                if (comma > 0) return runCatching {
                    java.util.Base64.getDecoder().decode(uri.substring(comma + 1))
                }.getOrNull()
            }
            return null // external image files are not part of a .glb
        }

        // ---------------------------------------------------------- accessors

        private fun accessorData(index: Int): Triple<ByteBuffer, Int, Map<String, Any?>> {
            val acc = accessors.getOrNull(index)
                ?: throw IllegalArgumentException("GLB accessor $index missing")
            val viewIdx = acc["bufferView"].asInt()
                ?: throw IllegalArgumentException("GLB accessor without bufferView (sparse/zero) unsupported")
            val view = bufferViews.getOrNull(viewIdx)
                ?: throw IllegalArgumentException("GLB bufferView $viewIdx missing")
            val start = (view["byteOffset"].asInt() ?: 0) + (acc["byteOffset"].asInt() ?: 0)
            val stride = view["byteStride"].asInt() ?: 0
            val buf = ByteBuffer.wrap(bin).order(ByteOrder.LITTLE_ENDIAN)
            buf.position(start.coerceIn(0, bin.size))
            return Triple(buf, stride, acc)
        }

        private fun componentSize(type: Int) = when (type) {
            5120, 5121 -> 1
            5122, 5123 -> 2
            5125, 5126 -> 4
            else -> throw IllegalArgumentException("Unsupported glTF componentType $type")
        }

        private fun components(type: String?) = when (type) {
            "SCALAR" -> 1; "VEC2" -> 2; "VEC3" -> 3; "VEC4" -> 4
            "MAT2" -> 4; "MAT3" -> 9; "MAT4" -> 16
            else -> 1
        }

        /** Reads an attribute as floats, honouring interleaving and normalised integers. */
        private fun readFloats(index: Int, want: Int): FloatArray {
            val (buf, stride, acc) = accessorData(index)
            val compType = acc["componentType"].asInt() ?: 5126
            val comps = components(acc["type"].asStr())
            val count = acc["count"].asInt() ?: 0
            val normalised = acc["normalized"].asBool() ?: false
            val elem = componentSize(compType) * comps
            val step = if (stride > 0) stride else elem
            val out = FloatArray(count * want)
            val base = buf.position()
            for (i in 0 until count) {
                for (c in 0 until want) {
                    if (c >= comps) break
                    val at = base + i * step + c * componentSize(compType)
                    if (at + componentSize(compType) > bin.size) break
                    out[i * want + c] = when (compType) {
                        5126 -> buf.getFloat(at)
                        5121 -> buf.get(at).toInt().and(0xFF).let { if (normalised) it / 255f else it.toFloat() }
                        5120 -> buf.get(at).toInt().let { if (normalised) max(it / 127f, -1f) else it.toFloat() }
                        5123 -> buf.getShort(at).toInt().and(0xFFFF).let { if (normalised) it / 65535f else it.toFloat() }
                        5122 -> buf.getShort(at).toInt().let { if (normalised) max(it / 32767f, -1f) else it.toFloat() }
                        5125 -> buf.getInt(at).toFloat()
                        else -> 0f
                    }
                }
            }
            return out
        }

        private fun readIndices(index: Int): IntArray {
            val (buf, stride, acc) = accessorData(index)
            val compType = acc["componentType"].asInt() ?: 5123
            val count = acc["count"].asInt() ?: 0
            val step = if (stride > 0) stride else componentSize(compType)
            val base = buf.position()
            return IntArray(count) { i ->
                val at = base + i * step
                if (at + componentSize(compType) > bin.size) 0 else when (compType) {
                    5121 -> buf.get(at).toInt().and(0xFF)
                    5123 -> buf.getShort(at).toInt().and(0xFFFF)
                    5125 -> buf.getInt(at)
                    else -> throw IllegalArgumentException("Unsupported index componentType $compType")
                }
            }
        }

        // ---------------------------------------------------------- matrices (column-major, glTF order)

        private fun identity() = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)

        private fun multiply(a: FloatArray, b: FloatArray): FloatArray {
            val out = FloatArray(16)
            for (col in 0..3) for (row in 0..3) {
                var sum = 0f
                for (k in 0..3) sum += a[k * 4 + row] * b[col * 4 + k]
                out[col * 4 + row] = sum
            }
            return out
        }

        private fun nodeMatrix(node: Map<String, Any?>): FloatArray {
            node["matrix"].asFloats().takeIf { it.size == 16 }?.let { return it }
            val t = node["translation"].asFloats()
            val r = node["rotation"].asFloats() // quaternion x,y,z,w
            val s = node["scale"].asFloats()
            val tx = t.getOrElse(0) { 0f }; val ty = t.getOrElse(1) { 0f }; val tz = t.getOrElse(2) { 0f }
            val sx = s.getOrElse(0) { 1f }; val sy = s.getOrElse(1) { 1f }; val sz = s.getOrElse(2) { 1f }
            val x = r.getOrElse(0) { 0f }; val y = r.getOrElse(1) { 0f }
            val z = r.getOrElse(2) { 0f }; val w = r.getOrElse(3) { 1f }
            val xx = x * x; val yy = y * y; val zz = z * z
            val xy = x * y; val xz = x * z; val yz = y * z
            val wx = w * x; val wy = w * y; val wz = w * z
            // rotation * scale, column-major
            return floatArrayOf(
                (1 - 2 * (yy + zz)) * sx, (2 * (xy + wz)) * sx, (2 * (xz - wy)) * sx, 0f,
                (2 * (xy - wz)) * sy, (1 - 2 * (xx + zz)) * sy, (2 * (yz + wx)) * sy, 0f,
                (2 * (xz + wy)) * sz, (2 * (yz - wx)) * sz, (1 - 2 * (xx + yy)) * sz, 0f,
                tx, ty, tz, 1f,
            )
        }

        private fun determinant3(m: FloatArray): Float =
            m[0] * (m[5] * m[10] - m[9] * m[6]) -
                m[4] * (m[1] * m[10] - m[9] * m[2]) +
                m[8] * (m[1] * m[6] - m[5] * m[2])

        /** Inverse-transpose of the upper 3x3 (column-major result), for normals. */
        private fun normalMatrix(m: FloatArray): FloatArray {
            val a = m[0]; val b = m[4]; val c = m[8]
            val d = m[1]; val e = m[5]; val f = m[9]
            val g = m[2]; val h = m[6]; val i = m[10]
            val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
            if (det == 0f) return floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
            val inv = 1f / det
            // adjugate of the inverse, transposed back: cofactor matrix / det
            return floatArrayOf(
                (e * i - f * h) * inv, (f * g - d * i) * inv, (d * h - e * g) * inv,
                (c * h - b * i) * inv, (a * i - c * g) * inv, (b * g - a * h) * inv,
                (b * f - c * e) * inv, (c * d - a * f) * inv, (a * e - b * d) * inv,
            )
        }
    }
}
