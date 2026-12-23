/* Neo 3D, 2026-12-22: firmware library with real GLB phone models. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.opengl.GLSurfaceView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.RotateLeft
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.aemu.AppPrefs
import app.aemu.R
import app.aemu.core.GuestImage
import app.aemu.neo3d.GlbModel
import app.aemu.core.ImageStore
import app.aemu.neo3d.Neo3dAssignmentSource
import app.aemu.neo3d.Neo3dAssignments
import app.aemu.neo3d.Neo3dFacing
import app.aemu.neo3d.Neo3dFacings
import app.aemu.neo3d.Neo3dDeviceIdentity
import app.aemu.neo3d.Neo3dLibrary
import app.aemu.neo3d.Neo3dResolvedModel
import app.aemu.neo3d.Neo3dModelCache
import app.aemu.neo3d.Neo3dModelInfo
import app.aemu.neo3d.Neo3dRenderer
import app.aemu.neo3d.Neo3dScreenArea
import app.aemu.neo3d.Neo3dScreenAreas
import app.aemu.neo3d.Neo3dStage
import app.aemu.neo3d.neo3dDefaultScreenArea
import app.aemu.neo3d.neo3dFrontZ
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Neo 3D: the same carousel as the 3D library (swipe, tilt, tap to flip, details
 * and actions below), but every device stands there as its own real 3D phone
 * model. Which model a device gets is resolved per device: a hand-picked
 * assignment wins, otherwise the model recognised from the firmware identity
 * (brand/model/name), otherwise the library default. Assignments persist in
 * AppPrefs, so each device keeps its model and its own last-screen preview
 * across restarts, and changing one device never touches the others.
 * The existing 3D layout is untouched and stays a separate choice.
 */
internal fun neo3dIdentity(img: GuestImage): Neo3dDeviceIdentity =
    Neo3dDeviceIdentity(img.id, img.name, img.brand, img.model, img.sourceName)

@Composable
internal fun LibraryNeo3D(
    images: List<GuestImage>,
    activeVmId: String?,
    baseNameOf: (GuestImage) -> String?,
    onStart: (GuestImage, Boolean) -> Unit,
    onSettings: (GuestImage) -> Unit,
    onRename: (GuestImage) -> Unit,
    onDelete: (GuestImage) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val models = remember(reload) { Neo3dLibrary.all(ctx) }
    var defaultId by remember { mutableStateOf(AppPrefs.neo3dModel(ctx)) }
    var assignments by remember { mutableStateOf(AppPrefs.neo3dAssignments(ctx)) }
    var currentId by remember { mutableStateOf<String?>(null) }
    var facings by remember { mutableStateOf(AppPrefs.neo3dFacings(ctx)) }
    var screenAreas by remember { mutableStateOf(AppPrefs.neo3dScreenAreas(ctx)) }

    val resolved = remember(models, assignments, defaultId, images) {
        images.associate { img ->
            img.id to Neo3dAssignments.resolve(models, assignments, neo3dIdentity(img), defaultId)
        }
    }
    val current = images.firstOrNull { it.id == currentId } ?: images.firstOrNull()
    val currentResolved = current?.let { resolved[it.id] }
    val defaultModel = models.firstOrNull { it.id == defaultId } ?: models.firstOrNull()

    // Parse every model the carousel needs off the main thread (cached per id);
    // a broken model shows an error on its page instead of pretending to render.
    val neededIds = (resolved.values.mapNotNull { it.model?.id } + listOfNotNull(defaultModel?.id))
        .distinct()
    val parsed by produceState<Map<String, Result<GlbModel>>>(emptyMap(), neededIds, reload) {
        value = withContext(Dispatchers.IO) {
            neededIds.mapNotNull { id ->
                models.firstOrNull { it.id == id }
                    ?.let { info -> id to runCatching { Neo3dModelCache.get(ctx, info) } }
            }.toMap()
        }
    }

    Column(Modifier.fillMaxWidth()) {
        if (images.isEmpty()) {
            NeoStage(
                defaultModel?.let { parsed[it.id]?.getOrNull() },
                defaultModel?.let { parsed[it.id]?.exceptionOrNull()?.message },
                screen = null, rotationY = -18f, rotationX = 4f,
                scale = 1f, alpha = 1f, glow = MaterialTheme.colorScheme.primary, onTap = null,
            )
            Text(
                stringResource(R.string.neo3d_empty_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        } else {
            NeoCarousel(
                images, activeVmId, baseNameOf, resolved, parsed, facings, screenAreas,
                onCurrent = { currentId = it },
                onStart, onSettings, onRename, onDelete,
                settingsButton = { img ->
                    DeviceContextMenuButton(img, onSettings) { reloadModels ->
                        assignments = AppPrefs.neo3dAssignments(ctx)
                        defaultId = AppPrefs.neo3dModel(ctx)
                        facings = AppPrefs.neo3dFacings(ctx)
                        screenAreas = AppPrefs.neo3dScreenAreas(ctx)
                        if (reloadModels) reload++
                    }
                },
            )
        }
    }
}

@Composable
private fun NeoCarousel(
    images: List<GuestImage>,
    activeVmId: String?,
    baseNameOf: (GuestImage) -> String?,
    resolved: Map<String, Neo3dResolvedModel>,
    parsed: Map<String, Result<GlbModel>>,
    facings: Map<String, Neo3dFacing>,
    screenAreas: Map<String, Neo3dScreenArea>,
    onCurrent: (String) -> Unit,
    onStart: (GuestImage, Boolean) -> Unit,
    onSettings: (GuestImage) -> Unit,
    onRename: (GuestImage) -> Unit,
    onDelete: (GuestImage) -> Unit,
    settingsButton: @Composable (GuestImage) -> Unit,
) {
    val ctx = LocalContext.current
    val motion = remember { animationsOn(ctx) }
    val latest by rememberUpdatedState(images)
    val pager = rememberPagerState { latest.size }
    val tilt = rememberDeviceTilt(motion)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val refresh = rememberResumeCount()
    val flipped = remember { mutableStateMapOf<String, Boolean>() }
    val launch = remember { Animatable(0f) }
    var launching by remember { mutableIntStateOf(-1) }
    val entrance = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (motion) entrance.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessLow))
    }
    LaunchedEffect(images.size) {
        if (pager.currentPage > images.lastIndex) pager.scrollToPage(images.lastIndex)
        launching = -1
        flipped.keys.retainAll(images.map { it.id }.toSet())
    }
    LaunchedEffect(pager.settledPage) {
        if (motion) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        images.getOrNull(pager.settledPage)?.let { onCurrent(it.id) }
    }
    LaunchedEffect(images.firstOrNull()?.id) {
        images.firstOrNull()?.let { onCurrent(it.id) }
    }

    val current = images.getOrNull(pager.currentPage) ?: images.first()
    val glow by animateColorAsState(neoSkinColors(current).first(), tween(if (motion) 500 else 0), label = "ambient")

    fun start(img: GuestImage, lowPower: Boolean) {
        if (!motion) { onStart(img, lowPower); return }
        scope.launch {
            launching = images.indexOf(img)
            launch.snapTo(0f)
            launch.animateTo(1f, tween(260))
            onStart(img, lowPower)
            launch.snapTo(0f)
            launching = -1
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stageW = (maxWidth * 0.72f).coerceAtMost(320.dp)
        val side = (maxWidth - stageW) / 2
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth()) {
                Canvas(Modifier.matchParentSize()) {
                    val c = Offset(size.width / 2 + tilt.y * 6f, size.height * 0.42f - tilt.x * 6f)
                    drawCircle(
                        Brush.radialGradient(
                            listOf(glow.copy(alpha = 0.45f), glow.copy(alpha = 0.12f), Color.Transparent),
                            center = c, radius = size.width * 0.62f,
                        ),
                        radius = size.width * 0.62f, center = c,
                    )
                }
                HorizontalPager(
                    state = pager,
                    contentPadding = PaddingValues(horizontal = side),
                    pageSpacing = 4.dp,
                    beyondViewportPageCount = 1,
                    key = { latest.getOrNull(it)?.id ?: "page-$it" },
                    modifier = Modifier.fillMaxWidth(),
                ) { page ->
                    val img = latest.getOrNull(page) ?: return@HorizontalPager
                    val offset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(-1.5f, 1.5f)
                    val front = 1f - abs(offset).coerceAtMost(1f)
                    val isFlipped = flipped[img.id] == true
                    val flip by animateFloatAsState(
                        if (isFlipped) 180f else 0f,
                        if (motion) spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow) else tween(0),
                        label = "flip",
                    )
                    val zoom = if (page == launching) launch.value else 0f
                    val rise = (entrance.value * 1.25f - abs(page - pager.currentPage) * 0.12f).coerceIn(0f, 1f)
                    val thumb = rememberThumbnail(img, refresh)
                    val screen = remember(img.id, thumb) {
                        thumb?.asAndroidBitmap() ?: styledScreenBitmap(img)
                    }
                    val pageModel = resolved[img.id]?.model
                    val facing = Neo3dFacings.of(facings, img.id, pageModel?.id)
                    val screenArea = Neo3dScreenAreas.of(screenAreas, img.id, pageModel?.id)
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        NeoStage(
                            model = pageModel?.let { parsed[it.id]?.getOrNull() },
                            modelError = pageModel?.let { parsed[it.id]?.exceptionOrNull()?.message },
                            screen = screen,
                            rotationY = offset * 38f + tilt.y * front + flip,
                            rotationX = tilt.x * front,
                            facing = facing,
                            screenArea = screenArea,
                            scale = (0.78f + 0.22f * front) * (1f + 0.25f * zoom),
                            alpha = (0.45f + 0.55f * front) * (1f - zoom * 0.6f) * rise,
                            glow = glow,
                            widthDp = stageW,
                            onTap = if (front > 0.9f) ({ flipped[img.id] = !isFlipped }) else null,
                        )
                    }
                }
            }
            PageDots(images.size, pager.currentPage)
            Details(current, current.id == activeVmId, baseNameOf(current), ::start, onSettings, onRename, onDelete, settingsButton)
        }
    }
}

/** One phone on its stage: the GLB model in a GLSurfaceView over a soft shadow. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NeoStage(
    model: GlbModel?,
    modelError: String?,
    screen: Bitmap?,
    rotationY: Float,
    rotationX: Float,
    facing: Neo3dFacing = Neo3dFacing(),
    screenArea: Neo3dScreenArea? = null,
    scale: Float,
    alpha: Float,
    glow: Color,
    widthDp: androidx.compose.ui.unit.Dp = 320.dp,
    onTap: (() -> Unit)?,
) {
    val heightDp = widthDp * 1.42f
    Box(Modifier.size(widthDp, heightDp), contentAlignment = Alignment.Center) {
        // contact shadow under the phone
        Canvas(Modifier.fillMaxWidth().height(36.dp).align(Alignment.BottomCenter)) {
            drawOval(
                Brush.radialGradient(
                    listOf(Color(0x66000000), Color.Transparent),
                    center = Offset(size.width / 2, size.height / 2),
                    radius = size.width * 0.42f,
                ),
                topLeft = Offset(size.width * 0.08f, 0f),
                size = androidx.compose.ui.geometry.Size(size.width * 0.84f, size.height),
            )
        }
        if (modelError != null) {
            Text(
                stringResource(R.string.neo3d_model_error, modelError),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(24.dp),
            )
        } else {
            val renderer = remember { Neo3dRenderer() }
            val owner = LocalLifecycleOwner.current
            var glView by remember { mutableStateOf<GLSurfaceView?>(null) }
            AndroidView(
                factory = { context ->
                    GLSurfaceView(context).apply {
                        glView = this
                        setEGLContextClientVersion(2)
                        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                        holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
                        setZOrderOnTop(true)
                        preserveEGLContextOnPause = true
                        setRenderer(renderer)
                        renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                    }
                },
                update = { view ->
                    renderer.model = model
                    renderer.screenBitmap = screen
                    renderer.rotationY = rotationY
                    renderer.rotationX = rotationX
                    renderer.facingYaw = facing.yawDeg
                    renderer.facingPitch = facing.pitchDeg
                    renderer.screenArea = screenArea
                    renderer.scale = scale
                    renderer.alpha = alpha
                    view.alpha = alpha
                },
                modifier = Modifier.fillMaxSize(),
            )
            DisposableEffect(owner, glView) {
                // keep the GL view in step with the activity lifecycle
                val obs = LifecycleEventObserver { _, e ->
                    when (e) {
                        Lifecycle.Event.ON_PAUSE -> glView?.onPause()
                        Lifecycle.Event.ON_RESUME -> glView?.onResume()
                        else -> Unit
                    }
                }
                owner.lifecycle.addObserver(obs)
                onDispose { owner.lifecycle.removeObserver(obs) }
            }
            if (model == null) {
                Text(
                    stringResource(R.string.neo3d_loading_model),
                    style = MaterialTheme.typography.bodyMedium,
                    color = glow,
                )
            }
        }
        if (onTap != null) {
            Box(
                Modifier.fillMaxSize().combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.lib3d_show_back),
                    onClick = onTap,
                )
            )
        }
    }
}

/**
 * The device-settings button as a context menu (2026-12-23): the same device
 * settings as before, plus "Change 3D Model" (the picker that used to sit
 * under the Neo 3D carousel — moved here, not duplicated) and "Fix model
 * facing". Shown in every layout, not only Neo 3D, so a model can be fixed
 * without switching layouts first.
 */
@Composable
internal fun DeviceContextMenuButton(
    img: GuestImage,
    onSettings: (GuestImage) -> Unit,
    onChanged: (reloadModels: Boolean) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var showFacing by remember { mutableStateOf(false) }
    var showScreenArea by remember { mutableStateOf(false) }
    Box {
        FilledTonalIconButton(onClick = { menu = true }) {
            Icon(Icons.Rounded.Tune, stringResource(R.string.device_menu))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.device_settings)) },
                leadingIcon = { Icon(Icons.Rounded.Tune, null) },
                onClick = { menu = false; onSettings(img) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.neo3d_change_model)) },
                leadingIcon = { Icon(Icons.Rounded.PhoneAndroid, null) },
                onClick = { menu = false; showPicker = true },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.neo3d_fix_facing)) },
                leadingIcon = { Icon(Icons.Rounded.ScreenRotation, null) },
                onClick = { menu = false; showFacing = true },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.neo3d_screen_area)) },
                leadingIcon = { Icon(Icons.Rounded.CropFree, null) },
                onClick = { menu = false; showScreenArea = true },
            )
        }
    }
    DeviceModelDialogs(
        img = img,
        showPicker = showPicker,
        showFacing = showFacing,
        showScreenArea = showScreenArea,
        onDismissPicker = { showPicker = false },
        onDismissFacing = { showFacing = false },
        onDismissScreenArea = { showScreenArea = false },
        onChanged = onChanged,
    )
}

/**
 * "Change 3D Model" and "Fix model facing" for one device, shared by the
 * context menu in the carousels, the classic list and the grid cards.
 * [onChanged] fires after any saved change; its flag asks the caller to
 * reload the model library (import/delete).
 */
@Composable
internal fun DeviceModelDialogs(
    img: GuestImage,
    showPicker: Boolean,
    showFacing: Boolean,
    showScreenArea: Boolean = false,
    onDismissPicker: () -> Unit,
    onDismissFacing: () -> Unit,
    onDismissScreenArea: () -> Unit = {},
    onChanged: (reloadModels: Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val models = remember(reload, showPicker, showFacing, showScreenArea) { Neo3dLibrary.all(ctx) }
    var assignments by remember(showPicker, showFacing, showScreenArea) {
        mutableStateOf(AppPrefs.neo3dAssignments(ctx))
    }
    var defaultId by remember(showPicker, showFacing, showScreenArea) { mutableStateOf(AppPrefs.neo3dModel(ctx)) }
    var deleteModel by remember { mutableStateOf<Neo3dModelInfo?>(null) }
    val resolved = remember(models, assignments, defaultId, img.id) {
        Neo3dAssignments.resolve(models, assignments, neo3dIdentity(img), defaultId)
    }
    val defaultModel = models.firstOrNull { it.id == defaultId } ?: models.firstOrNull()

    val importFailed = stringResource(R.string.neo3d_import_failed)
    val imported = stringResource(R.string.neo3d_imported)
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Neo3dLibrary.import(ctx, uri) } }
                .onSuccess { info ->
                    // an imported model goes to this device straight away
                    AppPrefs.setNeo3dAssignment(ctx, img.id, info.id)
                    assignments = AppPrefs.neo3dAssignments(ctx)
                    reload++
                    onChanged(true)
                    Toast.makeText(ctx, imported, Toast.LENGTH_SHORT).show()
                }
                .onFailure { e ->
                    Toast.makeText(ctx, importFailed + " " + (e.message ?: ""), Toast.LENGTH_LONG).show()
                }
        }
    }

    if (showPicker) {
        AlertDialog(
            onDismissRequest = onDismissPicker,
            title = { Text(stringResource(R.string.neo3d_change_model)) },
            text = {
                ModelPicker(
                    models = models,
                    device = img,
                    resolved = resolved,
                    defaultModel = defaultModel,
                    onSelectAuto = {
                        AppPrefs.setNeo3dAssignment(ctx, img.id, null)
                        assignments = AppPrefs.neo3dAssignments(ctx)
                        onChanged(false)
                        onDismissPicker()
                    },
                    onSelect = { info ->
                        AppPrefs.setNeo3dAssignment(ctx, img.id, info.id)
                        assignments = AppPrefs.neo3dAssignments(ctx)
                        onChanged(false)
                        onDismissPicker()
                    },
                    onImport = { pickModel.launch(arrayOf("*/*")) },
                    onDelete = { deleteModel = it },
                )
            },
            confirmButton = {
                TextButton(onClick = onDismissPicker) { Text(stringResource(R.string.close)) }
            },
        )
    }

    if (showScreenArea) {
        ScreenAreaDialog(
            img = img,
            modelInfo = resolved.model,
            onDismiss = onDismissScreenArea,
            onSaved = {
                onChanged(false)
                onDismissScreenArea()
            },
        )
    }

    if (showFacing) {
        FixModelFacingDialog(
            img = img,
            modelInfo = resolved.model,
            onDismiss = onDismissFacing,
            onSaved = {
                onChanged(false)
                onDismissFacing()
            },
        )
    }

    deleteModel?.let { info ->
        AlertDialog(
            onDismissRequest = { deleteModel = null },
            icon = { Icon(Icons.Rounded.Delete, null) },
            title = { Text(stringResource(R.string.neo3d_delete_model, info.name)) },
            text = { Text(stringResource(R.string.neo3d_delete_model_text)) },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { Neo3dLibrary.delete(ctx, info) }
                        // no dangling assignments or facing corrections
                        AppPrefs.clearNeo3dAssignmentsFor(ctx, info.id)
                        AppPrefs.clearNeo3dFacingsFor(ctx, info.id)
                        AppPrefs.clearNeo3dScreenAreasFor(ctx, info.id)
                        assignments = AppPrefs.neo3dAssignments(ctx)
                        if (defaultId == info.id) {
                            defaultId = ""
                            AppPrefs.setNeo3dModel(ctx, "")
                        }
                        reload++
                        onChanged(true)
                    }
                    deleteModel = null
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteModel = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/**
 * "Fix model facing": drag to rotate this device's model until it faces the
 * viewer, then confirm or cancel. The correction is saved per device+model
 * (see Neo3dFacings); cancelling discards the draft and saves nothing.
 */
@Composable
private fun FixModelFacingDialog(
    img: GuestImage,
    modelInfo: Neo3dModelInfo?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val ctx = LocalContext.current
    val saved = remember(img.id, modelInfo?.id) {
        Neo3dFacings.of(AppPrefs.neo3dFacings(ctx), img.id, modelInfo?.id)
    }
    var draft by remember(img.id, modelInfo?.id) { mutableStateOf(saved) }
    val parsed by produceState<Result<GlbModel>?>(null, modelInfo?.id) {
        value = modelInfo?.let { info ->
            withContext(Dispatchers.IO) { runCatching { Neo3dModelCache.get(ctx, info) } }
        }
    }
    val screen = remember(img.id) { styledScreenBitmap(img) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.neo3d_fix_facing)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.neo3d_fix_facing_hint, img.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(
                    Modifier.pointerInput(img.id, modelInfo?.id) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            draft = Neo3dFacing(
                                yawDeg = draft.yawDeg + drag.x * 0.4f,
                                pitchDeg = (draft.pitchDeg + drag.y * 0.4f).coerceIn(-90f, 90f),
                            ).normalized()
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    NeoStage(
                        model = parsed?.getOrNull(),
                        modelError = parsed?.exceptionOrNull()?.message,
                        screen = screen,
                        rotationY = 0f,
                        rotationX = 0f,
                        facing = draft,
                        scale = 1f, alpha = 1f,
                        glow = MaterialTheme.colorScheme.primary,
                        widthDp = 230.dp,
                        onTap = null,
                    )
                }
                Text(
                    stringResource(
                        R.string.neo3d_facing_degrees,
                        draft.yawDeg.toInt(), draft.pitchDeg.toInt(),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    FilledTonalIconButton(onClick = {
                        draft = draft.copy(yawDeg = draft.yawDeg - 90f).normalized()
                    }) { Icon(Icons.Rounded.RotateLeft, stringResource(R.string.neo3d_rotate_left)) }
                    FilledTonalIconButton(onClick = {
                        draft = draft.copy(yawDeg = draft.yawDeg + 90f).normalized()
                    }) { Icon(Icons.Rounded.RotateRight, stringResource(R.string.neo3d_rotate_right)) }
                    TextButton(onClick = { draft = Neo3dFacing() }) {
                        Text(stringResource(R.string.neo3d_facing_reset))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = modelInfo != null,
                onClick = {
                    modelInfo?.let { AppPrefs.setNeo3dFacing(ctx, img.id, it.id, draft) }
                    onSaved()
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}


/**
 * "Ustaw obszar ekranu": mark where the firmware screen sits on this device's
 * model, for GLB models without a screen surface of their own. The model is
 * shown with its facing correction; drag the four corners onto the real
 * display and the preview screen follows live. Saved per device+model;
 * cancel saves nothing, reset removes the hand-set area (back to the model's
 * own screen surface, if it has one).
 */
@Composable
private fun ScreenAreaDialog(
    img: GuestImage,
    modelInfo: Neo3dModelInfo?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val ctx = LocalContext.current
    val facing = remember(img.id, modelInfo?.id) {
        Neo3dFacings.of(AppPrefs.neo3dFacings(ctx), img.id, modelInfo?.id)
    }
    val saved = remember(img.id, modelInfo?.id) {
        Neo3dScreenAreas.of(AppPrefs.neo3dScreenAreas(ctx), img.id, modelInfo?.id)
    }
    val parsed by produceState<Result<GlbModel>?>(null, modelInfo?.id) {
        value = modelInfo?.let { info ->
            withContext(Dispatchers.IO) { runCatching { Neo3dModelCache.get(ctx, info) } }
        }
    }
    val model = parsed?.getOrNull()
    var draft by remember(img.id, modelInfo?.id) { mutableStateOf(saved) }
    LaunchedEffect(model) {
        if (draft == null && model != null) draft = neo3dDefaultScreenArea(model, facing)
    }
    val screen = remember(img.id) { styledScreenBitmap(img) }
    val stageW = 260.dp
    val stageH = stageW * 1.42f
    val aspect = 1f / 1.42f
    val frontZ = remember(model, facing) { model?.let { neo3dFrontZ(it, facing) + 0.012f } ?: 0.1f }
    val accent = MaterialTheme.colorScheme.primary
    val latestDraft by rememberUpdatedState(draft)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.neo3d_screen_area)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.neo3d_screen_area_hint, img.name),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(Modifier.size(stageW, stageH), contentAlignment = Alignment.Center) {
                    NeoStage(
                        model = model,
                        modelError = parsed?.exceptionOrNull()?.message,
                        screen = screen,
                        rotationY = 0f,
                        rotationX = 0f,
                        facing = facing,
                        screenArea = draft,
                        scale = 1f, alpha = 1f,
                        glow = accent,
                        widthDp = stageW,
                        onTap = null,
                    )
                    val area = draft
                    if (area != null && model != null) {
                        Canvas(
                            Modifier.size(stageW, stageH)
                                .pointerInput(img.id, modelInfo?.id, frontZ) {
                                    var corner = -1
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            val current = latestDraft ?: area
                                            val pts = (0 until 4).map { i ->
                                                val (x, y) = current.corner(i)
                                                val (u, v) = Neo3dStage.toStage(x, y, aspect, frontZ)
                                                Offset(u * size.width, v * size.height)
                                            }
                                            corner = pts.indices.minByOrNull {
                                                (pts[it] - offset).getDistance()
                                            } ?: -1
                                            if (corner >= 0 &&
                                                (pts[corner] - offset).getDistance() > 72.dp.toPx()
                                            ) corner = -1
                                        },
                                        onDrag = { change, _ ->
                                            if (corner >= 0) {
                                                change.consume()
                                                val u = (change.position.x / size.width).coerceIn(0f, 1f)
                                                val v = (change.position.y / size.height).coerceIn(0f, 1f)
                                                val (x, y) = Neo3dStage.toFacing(u, v, aspect, frontZ)
                                                draft = (latestDraft ?: area).withCorner(corner, x, y)
                                            }
                                        },
                                    )
                                }
                        ) {
                            val pts = (0 until 4).map { i ->
                                val (x, y) = area.corner(i)
                                val (u, v) = Neo3dStage.toStage(x, y, aspect, frontZ)
                                Offset(u * size.width, v * size.height)
                            }
                            for (i in 0 until 4) {
                                drawLine(accent, pts[i], pts[(i + 1) % 4], strokeWidth = 2.5f)
                            }
                            for (pt in pts) {
                                drawCircle(accent, radius = 11f, center = pt)
                                drawCircle(Color.White, radius = 5f, center = pt)
                            }
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    TextButton(
                        enabled = modelInfo != null,
                        onClick = {
                            // reset removes the hand-set area entirely
                            modelInfo?.let { AppPrefs.setNeo3dScreenArea(ctx, img.id, it.id, null) }
                            onSaved()
                        },
                    ) { Text(stringResource(R.string.neo3d_facing_reset)) }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = modelInfo != null && draft != null,
                onClick = {
                    val info = modelInfo
                    val area = draft
                    if (info != null && area != null) {
                        AppPrefs.setNeo3dScreenArea(ctx, img.id, info.id, area)
                    }
                    onSaved()
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * Model choice for the device on stage: "Automatic" (recognised from the
 * firmware, else the library default) plus every library model. Picking a
 * model assigns it to this device only; with no device yet it sets the
 * library default instead.
 */
@Composable
private fun ModelPicker(
    models: List<Neo3dModelInfo>,
    device: GuestImage?,
    resolved: Neo3dResolvedModel?,
    defaultModel: Neo3dModelInfo?,
    onSelectAuto: () -> Unit,
    onSelect: (Neo3dModelInfo) -> Unit,
    onImport: () -> Unit,
    onDelete: (Neo3dModelInfo) -> Unit,
) {
    val ctx = LocalContext.current
    val shown = if (device != null) resolved?.model else defaultModel
    val autoSelected = device == null || resolved?.source != Neo3dAssignmentSource.MANUAL
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (device != null) stringResource(R.string.neo3d_model_for, device.name)
                    else stringResource(R.string.neo3d_model_library),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (device != null && resolved != null) {
                    Text(
                        when (resolved.source) {
                            Neo3dAssignmentSource.MANUAL ->
                                stringResource(R.string.neo3d_source_manual, shown?.name ?: "")
                            Neo3dAssignmentSource.RECOGNIZED ->
                                stringResource(R.string.neo3d_source_recognized, shown?.name ?: "")
                            Neo3dAssignmentSource.DEFAULT ->
                                stringResource(R.string.neo3d_source_default, shown?.name ?: "")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (shown != null && !shown.builtin) {
                IconButton(onClick = { onDelete(shown) }) {
                    Icon(Icons.Rounded.Delete, stringResource(R.string.neo3d_delete_model, shown.name))
                }
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
        ) {
            if (device != null) {
                item {
                    ModelCard(
                        title = stringResource(R.string.neo3d_auto),
                        subtitle = resolved?.recognized?.name
                            ?: stringResource(R.string.neo3d_auto_default),
                        selected = autoSelected,
                        onClick = onSelectAuto,
                    ) {
                        Box(Modifier.height(72.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(36.dp))
                        }
                    }
                }
            }
            items(models, key = { it.id }) { info ->
                val preview = remember(info.id) { Neo3dLibrary.previewBitmap(ctx, info) }
                ModelCard(
                    title = info.name,
                    subtitle = info.manufacturer.ifBlank {
                        stringResource(if (info.builtin) R.string.neo3d_builtin else R.string.neo3d_imported_model)
                    },
                    selected = !autoSelected && info.id == shown?.id ||
                        device == null && info.id == shown?.id,
                    onClick = { onSelect(info) },
                ) {
                    if (preview != null) {
                        Image(
                            preview.asImageBitmap(), null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.height(72.dp),
                        )
                    } else {
                        Icon(
                            Icons.Rounded.PhoneAndroid, null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.height(72.dp).size(44.dp),
                        )
                    }
                }
            }
            item {
                ModelCard(
                    title = stringResource(R.string.neo3d_import_model),
                    subtitle = ".glb",
                    selected = false,
                    onClick = onImport,
                ) {
                    Box(Modifier.height(72.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(36.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun ModelCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(84.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainer
            )
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(16.dp),
            )
            .clickable { onClick() }
            .padding(vertical = 8.dp, horizontal = 4.dp),
    ) {
        content()
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The model library as its own screen, opened from Settings -> Appearance
 * next to the layout choice: every built-in and imported model, import,
 * delete for imported ones, and which devices each model is assigned to or
 * recognised for.
 */
@Composable
internal fun Neo3dModelLibraryDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    val models = remember(reload) { Neo3dLibrary.all(ctx) }
    var assignments by remember { mutableStateOf(AppPrefs.neo3dAssignments(ctx)) }
    val defaultId = remember(reload) { AppPrefs.neo3dModel(ctx) }
    var deleteModel by remember { mutableStateOf<Neo3dModelInfo?>(null) }
    val devices by produceState<List<GuestImage>>(emptyList(), reload) {
        value = withContext(Dispatchers.IO) { ImageStore.list(ctx) }
    }

    val importFailed = stringResource(R.string.neo3d_import_failed)
    val imported = stringResource(R.string.neo3d_imported)
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Neo3dLibrary.import(ctx, uri) } }
                .onSuccess {
                    reload++
                    Toast.makeText(ctx, imported, Toast.LENGTH_SHORT).show()
                }
                .onFailure { e ->
                    Toast.makeText(ctx, importFailed + " " + (e.message ?: ""), Toast.LENGTH_LONG).show()
                }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.neo3d_model_library)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.neo3d_library_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(Modifier.height(420.dp).padding(top = 8.dp)) {
                    items(models, key = { it.id }) { info ->
                        val assignedTo = devices.filter { assignments[it.id] == info.id }
                        val recognisedFor = devices.filter { img ->
                            assignments[img.id] == null &&
                                Neo3dAssignments.resolve(models, assignments, neo3dIdentity(img), defaultId)
                                    .recognized?.id == info.id
                        }
                        val preview = remember(info.id) { Neo3dLibrary.previewBitmap(ctx, info) }
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (preview != null) {
                                Image(
                                    preview.asImageBitmap(), null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.size(44.dp),
                                )
                            } else {
                                Icon(
                                    Icons.Rounded.PhoneAndroid, null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(44.dp),
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    listOf(info.manufacturer, info.name).filter { it.isNotBlank() }
                                        .joinToString(" "),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    when {
                                        assignedTo.isNotEmpty() -> stringResource(
                                            R.string.neo3d_assigned_to,
                                            assignedTo.joinToString { it.name },
                                        )
                                        recognisedFor.isNotEmpty() -> stringResource(
                                            R.string.neo3d_recognised_for,
                                            recognisedFor.joinToString { it.name },
                                        )
                                        info.recognize.isNotEmpty() -> stringResource(
                                            R.string.neo3d_recognises,
                                            info.recognize.joinToString(),
                                        )
                                        info.builtin -> stringResource(R.string.neo3d_builtin)
                                        else -> stringResource(R.string.neo3d_imported_model)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (info.credit.isNotBlank()) {
                                    Text(
                                        info.credit,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (!info.builtin) {
                                IconButton(onClick = { deleteModel = info }) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        stringResource(R.string.neo3d_delete_model, info.name),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { pickModel.launch(arrayOf("*/*")) }) {
                Text(stringResource(R.string.neo3d_import_model))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )

    deleteModel?.let { info ->
        AlertDialog(
            onDismissRequest = { deleteModel = null },
            icon = { Icon(Icons.Rounded.Delete, null) },
            title = { Text(stringResource(R.string.neo3d_delete_model, info.name)) },
            text = { Text(stringResource(R.string.neo3d_delete_model_text)) },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { Neo3dLibrary.delete(ctx, info) }
                        AppPrefs.clearNeo3dAssignmentsFor(ctx, info.id)
                        AppPrefs.clearNeo3dFacingsFor(ctx, info.id)
                        assignments = AppPrefs.neo3dAssignments(ctx)
                        if (AppPrefs.neo3dModel(ctx) == info.id) AppPrefs.setNeo3dModel(ctx, "")
                        reload++
                    }
                    deleteModel = null
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteModel = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private fun neoSkinColors(img: GuestImage): List<Color> {
    val s = (img.skin + " " + img.brand).lowercase()
    return when {
        "touchwiz" in s || "samsung" in s -> listOf(Color(0xFF1E88E5), Color(0xFF0D2B66))
        "sense" in s || "htc" in s -> listOf(Color(0xFF43A047), Color(0xFF0B3D16))
        "miui" in s || "xiaomi" in s -> listOf(Color(0xFFFF8F00), Color(0xFF6D2A00))
        "sony" in s || "xperia" in s -> listOf(Color(0xFF8E24AA), Color(0xFF2A0B3D))
        "motorola" in s || "moto" in s -> listOf(Color(0xFFE53935), Color(0xFF4A0A0A))
        "lg" in s -> listOf(Color(0xFFD81B60), Color(0xFF4A0A24))
        img.api < 14 -> listOf(Color(0xFF7CB342), Color(0xFF111A08))
        img.api < 21 -> listOf(Color(0xFF33B5E5), Color(0xFF02141B))
        else -> listOf(Color(0xFF26A69A), Color(0xFF00251F))
    }
}

/** Screen texture before the first boot: version and name in the skin's colours. */
private fun styledScreenBitmap(img: GuestImage): Bitmap {
    val w = 512
    val h = 1024
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val colors = neoSkinColors(img)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(
        0f, 0f, 0f, h.toFloat(),
        android.graphics.Color.rgb(
            (colors.first().red * 255).toInt(),
            (colors.first().green * 255).toInt(),
            (colors.first().blue * 255).toInt(),
        ),
        android.graphics.Color.rgb(
            (colors.last().red * 255).toInt(),
            (colors.last().green * 255).toInt(),
            (colors.last().blue * 255).toInt(),
        ),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    paint.shader = null
    paint.color = android.graphics.Color.WHITE
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = 150f
    paint.isFakeBoldText = false
    canvas.drawText(img.release.ifBlank { "?" }, w / 2f, h * 0.42f, paint)
    paint.textSize = 44f
    paint.alpha = 210
    canvas.drawText("Android", w / 2f, h * 0.42f + 70f, paint)
    paint.textSize = 40f
    paint.alpha = 235
    val name = if (img.name.length > 26) img.name.take(25) + "…" else img.name
    canvas.drawText(name, w / 2f, h * 0.58f, paint)
    paint.textSize = 34f
    paint.alpha = 180
    canvas.drawText(LibraryLabels.compactSkin(img.skin), w / 2f, h * 0.58f + 56f, paint)
    return bmp
}
