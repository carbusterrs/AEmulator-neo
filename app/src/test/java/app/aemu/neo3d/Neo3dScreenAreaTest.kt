/* Neo 3D, 2026-12-23: hand-set screen area logic. GPL-3.0. */
package app.aemu.neo3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Neo3dScreenAreaTest {

    private val area = Neo3dScreenArea.rectangle(0.4f, 0.8f)

    @Test
    fun `area is stored per device and model`() {
        var map = Neo3dScreenAreas.with(emptyMap(), "dev1", "modelA", area)
        map = Neo3dScreenAreas.with(map, "dev1", "modelB", Neo3dScreenArea.rectangle(0.3f, 0.7f))
        map = Neo3dScreenAreas.with(map, "dev2", "modelA", Neo3dScreenArea.rectangle(0.2f, 0.6f))
        assertEquals(area, Neo3dScreenAreas.of(map, "dev1", "modelA"))
        assertEquals(0.3f, Neo3dScreenAreas.of(map, "dev1", "modelB")!!.corners[2], 0.001f)
        assertEquals(0.2f, Neo3dScreenAreas.of(map, "dev2", "modelA")!!.corners[2], 0.001f)
        assertNull(Neo3dScreenAreas.of(map, "dev2", "modelB"))
        assertNull(Neo3dScreenAreas.of(map, "dev1", null))
    }

    @Test
    fun `reset removes only that pair`() {
        var map = Neo3dScreenAreas.with(emptyMap(), "dev1", "modelA", area)
        map = Neo3dScreenAreas.with(map, "dev2", "modelA", area)
        map = Neo3dScreenAreas.with(map, "dev1", "modelA", null)
        assertNull(Neo3dScreenAreas.of(map, "dev1", "modelA"))
        assertEquals(area, Neo3dScreenAreas.of(map, "dev2", "modelA"))
    }

    @Test
    fun `deleting a model drops its areas`() {
        var map = Neo3dScreenAreas.with(emptyMap(), "dev1", "modelA", area)
        map = Neo3dScreenAreas.with(map, "dev1", "modelB", area)
        map = Neo3dScreenAreas.withoutModel(map, "modelA")
        assertNull(Neo3dScreenAreas.of(map, "dev1", "modelA"))
        assertEquals(area, Neo3dScreenAreas.of(map, "dev1", "modelB"))
    }

    @Test
    fun `encode decode round trip and junk is empty`() {
        val map = Neo3dScreenAreas.with(emptyMap(), "dev1", "modelA", area)
        assertEquals(map, Neo3dScreenAreas.decode(Neo3dScreenAreas.encode(map)))
        assertTrue(Neo3dScreenAreas.decode("").isEmpty())
        assertTrue(Neo3dScreenAreas.decode("not json").isEmpty())
        assertTrue(Neo3dScreenAreas.decode("""{"a|b":[1,2,3]}""").isEmpty())
    }

    @Test
    fun `corners are clamped`() {
        val moved = area.withCorner(0, -99f, 99f)
        assertEquals(-Neo3dScreenArea.LIMIT, moved.corners[0], 0.001f)
        assertEquals(Neo3dScreenArea.LIMIT, moved.corners[1], 0.001f)
        // the original draft is untouched (cancel really cancels)
        assertEquals(-0.4f, area.corners[0], 0.001f)
    }

    @Test
    fun `stage conversion round trips`() {
        val aspect = 1f / 1.42f
        val z = 0.08f
        val (x, y) = Neo3dStage.toFacing(0.25f, 0.3f, aspect, z)
        val (u, v) = Neo3dStage.toStage(x, y, aspect, z)
        assertEquals(0.25f, u, 0.0001f)
        assertEquals(0.3f, v, 0.0001f)
        // centre of the stage is the model centre at any depth
        val (cx, cy) = Neo3dStage.toFacing(0.5f, 0.5f, aspect, z)
        assertEquals(0f, cx, 0.0001f)
        assertEquals(0f, cy, 0.0001f)
    }

    @Test
    fun `quad uv for AR taps`() {
        val quad = listOf(0f to 0f, 100f to 0f, 100f to 200f, 0f to 200f)
        val centre = neo3dQuadUv(quad, 50f, 100f)!!
        assertEquals(0.5f, centre.first, 0.001f)
        assertEquals(0.5f, centre.second, 0.001f)
        val corner = neo3dQuadUv(quad, 0f, 0f)!!
        assertEquals(0f, corner.first, 0.001f)
        assertEquals(0f, corner.second, 0.001f)
        assertNull(neo3dQuadUv(quad, 150f, 100f))
        assertNull(neo3dQuadUv(quad, 50f, -10f))
    }

    @Test
    fun `default area uses the screen surface when present`() {
        fun prim(isScreen: Boolean, halfW: Float, halfH: Float) = GlbPrimitive(
            positions = floatArrayOf(
                -halfW, -halfH, 0.05f, halfW, -halfH, 0.05f,
                halfW, halfH, 0.05f, -halfW, halfH, 0.05f,
            ),
            normals = FloatArray(12) { if (it % 3 == 2) 1f else 0f },
            uvs = null,
            indices = intArrayOf(0, 1, 2, 0, 2, 3),
            color = floatArrayOf(1f, 1f, 1f, 1f),
            textureBytes = null,
            wrapS = 10497, wrapT = 10497,
            emissive = floatArrayOf(0f, 0f, 0f),
            metallic = 0f, roughness = 1f,
            doubleSided = false, alphaBlend = false, alphaCutoff = 0f,
            unlit = false, isScreen = isScreen, materialName = if (isScreen) "screen" else "body",
        )
        val withScreen = GlbModel(listOf(prim(false, 0.55f, 1.15f), prim(true, 0.45f, 0.9f)), FloatArray(3), 4)
        val a = neo3dDefaultScreenArea(withScreen, Neo3dFacing())
        assertEquals(-0.45f, a.corners[0], 0.001f)
        assertEquals(0.9f, a.corners[1], 0.001f)

        val bare = GlbModel(listOf(prim(false, 0.55f, 1.15f)), FloatArray(3), 2)
        val b = neo3dDefaultScreenArea(bare, Neo3dFacing())
        // inside the front face, with a bezel
        assertTrue(b.corners[0] > -0.55f && b.corners[0] < -0.4f)
        assertTrue(b.corners[1] < 1.15f && b.corners[1] > 0.9f)
        assertEquals(0.05f, neo3dFrontZ(bare, Neo3dFacing()), 0.001f)
        assertEquals(2.3f, neo3dFacingHeight(bare, Neo3dFacing()), 0.001f)
    }
}
