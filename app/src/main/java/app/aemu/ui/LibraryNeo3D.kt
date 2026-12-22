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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import app.aemu.neo3d.Neo3dLibrary
import app.aemu.neo3d.Neo3dModelCache
import app.aemu.neo3d.Neo3dModelInfo
import app.aemu.neo3d.Neo3dRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Neo 3D: the same carousel as the 3D library (swipe, tilt, tap to flip, details
 * and actions below), but the phone is a real 3D model from the model library —
 * built-in .glb phones or ones the user imported. The model's "screen" material
 * shows the firmware's last screen, or a styled screen before the first boot.
 * The existing 3D layout is untouched and stays a separate choice.
 */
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
    var selectedId by remember { mutableStateOf(AppPrefs.neo3dModel(ctx)) }
    val selected = models.firstOrNull { it.id == selectedId } ?: models.firstOrNull()
    var deleteModel by remember { mutableStateOf<Neo3dModelInfo?>(null) }

    val importFailed = stringResource(R.string.neo3d_import_failed)
    val imported = stringResource(R.string.neo3d_imported)
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Neo3dLibrary.import(ctx, uri) } }
                .onSuccess { info ->
                    selectedId = info.id
                    AppPrefs.setNeo3dModel(ctx, info.id)
                    reload++
                    Toast.makeText(ctx, imported, Toast.LENGTH_SHORT).show()
                }
                .onFailure { e ->
                    Toast.makeText(ctx, importFailed + " " + (e.message ?: ""), Toast.LENGTH_LONG).show()
                }
        }
    }

    // Parse the chosen .glb off the main thread; a broken model shows an error
    // (and the picker stays usable) instead of pretending to render.
    val modelState by produceState<Result<GlbModel>?>(null, selected?.id, reload) {
        value = null
        val info = selected ?: return@produceState
        value = withContext(Dispatchers.IO) { runCatching { Neo3dModelCache.get(ctx, info) } }
    }
    val model = modelState?.getOrNull()
    val modelError = modelState?.exceptionOrNull()?.message

    Column(Modifier.fillMaxWidth()) {
        if (images.isEmpty()) {
            NeoStage(model, modelError, screen = null, rotationY = -18f, rotationX = 4f,
                scale = 1f, alpha = 1f, glow = MaterialTheme.colorScheme.primary, onTap = null)
            Text(
                stringResource(R.string.neo3d_empty_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        } else {
            NeoCarousel(images, activeVmId, baseNameOf, model, modelError,
                onStart, onSettings, onRename, onDelete)
        }
        ModelPicker(
            models = models,
            selected = selected,
            onSelect = { info ->
                selectedId = info.id
                AppPrefs.setNeo3dModel(ctx, info.id)
            },
            onImport = { pickModel.launch(arrayOf("*/*")) },
            onDelete = { deleteModel = it },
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
                        if (selectedId == info.id) {
                            selectedId = ""
                            AppPrefs.setNeo3dModel(ctx, "")
                        }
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

@Composable
private fun NeoCarousel(
    images: List<GuestImage>,
    activeVmId: String?,
    baseNameOf: (GuestImage) -> String?,
    model: GlbModel?,
    modelError: String?,
    onStart: (GuestImage, Boolean) -> Unit,
    onSettings: (GuestImage) -> Unit,
    onRename: (GuestImage) -> Unit,
    onDelete: (GuestImage) -> Unit,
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
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        NeoStage(
                            model = model,
                            modelError = modelError,
                            screen = screen,
                            rotationY = offset * 38f + tilt.y * front + flip,
                            rotationX = tilt.x * front,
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
            Details(current, current.id == activeVmId, baseNameOf(current), ::start, onSettings, onRename, onDelete)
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

/** The model library: built-in and imported models, import, delete for user models. */
@Composable
private fun ModelPicker(
    models: List<Neo3dModelInfo>,
    selected: Neo3dModelInfo?,
    onSelect: (Neo3dModelInfo) -> Unit,
    onImport: () -> Unit,
    onDelete: (Neo3dModelInfo) -> Unit,
) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.neo3d_model_library),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            if (selected != null && !selected.builtin) {
                IconButton(onClick = { onDelete(selected) }) {
                    Icon(Icons.Rounded.Delete, stringResource(R.string.neo3d_delete_model, selected.name))
                }
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
        ) {
            items(models, key = { it.id }) { info ->
                val isSelected = info.id == selected?.id
                val preview = remember(info.id) { Neo3dLibrary.previewBitmap(ctx, info) }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(84.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainer
                        )
                        .border(
                            if (isSelected) 2.dp else 1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(16.dp),
                        )
                        .clickable { onSelect(info) }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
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
                    Text(
                        info.name,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        info.manufacturer.ifBlank {
                            stringResource(if (info.builtin) R.string.neo3d_builtin else R.string.neo3d_imported_model)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            item {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(84.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                        .clickable { onImport() }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                ) {
                    Box(Modifier.height(72.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(36.dp))
                    }
                    Text(
                        stringResource(R.string.neo3d_import_model),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        ".glb",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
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
