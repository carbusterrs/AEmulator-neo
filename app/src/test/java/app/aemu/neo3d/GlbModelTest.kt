/* Neo 3D, 2026-12-22. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.neo3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class GlbModelTest {

    /** Builds a minimal GLB: one screen-material triangle under a translated/scaled node. */
    private fun minimalGlb(): ByteArray {
        val positions = floatArrayOf(-0.5f, -1f, 0f, 0.5f, -1f, 0f, 0f, 1f, 0f)
        val normals = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f)
        val uvs = floatArrayOf(0f, 1f, 1f, 1f, 0.5f, 0f)
        val indices = shortArrayOf(0, 1, 2)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47) // parser keeps bytes, renderer decodes

        val bin = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        val views = mutableListOf<Pair<Int, Int>>()
        fun putFloats(data: FloatArray): Int {
            while (bin.position() % 4 != 0) bin.put(0)
            val off = bin.position()
            data.forEach { bin.putFloat(it) }
            views.add(off to data.size * 4)
            return views.lastIndex
        }
        val posView = putFloats(positions)
        val norView = putFloats(normals)
        val uvView = putFloats(uvs)
        while (bin.position() % 4 != 0) bin.put(0)
        val idxOff = bin.position()
        indices.forEach { bin.putShort(it) }
        views.add(idxOff to indices.size * 2)
        val idxView = views.lastIndex
        while (bin.position() % 4 != 0) bin.put(0)
        val imgOff = bin.position()
        bin.put(png)
        views.add(imgOff to png.size)
        val imgView = views.lastIndex
        val binBytes = bin.array().copyOf(bin.position())

        val json = """
        {
          "asset": {"version": "2.0"},
          "scene": 0,
          "scenes": [{"nodes": [0]}],
          "nodes": [{"mesh": 0, "translation": [10, 0, 0], "scale": [2, 2, 2]}],
          "meshes": [{"primitives": [{
            "attributes": {"POSITION": 0, "NORMAL": 1, "TEXCOORD_0": 2},
            "indices": 3, "material": 0
          }]}],
          "materials": [{"name": "screen", "pbrMetallicRoughness": {
            "baseColorFactor": [1, 1, 1, 1], "baseColorTexture": {"index": 0},
            "metallicFactor": 0.1, "roughnessFactor": 0.3
          }, "emissiveFactor": [0.2, 0.2, 0.2]}],
          "textures": [{"source": 0}],
          "images": [{"bufferView": $imgView, "mimeType": "image/png"}],
          "accessors": [
            {"bufferView": $posView, "componentType": 5126, "count": 3, "type": "VEC3"},
            {"bufferView": $norView, "componentType": 5126, "count": 3, "type": "VEC3"},
            {"bufferView": $uvView, "componentType": 5126, "count": 3, "type": "VEC2"},
            {"bufferView": $idxView, "componentType": 5123, "count": 3, "type": "SCALAR"}
          ],
          "bufferViews": [${views.joinToString(",") { "{\"buffer\":0,\"byteOffset\":${it.first},\"byteLength\":${it.second}}" }}],
          "buffers": [{"byteLength": ${binBytes.size}}]
        }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val jsonPadded = json + ByteArray((4 - json.size % 4) % 4) { ' '.code.toByte() }
        val binPadded = binBytes + ByteArray((4 - binBytes.size % 4) % 4)
        val out = ByteBuffer.allocate(12 + 8 + jsonPadded.size + 8 + binPadded.size)
            .order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0x46546C67); out.putInt(2); out.putInt(out.capacity())
        out.putInt(jsonPadded.size); out.putInt(0x4E4F534A); out.put(jsonPadded)
        out.putInt(binPadded.size); out.putInt(0x004E4942); out.put(binPadded)
        return out.array()
    }

    @Test fun parsesMinimalGlbAndNormalises() {
        val model = GlbParser.parse(minimalGlb())
        assertEquals(1, model.primitives.size)
        assertEquals(1, model.triangleCount)
        val prim = model.primitives[0]
        assertTrue(prim.isScreen)
        assertEquals("screen", prim.materialName)
        assertTrue(prim.textureBytes != null && prim.textureBytes!!.isNotEmpty())
        // node scale 2: raw height 2 -> size 4 before normalisation
        assertEquals(4f, model.size[1], 0.001f)
        // centred and scaled: largest dimension is TARGET_SIZE, centre at origin
        val ys = prim.positions.filterIndexed { i, _ -> i % 3 == 1 }
        assertEquals(GlbParser.TARGET_SIZE, ys.max() - ys.min(), 0.001f)
        assertEquals(0f, (ys.max() + ys.min()) / 2f, 0.001f)
        val xs = prim.positions.filterIndexed { i, _ -> i % 3 == 0 }
        assertEquals(0f, (xs.max() + xs.min()) / 2f, 0.001f)
    }

    @Test fun rejectsNonGlb() {
        try {
            GlbParser.parse("not a model".toByteArray())
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            // ok
        }
    }

    @Test fun builtinModelsParse() {
        // Unit tests run with the app module as working directory; also allow repo root.
        val dir = listOf(File("src/main/models3d"), File("app/src/main/models3d"))
            .firstOrNull { it.isDirectory } ?: return
        val meta = Json.parse(File(dir, "models.json").readText()).asObj()
        val entries = meta["models"].asArr()
        assertTrue(entries.isNotEmpty())
        for (entry in entries) {
            val file = entry.asObj()["file"].asStr()!!
            // committed form is base64 text; a local .glb from the generator also works
            val plain = File(dir, file)
            val gz = File(dir, "$file.gz.b64")
            val bytes = when {
                plain.isFile -> plain.readBytes()
                gz.isFile -> java.util.zip.GZIPInputStream(
                    java.util.Base64.getMimeDecoder().decode(gz.readText()).inputStream()
                ).use { it.readBytes() }
                else -> java.util.Base64.getMimeDecoder().decode(File(dir, "$file.b64").readText())
            }
            val model = GlbParser.parse(bytes)
            assertTrue("$file has triangles", model.triangleCount > 100)
            // our procedural models name the display "screen" with a texture;
            // third-party models may call it display/active area or have no
            // separate display surface at all (the screen then stays as modelled)
            if (file.startsWith("neo-")) {
                assertTrue("$file has a screen material", model.primitives.any { it.isScreen })
                assertTrue(
                    "$file screen has a texture",
                    model.primitives.first { it.isScreen }.textureBytes != null,
                )
            }
            var maxDim = 0f
            for (axis in 0..2) {
                val values = model.primitives.flatMap { p ->
                    p.positions.filterIndexed { i, _ -> i % 3 == axis }
                }
                maxDim = maxOf(maxDim, values.max() - values.min())
                assertTrue("$file axis $axis centred", abs((values.max() + values.min()) / 2f) < 0.01f)
            }
            assertEquals("$file normalised size", GlbParser.TARGET_SIZE, maxDim, 0.01f)
        }
    }

    @Test fun jsonRoundTrip() {
        val value = linkedMapOf(
            "name" to "Neo \"Classic\" \\ test",
            "n" to 42.0,
            "list" to listOf(1.0, "two", true, null),
            "nested" to mapOf("a" to listOf(mapOf("b" to "c"))),
        )
        val parsed = Json.parse(Json.stringify(value)).asObj()
        assertEquals(value["name"], parsed["name"])
        assertEquals(42.0, parsed["n"])
        assertEquals("two", parsed["list"].asArr()[1])
        assertEquals("c", parsed["nested"].asObj()["a"].asArr()[0].asObj()["b"])
    }
}
