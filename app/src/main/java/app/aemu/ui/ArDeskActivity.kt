/* Neo 3D, 2026-12-23: "Telefon na biurku AR" — the emulated phone on a real desk. GPL-3.0. */
package app.aemu.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Bundle
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RotateLeft
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import app.aemu.AppPrefs
import app.aemu.R
import app.aemu.core.GuestImage
import app.aemu.core.InputService
import app.aemu.neo3d.GlbModel
import app.aemu.neo3d.Neo3dAssignments
import app.aemu.neo3d.Neo3dFacing
import app.aemu.neo3d.Neo3dFacings
import app.aemu.neo3d.Neo3dLibrary
import app.aemu.neo3d.Neo3dModelCache
import app.aemu.neo3d.Neo3dRenderer
import app.aemu.neo3d.Neo3dScreenArea
import app.aemu.neo3d.Neo3dScreenAreas
import app.aemu.neo3d.hasScreenSurface
import app.aemu.neo3d.neo3dDefaultScreenArea
import app.aemu.neo3d.neo3dFacingHeight
import app.aemu.neo3d.neo3dFrontZ
import app.aemu.neo3d.neo3dQuadUv
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.concurrent.thread
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * The emulated phone standing on a real desk, through ARCore.
 *
 * The same GLB model the device has in Neo 3D (assignment, facing correction
 * and hand-set screen area included) is anchored to a detected horizontal
 * surface on a small virtual stand, and its screen shows the live frame of
 * the running VM — grabbed through the same path VNC/recording use, so no
 * second machine exists. Runs in the :vm process next to [VmActivity];
 * leaving AR only closes this view, the VM keeps running.
 *
 * Honest limits: devices without ARCore (or without Google Play Services
 * for AR) get a clear message, not a fake camera view. When the guest
 * renders through the in-app GPU bridge, frames come from PixelCopy of the
 * VM surface, which may pause while this activity covers it — the last
 * grabbed frame then stays on the model.
 */
open class ArDeskActivity : ComponentActivity() {

    private var session: Session? = null
    private var glView: GLSurfaceView? = null
    private var renderer: ArRenderer? = null

    private var status by mutableStateOf(Status.CHECKING)
    private var hint by mutableStateOf(Hint.SEARCHING)
    private var placed by mutableStateOf(false)

    private enum class Status { CHECKING, NEED_CAMERA, UNSUPPORTED, INSTALL_AR, READY, FAILED }
    private enum class Hint { SEARCHING, TAP_TO_PLACE, PLACED }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val vm = VmHost.vm
        if (vm == null) { finish(); return }
        val img = vm.img
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            AemuTheme(forceDark = true) { ArScreen(img) }
        }
    }

    @Composable
    private fun ArScreen(img: GuestImage) {
        val ctx = LocalContext.current
        val cameraLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            status = if (granted) checkArCore() else Status.NEED_CAMERA
        }
        LaunchedEffect(Unit) {
            status = if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED
            ) checkArCore() else Status.NEED_CAMERA
        }
        Box(Modifier.fillMaxSize()) {
            if (status == Status.READY) {
                AndroidView(
                    factory = { context ->
                        val r = ArRenderer(
                            context = this@ArDeskActivity,
                            img = img,
                            sessionProvider = { session },
                            onHint = { h, p ->
                                runOnUiThread { hint = h; placed = p }
                            },
                        )
                        renderer = r
                        GLSurfaceView(context).apply {
                            glView = this
                            setEGLContextClientVersion(2)
                            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                            preserveEGLContextOnPause = true
                            setRenderer(r)
                            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                            setOnTouchListener { _, e -> r.onTouch(e, width, height) }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                // subtle controls over the camera
                Row(
                    Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalIconButton(onClick = { finish() }) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.close))
                    }
                    if (placed) {
                        FilledTonalIconButton(onClick = { renderer?.rotateBy(-15f) }) {
                            Icon(Icons.Rounded.RotateLeft, stringResource(R.string.neo3d_rotate_left))
                        }
                        FilledTonalIconButton(onClick = { renderer?.rotateBy(15f) }) {
                            Icon(Icons.Rounded.RotateRight, stringResource(R.string.neo3d_rotate_right))
                        }
                    }
                }
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                ) {
                    Text(
                        stringResource(
                            when (hint) {
                                Hint.SEARCHING -> R.string.ar_hint_searching
                                Hint.TAP_TO_PLACE -> R.string.ar_hint_place
                                Hint.PLACED -> R.string.ar_hint_placed
                            }
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            } else {
                val (title, body) = when (status) {
                    Status.CHECKING -> R.string.ar_title to R.string.ar_checking
                    Status.NEED_CAMERA -> R.string.ar_title to R.string.ar_camera_needed
                    Status.UNSUPPORTED -> R.string.ar_title to R.string.ar_unsupported
                    Status.INSTALL_AR -> R.string.ar_title to R.string.ar_install_needed
                    Status.FAILED -> R.string.ar_title to R.string.ar_failed
                    Status.READY -> R.string.ar_title to R.string.ar_checking
                }
                AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text(stringResource(title)) },
                    text = { Text(stringResource(body)) },
                    confirmButton = {
                        when (status) {
                            Status.NEED_CAMERA -> Button(onClick = {
                                cameraLauncher.launch(Manifest.permission.CAMERA)
                            }) { Text(stringResource(R.string.ar_allow_camera)) }
                            Status.INSTALL_AR -> Button(onClick = {
                                runCatching {
                                    ArCoreApk.getInstance().requestInstall(this@ArDeskActivity, true)
                                }
                                status = checkArCore()
                            }) { Text(stringResource(R.string.ar_install)) }
                            else -> Button(onClick = { finish() }) {
                                Text(stringResource(R.string.close))
                            }
                        }
                    },
                    dismissButton = {
                        if (status == Status.NEED_CAMERA || status == Status.INSTALL_AR) {
                            TextButton(onClick = { finish() }) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    },
                )
            }
        }
    }

    private fun checkArCore(): Status {
        val availability = runCatching {
            ArCoreApk.getInstance().checkAvailability(this)
        }.getOrNull() ?: return Status.UNSUPPORTED
        return when {
            availability.isSupported -> {
                if (ensureSession()) Status.READY else Status.FAILED
            }
            availability == ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED -> Status.INSTALL_AR
            availability.isTransient -> Status.CHECKING.also {
                // availability resolves itself; poll briefly on the UI thread
                window.decorView.postDelayed({
                    if (status == Status.CHECKING) status = checkArCore()
                }, 600)
            }
            else -> Status.UNSUPPORTED
        }
    }

    private fun ensureSession(): Boolean {
        if (session != null) return true
        return try {
            val s = Session(this)
            val config = Config(s).apply {
                planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                focusMode = Config.FocusMode.AUTO
                lightEstimationMode = Config.LightEstimationMode.DISABLED
            }
            s.configure(config)
            session = s
            true
        } catch (e: UnavailableException) {
            false
        } catch (e: Exception) {
            false
        }
    }

    override fun onResume() {
        super.onResume()
        if (status == Status.READY || session != null) {
            try {
                session?.resume()
                glView?.onResume()
                renderer?.startFrameGrab()
            } catch (e: CameraNotAvailableException) {
                status = Status.FAILED
            }
        }
    }

    override fun onPause() {
        super.onPause()
        renderer?.stopFrameGrab()
        glView?.onPause()
        session?.pause()
    }

    override fun onDestroy() {
        renderer?.release()
        session?.close()
        session = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ GL

    private inner class ArRenderer(
        private val context: android.content.Context,
        private val img: GuestImage,
        private val sessionProvider: () -> Session?,
        private val onHint: (Hint, Boolean) -> Unit,
    ) : GLSurfaceView.Renderer {

        private val neo = Neo3dRenderer()
        private var model: GlbModel? = null
        private var facing = Neo3dFacing()
        private var screenArea: Neo3dScreenArea? = null
        private var modelHeightUnits = 2.3f
        private var frontZ = 0.1f

        private var cameraTextureId = 0
        private var bgProgram = 0
        private var viewportW = 1
        private var viewportH = 1
        private var displayRotation = 0

        @Volatile private var anchor: Anchor? = null
        @Volatile private var yawDeg = 0f
        @Volatile private var phoneHeightM = 0.16f
        @Volatile private var pendingTap: Pair<Float, Float>? = null
        @Volatile private var pendingMove: Pair<Float, Float>? = null
        @Volatile private var lastHint: Hint? = null
        @Volatile private var lastPlaced = false

        /** Projected screen-quad corners in view pixels, for passing taps to the guest. */
        @Volatile private var projectedQuad: List<Pair<Float, Float>>? = null

        @Volatile private var grabbing = false
        private var grabThread: Thread? = null

        init {
            thread(name = "ar-model") {
                val models = Neo3dLibrary.all(context)
                val resolved = Neo3dAssignments.resolve(
                    models,
                    AppPrefs.neo3dAssignments(context),
                    neo3dIdentity(img),
                    AppPrefs.neo3dModel(context),
                )
                val info = resolved.model
                val parsed = info?.let { runCatching { Neo3dModelCache.get(context, it) }.getOrNull() }
                facing = Neo3dFacings.of(AppPrefs.neo3dFacings(context), img.id, info?.id)
                screenArea = Neo3dScreenAreas.of(AppPrefs.neo3dScreenAreas(context), img.id, info?.id)
                if (parsed != null) {
                    modelHeightUnits = neo3dFacingHeight(parsed, facing)
                    frontZ = neo3dFrontZ(parsed, facing) + 0.012f
                    if (screenArea == null && !parsed.hasScreenSurface()) {
                        // no screen surface and none marked: use the default area
                        // so the live screen still shows on the model
                        screenArea = neo3dDefaultScreenArea(parsed, facing)
                    }
                }
                model = parsed
                neo.model = parsed
                neo.facingYaw = facing.yawDeg
                neo.facingPitch = facing.pitchDeg
                neo.screenArea = screenArea
            }
        }

        fun rotateBy(deg: Float) { yawDeg += deg }

        fun release() {
            stopFrameGrab()
            anchor?.detach()
            anchor = null
        }

        // live guest frames, through the same grabber VNC/recording use
        fun startFrameGrab() {
            if (grabbing) return
            grabbing = true
            grabThread = thread(name = "ar-frame") {
                var px: IntArray? = null
                var flip = false
                val bitmaps = arrayOfNulls<Bitmap>(2)
                while (grabbing) {
                    val grab = VmHost.frameGrabber
                    val w = VmHost.guestWidth
                    val h = VmHost.guestHeight
                    if (grab != null && w > 0 && h > 0) {
                        if (px == null || px.size != w * h) px = IntArray(w * h)
                        val ok = runCatching { grab(px) }.getOrDefault(false)
                        if (ok) {
                            flip = !flip
                            val i = if (flip) 0 else 1
                            val bmp = bitmaps[i]?.takeIf { it.width == w && it.height == h }
                                ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                    .also { bitmaps[i] = it }
                            bmp.setPixels(px, 0, w, 0, 0, w, h)
                            neo.screenBitmap = bmp
                            neo.screenVersion++
                        }
                    }
                    try { Thread.sleep(80) } catch (_: InterruptedException) { break }
                }
            }
        }

        fun stopFrameGrab() {
            grabbing = false
            grabThread?.interrupt()
            grabThread = null
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            neo.initGl()
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            cameraTextureId = ids[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            bgProgram = buildBackgroundProgram()
            sessionProvider()?.setCameraTextureName(cameraTextureId)
        }

        @Suppress("DEPRECATION")
        override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
            viewportW = w.coerceAtLeast(1)
            viewportH = h.coerceAtLeast(1)
            GLES20.glViewport(0, 0, viewportW, viewportH)
            displayRotation =
                (context as? android.app.Activity)?.windowManager?.defaultDisplay?.rotation ?: 0
            sessionProvider()?.setDisplayGeometry(displayRotation, viewportW, viewportH)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            val session = sessionProvider() ?: return
            val frame = try {
                session.update()
            } catch (e: CameraNotAvailableException) {
                return
            }
            drawBackground(frame)
            val camera = frame.camera
            if (camera.trackingState != TrackingState.TRACKING) {
                reportHint(Hint.SEARCHING)
                return
            }
            handlePending(frame)

            val proj = FloatArray(16)
            camera.getProjectionMatrix(proj, 0, 0.05f, 30f)
            val view = FloatArray(16)
            camera.getViewMatrix(view, 0)
            val camPose = camera.pose
            val camPos = floatArrayOf(camPose.tx(), camPose.ty(), camPose.tz())
            val light = floatArrayOf(-0.4f, 0.85f, 0.35f)

            // detected planes, outlined so the user sees the desk being found
            var anyPlane = false
            for (plane in session.getAllTrackables(Plane::class.java)) {
                if (plane.trackingState != TrackingState.TRACKING || plane.subsumedBy != null) continue
                anyPlane = true
                val poly = plane.polygon
                val n = poly.remaining() / 2
                if (n >= 3) {
                    val verts = FloatArray(n * 3)
                    val poseM = FloatArray(16)
                    plane.centerPose.toMatrix(poseM, 0)
                    val tmp = FloatArray(4)
                    for (i in 0 until n) {
                        val x = poly.get(i * 2)
                        val z = poly.get(i * 2 + 1)
                        Matrix.multiplyMV(tmp, 0, poseM, 0, floatArrayOf(x, 0f, z, 1f), 0)
                        verts[i * 3] = tmp[0]; verts[i * 3 + 1] = tmp[1] + 0.002f; verts[i * 3 + 2] = tmp[2]
                    }
                    val mvp = FloatArray(16)
                    Matrix.multiplyMM(mvp, 0, proj, 0, view, 0)
                    neo.drawLineLoop(mvp, verts, floatArrayOf(0.45f, 0.85f, 1f, 0.8f))
                }
            }

            val currentAnchor = anchor
            if (currentAnchor == null) {
                // reticle: the stand ghost where a tap would put the phone
                val hit = planeHit(frame, viewportW / 2f, viewportH / 2f)
                if (hit != null) {
                    reportHint(Hint.TAP_TO_PLACE)
                    drawStandAt(hit.hitPose, proj, view, camPos, light, ghost = true)
                } else {
                    reportHint(if (anyPlane) Hint.TAP_TO_PLACE else Hint.SEARCHING)
                }
                projectedQuad = null
                return
            }
            if (currentAnchor.trackingState != TrackingState.TRACKING) {
                reportHint(Hint.SEARCHING)
                return
            }
            reportHint(Hint.PLACED)
            drawPhone(currentAnchor.pose, proj, view, camPos, light)
        }

        private fun reportHint(h: Hint) {
            val p = anchor != null
            if (h != lastHint || p != lastPlaced) {
                lastHint = h
                lastPlaced = p
                onHint(h, p)
            }
        }

        private fun handlePending(frame: Frame) {
            pendingTap?.let { (x, y) ->
                pendingTap = null
                planeHit(frame, x, y)?.let { hit -> placeAt(hit) }
            }
            pendingMove?.let { (x, y) ->
                pendingMove = null
                val hit = planeHit(frame, x, y) ?: return@let
                val current = anchor ?: return@let
                val a = current.pose
                val h = hit.hitPose
                val dist = hypot(h.tx() - a.tx(), h.tz() - a.tz())
                // the stand holds the phone still; only a real drag re-anchors it
                if (dist > 0.015f) placeAt(hit)
            }
        }

        private fun placeAt(hit: HitResult) {
            val newAnchor = runCatching { hit.createAnchor() }.getOrNull() ?: return
            anchor?.detach()
            anchor = newAnchor
            reportHint(Hint.PLACED)
        }

        private fun planeHit(frame: Frame, x: Float, y: Float): HitResult? =
            frame.hitTest(x, y).firstOrNull { hit ->
                val trackable = hit.trackable
                trackable is Plane &&
                    trackable.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                    trackable.isPoseInPolygon(hit.hitPose)
            }

        private fun standMatrix(pose: Pose): FloatArray {
            val m = FloatArray(16)
            pose.toMatrix(m, 0)
            Matrix.rotateM(m, 0, yawDeg, 0f, 1f, 0f)
            val r = phoneHeightM * 0.42f
            Matrix.scaleM(m, 0, r, STAND_HEIGHT_M, r)
            return m
        }

        private fun drawStandAt(
            pose: Pose, proj: FloatArray, view: FloatArray,
            camPos: FloatArray, light: FloatArray, ghost: Boolean,
        ) {
            val standM = standMatrix(pose)
            val mvp = FloatArray(16)
            val tmp = FloatArray(16)
            Matrix.multiplyMM(tmp, 0, view, 0, standM, 0)
            Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            neo.drawStand(mvp, standM, camPos, light, alpha = if (ghost) 0.45f else 1f)
        }

        private fun drawPhone(
            pose: Pose, proj: FloatArray, view: FloatArray,
            camPos: FloatArray, light: FloatArray,
        ) {
            drawStandAt(pose, proj, view, camPos, light, ghost = false)
            val tilt = -12f // leaning back on the stand, screen toward the user
            val scale = phoneHeightM / modelHeightUnits
            val base = FloatArray(16)
            pose.toMatrix(base, 0)
            Matrix.rotateM(base, 0, yawDeg, 0f, 1f, 0f)
            // bottom of the phone rests on the stand top, centre above it
            val lift = STAND_HEIGHT_M + (phoneHeightM / 2f) * kotlin.math.cos(Math.toRadians(12.0)).toFloat()
            val back = (phoneHeightM / 2f) * kotlin.math.sin(Math.toRadians(12.0)).toFloat()
            Matrix.translateM(base, 0, 0f, lift, -back)
            Matrix.rotateM(base, 0, tilt, 1f, 0f, 0f)
            Matrix.scaleM(base, 0, scale, scale, scale)
            val modelM = FloatArray(16)
            Matrix.multiplyMM(modelM, 0, base, 0, neo.facingMatrix(), 0)
            val mvp = FloatArray(16)
            val quadMvp = FloatArray(16)
            val tmp = FloatArray(16)
            Matrix.multiplyMM(tmp, 0, view, 0, modelM, 0)
            Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)
            Matrix.multiplyMM(tmp, 0, view, 0, base, 0)
            Matrix.multiplyMM(quadMvp, 0, proj, 0, tmp, 0)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            neo.drawScene(mvp, modelM, quadMvp, base, camPos, light)
            projectedQuad = projectQuad(quadMvp)
        }

        /** Screen-quad corners in view pixels, whichever screen source is in use. */
        private fun projectQuad(quadMvp: FloatArray): List<Pair<Float, Float>>? {
            val area = screenArea ?: model?.let { neo3dDefaultScreenArea(it, facing) } ?: return null
            val out = ArrayList<Pair<Float, Float>>(4)
            val tmp = FloatArray(4)
            for (i in 0 until 4) {
                val (x, y) = area.corner(i)
                Matrix.multiplyMV(tmp, 0, quadMvp, 0, floatArrayOf(x, y, frontZ, 1f), 0)
                if (tmp[3] <= 0f) return null
                val nx = tmp[0] / tmp[3]
                val ny = tmp[1] / tmp[3]
                out.add((nx * 0.5f + 0.5f) * viewportW to (0.5f - ny * 0.5f) * viewportH)
            }
            return out
        }

        // -------------------------------------------------------------- touch

        private var downAt = 0L
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private var lastTwist = 0f
        private var lastSpan = 0f

        fun onTouch(e: MotionEvent, w: Int, h: Int): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downAt = e.eventTime
                    downX = e.x; downY = e.y
                    dragging = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (e.pointerCount == 2) {
                        lastTwist = twistAngle(e)
                        lastSpan = span(e)
                        dragging = true // two fingers: rotate/scale, not move
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (e.pointerCount == 2) {
                        val twist = twistAngle(e)
                        var d = twist - lastTwist
                        if (d > 180f) d -= 360f
                        if (d < -180f) d += 360f
                        yawDeg -= d
                        lastTwist = twist
                        val s = span(e)
                        if (lastSpan > 0f && s > 0f) {
                            phoneHeightM = (phoneHeightM * s / lastSpan).coerceIn(0.09f, 0.30f)
                        }
                        lastSpan = s
                    } else if (anchor != null && hypot(e.x - downX, e.y - downY) > 24f) {
                        dragging = true
                        pendingMove = e.x to e.y
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val quick = e.eventTime - downAt < 300
                    val still = hypot(e.x - downX, e.y - downY) < 24f
                    if (quick && still && !dragging) {
                        if (anchor == null) {
                            pendingTap = e.x to e.y
                        } else if (!tapGuest(e.x, e.y)) {
                            // tap elsewhere on the desk: move the phone there
                            pendingMove = e.x to e.y
                        }
                    }
                    dragging = false
                }
            }
            return true
        }

        private fun twistAngle(e: MotionEvent): Float =
            Math.toDegrees(
                atan2(
                    (e.getY(1) - e.getY(0)).toDouble(),
                    (e.getX(1) - e.getX(0)).toDouble(),
                )
            ).toFloat()

        private fun span(e: MotionEvent): Float =
            hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0))

        /** A tap on the model screen goes to the guest, like touching the real phone. */
        private fun tapGuest(x: Float, y: Float): Boolean {
            val quad = projectedQuad ?: return false
            val uv = neo3dQuadUv(quad, x, y) ?: return false
            val vm = VmHost.vm ?: return false
            val gw = VmHost.guestWidth
            val gh = VmHost.guestHeight
            if (gw <= 0 || gh <= 0) return false
            val gx = (uv.first * gw).toInt().coerceIn(0, gw - 1)
            val gy = (uv.second * gh).toInt().coerceIn(0, gh - 1)
            thread(name = "ar-tap") {
                vm.input.touch(listOf(InputService.P(0, gx, gy)), true)
                try { Thread.sleep(90) } catch (_: InterruptedException) { }
                vm.input.touch(emptyList(), true)
            }
            return true
        }

        // -------------------------------------------------------------- camera background

        private fun drawBackground(frame: Frame) {
            if (bgProgram == 0) return
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthMask(false)
            GLES20.glUseProgram(bgProgram)
            // full-screen quad, uvs remapped by ARCore for the display rotation
            val quad = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
            val uvs = floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f)
            val uvBuffer = floatBuffer(uvs)
            frame.transformDisplayUvCoords(uvBuffer, uvBuffer)
            val posBuf = floatBuffer(quad)
            val aPos = GLES20.glGetAttribLocation(bgProgram, "aPos")
            val aUv = GLES20.glGetAttribLocation(bgProgram, "aUv")
            GLES20.glEnableVertexAttribArray(aPos)
            GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, posBuf)
            GLES20.glEnableVertexAttribArray(aUv)
            GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 0, uvBuffer)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(bgProgram, "uTex"), 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(aPos)
            GLES20.glDisableVertexAttribArray(aUv)
            GLES20.glDepthMask(true)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        }

        private fun floatBuffer(data: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder())
                .asFloatBuffer().apply { put(data); position(0) }

        private fun buildBackgroundProgram(): Int {
            fun compile(type: Int, src: String): Int {
                val shader = GLES20.glCreateShader(type)
                GLES20.glShaderSource(shader, src)
                GLES20.glCompileShader(shader)
                return shader
            }
            val vs = compile(
                GLES20.GL_VERTEX_SHADER, """
                attribute vec2 aPos;
                attribute vec2 aUv;
                varying vec2 vUv;
                void main() { vUv = aUv; gl_Position = vec4(aPos, 0.0, 1.0); }
                """.trimIndent()
            )
            val fs = compile(
                GLES20.GL_FRAGMENT_SHADER, """
                #extension GL_OES_EGL_image_external : require
                precision mediump float;
                varying vec2 vUv;
                uniform samplerExternalOES uTex;
                void main() { gl_FragColor = texture2D(uTex, vUv); }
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
    }

    companion object {
        private const val STAND_HEIGHT_M = 0.008f
    }
}

/** AR desk in VM slot processes 2..4 (same process as that slot's VmActivity). */
class ArDeskActivity2 : ArDeskActivity()
class ArDeskActivity3 : ArDeskActivity()
class ArDeskActivity4 : ArDeskActivity()
