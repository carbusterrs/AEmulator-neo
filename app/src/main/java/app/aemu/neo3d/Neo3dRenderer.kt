/* Neo 3D, 2026-12-22: OpenGL ES 2.0 renderer for GLB phone models. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.neo3d

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Renders one [GlbModel] phone with plain OpenGL ES 2.0 — no extra dependency, in
 * keeping with the rest of the app. The existing 3D library draws its phones with
 * Compose graphicsLayer transforms and has no mesh renderer to extend, so Neo 3D
 * adds this small one and reuses the carousel around it.
 *
 * Lighting is a deliberately simple approximation of glTF PBR: base colour ×
 * texture, one directional light with diffuse + Blinn specular scaled by
 * metallic/roughness, plus emissive. The material named "screen" shows
 * [screenBitmap] (the firmware's last screen) mostly unlit, like a real display.
 *
 * Threading: the public vars are written from the UI thread and read on the GL
 * thread; model/screen changes are picked up on the next frame.
 */
class Neo3dRenderer : GLSurfaceView.Renderer {
    @Volatile var model: GlbModel? = null
    @Volatile var screenBitmap: Bitmap? = null
    @Volatile var rotationY = 0f
    @Volatile var rotationX = 0f
    @Volatile var scale = 1f
    @Volatile var alpha = 1f
    /** The device's facing correction, applied to the model only (not the screen quad). */
    @Volatile var facingYaw = 0f
    @Volatile var facingPitch = 0f
    /** Hand-set screen area; when present it replaces the model's own screen surface. */
    @Volatile var screenArea: Neo3dScreenArea? = null
    /** Bump when [screenBitmap] content changed in place (live AR screen). */
    @Volatile var screenVersion = 0L

    private var program = 0
    private var width = 1
    private var height = 1
    private var uploadedModel: GlbModel? = null
    private var uploadedScreen: Bitmap? = null
    private var uploadedScreenVersion = -1L
    private var screenTexture = 0
    private var screenTexW = 0
    private var screenTexH = 0
    private var bounds: Neo3dBounds? = null
    private var quadArea: Neo3dScreenArea? = null
    private var quadZ = 0f
    private var quadPosBuf = 0
    private var quadNorBuf = 0
    private var quadUvBuf = 0
    private var quadIdxBuf = 0
    private var standBufs: IntArray? = null
    private var standIndexCount = 0
    private val primGl = ArrayList<PrimGl>()
    private val textureCache = HashMap<Int, Int>() // identity hash of textureBytes -> GL id

    private class PrimGl(
        val prim: GlbPrimitive,
        val posBuf: Int,
        val norBuf: Int,
        val uvBuf: Int,
        val idxBuf: Int,
        var texture: Int,
    )

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) = initGl()

    /** (Re)create GL objects; call when a fresh GL context appears (carousel or AR). */
    fun initGl() {
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        program = buildProgram()
        // GL context was (re)created: everything must be uploaded again
        uploadedModel = null
        uploadedScreen = null
        uploadedScreenVersion = -1L
        screenTexture = 0
        screenTexW = 0
        screenTexH = 0
        quadArea = null
        quadPosBuf = 0; quadNorBuf = 0; quadUvBuf = 0; quadIdxBuf = 0
        standBufs = null
        primGl.clear()
        textureCache.clear()
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val proj = FloatArray(16)
        val aspect = width.toFloat() / height
        Matrix.perspectiveM(proj, 0, 34f, aspect, 0.1f, 30f)
        val view = FloatArray(16)
        Matrix.setLookAtM(view, 0, 0f, 0.12f, 4.6f, 0f, 0f, 0f, 0f, 1f, 0f)
        val base = FloatArray(16)
        Matrix.setIdentityM(base, 0)
        Matrix.rotateM(base, 0, rotationX, 1f, 0f, 0f)
        Matrix.rotateM(base, 0, rotationY, 0f, 1f, 0f)
        Matrix.scaleM(base, 0, scale, scale, scale)
        val modelM = FloatArray(16)
        Matrix.multiplyMM(modelM, 0, base, 0, facingMatrix(), 0)
        val mvp = FloatArray(16)
        val tmp = FloatArray(16)
        Matrix.multiplyMM(tmp, 0, view, 0, modelM, 0)
        Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)
        val quadMvp = FloatArray(16)
        Matrix.multiplyMM(tmp, 0, view, 0, base, 0)
        Matrix.multiplyMM(quadMvp, 0, proj, 0, tmp, 0)
        drawScene(mvp, modelM, quadMvp, base, floatArrayOf(0f, 0.12f, 4.6f), floatArrayOf(-0.45f, 0.75f, 0.85f))
    }

    /** The facing correction as a matrix (pitch after yaw, as the carousel always did). */
    fun facingMatrix(): FloatArray {
        val m = FloatArray(16)
        Matrix.setIdentityM(m, 0)
        Matrix.rotateM(m, 0, facingPitch, 1f, 0f, 0f)
        Matrix.rotateM(m, 0, facingYaw, 0f, 1f, 0f)
        return m
    }

    /**
     * Draw the model (and its screen) with caller-supplied matrices — the AR
     * desk places the same phone on a real surface this way. [modelM] includes
     * the facing correction; [quadM] is the same placement without it, because
     * the hand-set screen area already lives in facing space. GL thread only.
     */
    fun drawScene(
        mvp: FloatArray, modelM: FloatArray, quadMvp: FloatArray, quadM: FloatArray,
        camPos: FloatArray, lightDir: FloatArray,
    ) {
        val current = model ?: return
        if (current !== uploadedModel) upload(current)
        updateScreenTexture()
        if (program == 0) return
        GLES20.glUseProgram(program)
        uniformMatrix("uMvp", mvp)
        uniformMatrix("uModel", modelM)
        uniform3("uLightDir", lightDir[0], lightDir[1], lightDir[2])
        uniform3("uCamPos", camPos[0], camPos[1], camPos[2])
        uniform1("uAlpha", alpha)
        // opaque first, then blended, so glass-like parts sort after the body
        val ordered = primGl.sortedBy { it.prim.alphaBlend }
        for (pg in ordered) drawPrim(pg)
        drawScreenQuad(quadMvp, quadM, camPos, lightDir)
    }

    private fun updateScreenTexture() {
        val screen = screenBitmap
        if (screen === uploadedScreen && screenVersion == uploadedScreenVersion) return
        if (screen == null || screen.isRecycled) {
            if (screenTexture != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(screenTexture), 0)
                screenTexture = 0
                screenTexW = 0; screenTexH = 0
            }
        } else if (screenTexture != 0 && screen.width == screenTexW && screen.height == screenTexH) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, screenTexture)
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, screen)
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        } else {
            if (screenTexture != 0) GLES20.glDeleteTextures(1, intArrayOf(screenTexture), 0)
            screenTexture = uploadBitmap(screen, GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_CLAMP_TO_EDGE)
            screenTexW = screen.width; screenTexH = screen.height
        }
        uploadedScreen = screen
        uploadedScreenVersion = screenVersion
    }

    /** The hand-set screen: a quad through the marked corners, just ahead of the front face. */
    private fun drawScreenQuad(quadMvp: FloatArray, quadM: FloatArray, camPos: FloatArray, lightDir: FloatArray) {
        val area = screenArea ?: return
        if (screenTexture == 0) return
        val b = bounds ?: return
        val z = facingSpaceBox(b, Neo3dFacing(facingYaw, facingPitch)).maxOf { it[2] } + 0.012f
        if (area != quadArea || z != quadZ || quadPosBuf == 0) {
            if (quadPosBuf != 0) {
                GLES20.glDeleteBuffers(4, intArrayOf(quadPosBuf, quadNorBuf, quadUvBuf, quadIdxBuf), 0)
            }
            val pos = FloatArray(12)
            for (i in 0 until 4) {
                pos[i * 3] = area.corners[i * 2]
                pos[i * 3 + 1] = area.corners[i * 2 + 1]
                pos[i * 3 + 2] = z
            }
            quadPosBuf = uploadFloats(pos)
            quadNorBuf = uploadFloats(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f))
            quadUvBuf = uploadFloats(floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f))
            quadIdxBuf = uploadInts(intArrayOf(0, 1, 2, 0, 2, 3))
            quadArea = area
            quadZ = z
        }
        GLES20.glUseProgram(program)
        uniformMatrix("uMvp", quadMvp)
        uniformMatrix("uModel", quadM)
        uniform3("uLightDir", lightDir[0], lightDir[1], lightDir[2])
        uniform3("uCamPos", camPos[0], camPos[1], camPos[2])
        uniform1("uAlpha", alpha)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
        GLES20.glPolygonOffset(-2f, -2f)
        bindAttribs(quadPosBuf, quadNorBuf, quadUvBuf)
        uniform1("uHasTex", 1f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, screenTexture)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTex"), 0)
        uniform4("uColor", floatArrayOf(1f, 1f, 1f, 1f))
        uniform3("uEmissive", 0f, 0f, 0f)
        uniform1("uMetallic", 0f)
        uniform1("uRoughness", 1f)
        uniform1("uCutoff", 0f)
        uniform1("uUnlit", 1f)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, quadIdxBuf)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, 6, GLES20.GL_UNSIGNED_INT, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)
    }

    private fun bindAttribs(posBuf: Int, norBuf: Int, uvBuf: Int) {
        val aPos = GLES20.glGetAttribLocation(program, "aPos")
        val aNor = GLES20.glGetAttribLocation(program, "aNor")
        val aUv = GLES20.glGetAttribLocation(program, "aUv")
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, posBuf)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, norBuf)
        GLES20.glEnableVertexAttribArray(aNor)
        GLES20.glVertexAttribPointer(aNor, 3, GLES20.GL_FLOAT, false, 0, 0)
        if (uvBuf != 0) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, uvBuf)
            GLES20.glEnableVertexAttribArray(aUv)
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 0, 0)
        } else {
            GLES20.glDisableVertexAttribArray(aUv)
            GLES20.glVertexAttrib2f(aUv, 0f, 0f)
        }
    }

    /**
     * The AR desk stand: a low disc (unit radius, height 1, base at y=0) with a
     * front lip, scaled by [modelM]. Drawn with the model program, matte dark.
     */
    fun drawStand(mvp: FloatArray, modelM: FloatArray, camPos: FloatArray, lightDir: FloatArray, alpha: Float = 1f) {
        if (program == 0) return
        if (standBufs == null) buildStand()
        val bufs = standBufs ?: return
        GLES20.glUseProgram(program)
        uniformMatrix("uMvp", mvp)
        uniformMatrix("uModel", modelM)
        uniform3("uLightDir", lightDir[0], lightDir[1], lightDir[2])
        uniform3("uCamPos", camPos[0], camPos[1], camPos[2])
        uniform1("uAlpha", alpha)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glDepthMask(true)
        bindAttribs(bufs[0], bufs[1], 0)
        uniform1("uHasTex", 0f)
        uniform4("uColor", floatArrayOf(0.16f, 0.17f, 0.20f, 1f))
        uniform3("uEmissive", 0f, 0f, 0f)
        uniform1("uMetallic", 0.1f)
        uniform1("uRoughness", 0.85f)
        uniform1("uCutoff", 0f)
        uniform1("uUnlit", 0f)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, bufs[2])
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, standIndexCount, GLES20.GL_UNSIGNED_INT, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun buildStand() {
        val pos = ArrayList<Float>()
        val nor = ArrayList<Float>()
        val idx = ArrayList<Int>()
        fun vert(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float): Int {
            pos.add(x); pos.add(y); pos.add(z); nor.add(nx); nor.add(ny); nor.add(nz)
            return pos.size / 3 - 1
        }
        val seg = 48
        val topCentre = vert(0f, 1f, 0f, 0f, 1f, 0f)
        val botCentre = vert(0f, 0f, 0f, 0f, -1f, 0f)
        var prevTop = -1; var prevBot = -1; var firstTop = -1; var firstBot = -1
        for (i in 0..seg) {
            val a = (i % seg) * 2.0 * Math.PI / seg
            val x = kotlin.math.cos(a).toFloat(); val z = kotlin.math.sin(a).toFloat()
            val t = vert(x, 1f, z, 0f, 1f, 0f)
            val b = vert(x, 0f, z, x, 0f, z)
            if (i == 0) { firstTop = t; firstBot = b }
            if (prevTop >= 0) {
                idx.addAll(listOf(topCentre, t, prevTop))
                idx.addAll(listOf(prevTop, t, b, prevTop, b, prevBot))
                idx.addAll(listOf(botCentre, prevBot, b))
            }
            prevTop = t; prevBot = b
        }
        // front lip the phone leans against: a small box at +z
        val lip = arrayOf(
            floatArrayOf(-0.55f, 1f, 0.72f), floatArrayOf(0.55f, 1f, 0.72f),
            floatArrayOf(0.55f, 2.6f, 0.72f), floatArrayOf(-0.55f, 2.6f, 0.72f),
            floatArrayOf(-0.55f, 1f, 0.92f), floatArrayOf(0.55f, 1f, 0.92f),
            floatArrayOf(0.55f, 2.6f, 0.92f), floatArrayOf(-0.55f, 2.6f, 0.92f),
        )
        val base = pos.size / 3
        for (v in lip) vert(v[0], v[1], v[2], 0f, 0f, 1f)
        val faces = intArrayOf(0, 1, 2, 0, 2, 3, 5, 4, 7, 5, 7, 6, 4, 0, 3, 4, 3, 7,
            1, 5, 6, 1, 6, 2, 3, 2, 6, 3, 6, 7)
        for (f in faces) idx.add(base + f)
        standBufs = intArrayOf(
            uploadFloats(pos.toFloatArray()),
            uploadFloats(nor.toFloatArray()),
            uploadInts(idx.toIntArray()),
        )
        standIndexCount = idx.size
    }

    /** A flat line loop (AR plane outline) with the model program, unlit. */
    fun drawLineLoop(mvp: FloatArray, verts: FloatArray, color: FloatArray) {
        if (program == 0 || verts.size < 6) return
        val buf = uploadFloats(verts)
        GLES20.glUseProgram(program)
        uniformMatrix("uMvp", mvp)
        val identity = FloatArray(16); Matrix.setIdentityM(identity, 0)
        uniformMatrix("uModel", identity)
        uniform3("uLightDir", 0f, 1f, 0f)
        uniform3("uCamPos", 0f, 0f, 0f)
        uniform1("uAlpha", 1f)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glDepthMask(false)
        val nor = FloatArray(verts.size) { if (it % 3 == 1) 1f else 0f }
        val norBuf = uploadFloats(nor)
        bindAttribs(buf, norBuf, 0)
        uniform1("uHasTex", 0f)
        uniform4("uColor", color)
        uniform3("uEmissive", 0f, 0f, 0f)
        uniform1("uMetallic", 0f)
        uniform1("uRoughness", 1f)
        uniform1("uCutoff", 0f)
        uniform1("uUnlit", 1f)
        GLES20.glLineWidth(3f)
        GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, verts.size / 3)
        GLES20.glDepthMask(true)
        GLES20.glDeleteBuffers(2, intArrayOf(buf, norBuf), 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private fun drawPrim(pg: PrimGl) {
        val p = pg.prim
        if (p.doubleSided) GLES20.glDisable(GLES20.GL_CULL_FACE) else {
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glCullFace(GLES20.GL_BACK)
        }
        GLES20.glDepthMask(!p.alphaBlend)

        bindAttribs(pg.posBuf, pg.norBuf, pg.uvBuf)

        // a hand-set screen area wins over the model's own screen surface
        val texId = if (p.isScreen && screenTexture != 0 && screenArea == null) screenTexture else pg.texture
        uniform1("uHasTex", if (texId != 0 && pg.uvBuf != 0) 1f else 0f)
        if (texId != 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTex"), 0)
        }
        uniform4("uColor", p.color)
        uniform3("uEmissive", p.emissive[0], p.emissive[1], p.emissive[2])
        uniform1("uMetallic", p.metallic)
        uniform1("uRoughness", p.roughness)
        uniform1("uCutoff", p.alphaCutoff)
        uniform1("uUnlit", if (p.unlit || (p.isScreen && screenArea == null)) 1f else 0f)

        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, pg.idxBuf)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, p.indices.size, GLES20.GL_UNSIGNED_INT, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        GLES20.glDepthMask(true)
    }

    // -------------------------------------------------------------- uploads

    private fun upload(model: GlbModel) {
        for (pg in primGl) {
            GLES20.glDeleteBuffers(4, intArrayOf(pg.posBuf, pg.norBuf, pg.uvBuf, pg.idxBuf), 0)
        }
        primGl.clear()
        for (p in model.primitives) {
            val texture = p.textureBytes?.let { bytes ->
                textureCache.getOrPut(System.identityHashCode(bytes)) {
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bmp == null) 0 else uploadBitmap(bmp, glWrap(p.wrapS), glWrap(p.wrapT))
                        .also { if (!bmp.isRecycled) bmp.recycle() }
                }
            } ?: 0
            primGl.add(
                PrimGl(
                    prim = p,
                    posBuf = uploadFloats(p.positions),
                    norBuf = uploadFloats(p.normals),
                    uvBuf = p.uvs?.let { uploadFloats(it) } ?: 0,
                    idxBuf = uploadInts(p.indices),
                    texture = texture,
                )
            )
        }
        uploadedModel = model
        bounds = neo3dBounds(model)
        quadArea = null
    }

    private fun glWrap(wrap: Int) = when (wrap) {
        33071 -> GLES20.GL_CLAMP_TO_EDGE
        33648 -> GLES20.GL_MIRRORED_REPEAT
        else -> GLES20.GL_REPEAT
    }

    private fun uploadBitmap(bmp: Bitmap, wrapS: Int, wrapT: Int): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, wrapS)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, wrapT)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        return ids[0]
    }

    private fun uploadFloats(data: FloatArray): Int {
        val buf: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().put(data)
        buf.position(0)
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size * 4, buf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return ids[0]
    }

    private fun uploadInts(data: IntArray): Int {
        val buf: IntBuffer = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder()).asIntBuffer().put(data)
        buf.position(0)
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, data.size * 4, buf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        return ids[0]
    }

    // -------------------------------------------------------------- shaders

    private fun uniformMatrix(name: String, m: FloatArray) =
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, name), 1, false, m, 0)

    private fun uniform1(name: String, v: Float) =
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, name), v)

    private fun uniform3(name: String, x: Float, y: Float, z: Float) =
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, name), x, y, z)

    private fun uniform4(name: String, v: FloatArray) =
        GLES20.glUniform4f(GLES20.glGetUniformLocation(program, name), v[0], v[1], v[2], v[3])

    private fun buildProgram(): Int {
        val vs = compile(
            GLES20.GL_VERTEX_SHADER, """
            attribute vec3 aPos;
            attribute vec3 aNor;
            attribute vec2 aUv;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            varying vec3 vNor;
            varying vec3 vWorld;
            varying vec2 vUv;
            void main() {
                vec4 world = uModel * vec4(aPos, 1.0);
                vWorld = world.xyz;
                vNor = normalize(mat3(uModel) * aNor);
                vUv = aUv;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
            """.trimIndent()
        )
        val fs = compile(
            GLES20.GL_FRAGMENT_SHADER, """
            precision mediump float;
            varying vec3 vNor;
            varying vec3 vWorld;
            varying vec2 vUv;
            uniform sampler2D uTex;
            uniform float uHasTex;
            uniform vec4 uColor;
            uniform vec3 uEmissive;
            uniform vec3 uLightDir;
            uniform vec3 uCamPos;
            uniform float uMetallic;
            uniform float uRoughness;
            uniform float uCutoff;
            uniform float uUnlit;
            uniform float uAlpha;
            void main() {
                vec4 base = uColor;
                if (uHasTex > 0.5) {
                    // glTF UV origin is the image's top-left, and GLUtils uploads the
                    // bitmap's top row first (v=0), so UVs are used as authored.
                    base *= texture2D(uTex, vUv);
                }
                if (base.a < uCutoff) discard;
                vec3 colour;
                if (uUnlit > 0.5) {
                    colour = base.rgb + uEmissive;
                } else {
                    vec3 n = normalize(vNor);
                    vec3 l = normalize(uLightDir);
                    vec3 v = normalize(uCamPos - vWorld);
                    float diff = max(dot(n, l), 0.0);
                    vec3 h = normalize(l + v);
                    float shininess = mix(90.0, 8.0, clamp(uRoughness, 0.0, 1.0));
                    float spec = pow(max(dot(n, h), 0.0), shininess)
                        * mix(0.18, 0.85, clamp(uMetallic, 0.0, 1.0));
                    float rim = pow(1.0 - max(dot(n, v), 0.0), 3.0) * 0.22;
                    colour = base.rgb * (0.34 + 0.78 * diff) + spec + rim * base.rgb + uEmissive;
                }
                gl_FragColor = vec4(colour, base.a * uAlpha);
            }
            """.trimIndent()
        )
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        val status = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, status, 0)
        return if (status[0] == GLES20.GL_TRUE) p else 0
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        return shader
    }
}
