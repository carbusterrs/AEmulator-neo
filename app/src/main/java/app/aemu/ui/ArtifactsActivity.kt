/* Firmware artifacts, 2026-12-23. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.media.MediaPlayer
import android.os.Bundle
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.aemu.AppPrefs
import app.aemu.R
import app.aemu.artifacts.ArtifactCategory
import app.aemu.artifacts.ArtifactExport
import app.aemu.artifacts.ArtifactItem
import app.aemu.artifacts.ArtifactScanner
import app.aemu.artifacts.BootAnimation
import app.aemu.core.GuestImage
import app.aemu.core.ImageStore
import app.aemu.core.VmPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.zip.ZipFile

/**
 * Firmware artifacts: wallpapers, sounds, boot animation and fonts pulled out of an imported
 * firmware without booting it. Opened from the library's top bar, next to the ROM catalog.
 */
class ArtifactsActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppPrefs.wrap(base))
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { AemuTheme { ArtifactsScreen(::finish) } }
    }
}

private fun categoryTitle(cat: ArtifactCategory): Int = when (cat) {
    ArtifactCategory.WALLPAPERS -> R.string.art_tab_wallpapers
    ArtifactCategory.RINGTONES -> R.string.art_tab_ringtones
    ArtifactCategory.NOTIFICATIONS -> R.string.art_tab_notifications
    ArtifactCategory.ALARMS -> R.string.art_tab_alarms
    ArtifactCategory.BOOT_ANIMATION -> R.string.art_tab_bootanim
    ArtifactCategory.FONTS -> R.string.art_tab_fonts
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtifactsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf<List<GuestImage>?>(null) }
    var device by remember { mutableStateOf<GuestImage?>(null) }
    var scanned by remember { mutableStateOf<Map<ArtifactCategory, List<ArtifactItem>>?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    val categories = ArtifactCategory.entries

    LaunchedEffect(Unit) {
        val list = withContext(Dispatchers.IO) { ImageStore.list(ctx) }
        devices = list
        device = list.firstOrNull()
    }
    LaunchedEffect(device?.id) {
        val dev = device ?: return@LaunchedEffect
        scanned = null
        scanned = withContext(Dispatchers.IO) {
            runCatching { ArtifactScanner.scan(VmPaths(ctx, dev.id).root) }.getOrDefault(emptyMap())
        }
    }

    fun toast(res: Int) = Toast.makeText(ctx, res, Toast.LENGTH_SHORT).show()
    fun save(item: ArtifactItem) = scope.launch {
        val ok = withContext(Dispatchers.IO) { ArtifactExport.saveToMediaStore(ctx, item) != null }
        toast(if (ok) R.string.art_saved else R.string.art_save_failed)
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.art_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                }
            },
        )
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            val list = devices
            when {
                list == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                list.isEmpty() -> EmptyText(stringResource(R.string.art_no_devices))
                else -> {
                    DevicePicker(list, device) { device = it }
                    ScrollableTabRow(selectedTabIndex = tab) {
                        categories.forEachIndexed { i, cat ->
                            val count = scanned?.get(cat)?.size
                            Tab(selected = tab == i, onClick = { tab = i },
                                text = { Text(stringResource(categoryTitle(cat)) + if (count != null) " ($count)" else "") })
                        }
                    }
                    val items = scanned?.get(categories[tab])
                    when {
                        items == null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Text(stringResource(R.string.art_scanning),
                                    Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        items.isEmpty() -> EmptyText(stringResource(R.string.art_empty_category))
                        else -> when (categories[tab]) {
                            ArtifactCategory.WALLPAPERS -> WallpaperGrid(items, onSave = ::save) { item ->
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { ArtifactExport.setWallpaper(ctx, item) }
                                    toast(if (ok) R.string.art_wallpaper_set else R.string.art_save_failed)
                                }
                            }
                            ArtifactCategory.BOOT_ANIMATION -> BootAnimList(items, onSave = ::save)
                            ArtifactCategory.FONTS -> FontList(items, onSave = ::save)
                            else -> SoundList(items, onSave = ::save) { item ->
                                if (!ArtifactExport.canWriteSettings(ctx)) {
                                    toast(R.string.art_need_write_settings)
                                    runCatching { ctx.startActivity(ArtifactExport.writeSettingsIntent(ctx)) }
                                } else scope.launch {
                                    val ok = withContext(Dispatchers.IO) { ArtifactExport.setAsDefaultSound(ctx, item) }
                                    toast(if (ok) R.string.art_sound_set else R.string.art_save_failed)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyText(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DevicePicker(devices: List<GuestImage>, selected: GuestImage?, onPick: (GuestImage) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded, { expanded = it }, Modifier.fillMaxWidth().padding(16.dp)) {
        OutlinedTextField(
            value = selected?.let { "${it.name} · ${it.displayVersion}" } ?: "",
            onValueChange = {}, readOnly = true, singleLine = true,
            label = { Text(stringResource(R.string.art_device)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded, { expanded = false }) {
            devices.forEach { dev ->
                DropdownMenuItem(
                    text = { Text("${dev.name} · ${dev.displayVersion}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = { expanded = false; onPick(dev) },
                )
            }
        }
    }
}

/** Decodes a downscaled bitmap of an artifact image off the main thread. */
@Composable
private fun rememberArtifactBitmap(item: ArtifactItem, maxPx: Int): ImageBitmap? {
    var bmp by remember(item.origin, maxPx) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(item.origin, maxPx) {
        bmp = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = item.readBytes()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    return bmp
}

@Composable
private fun WallpaperGrid(items: List<ArtifactItem>, onSave: (ArtifactItem) -> Unit, onSet: (ArtifactItem) -> Unit) {
    var preview by remember { mutableStateOf<ArtifactItem?>(null) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(120.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items, key = { it.origin }) { item ->
            val bmp = rememberArtifactBitmap(item, 360)
            Box(Modifier.aspectRatio(0.6f).clickable { preview = item }, Alignment.Center) {
                if (bmp != null) Image(bmp, item.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else CircularProgressIndicator()
            }
        }
    }
    preview?.let { item ->
        Dialog(onDismissRequest = { preview = null }) {
            Column {
                val bmp = rememberArtifactBitmap(item, 1600)
                if (bmp != null) Image(bmp, item.name,
                    Modifier.fillMaxWidth().height(480.dp), contentScale = ContentScale.Fit)
                Text(item.name, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(item.origin, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onSave(item) }) {
                        Icon(Icons.Rounded.Download, null); Text(stringResource(R.string.art_save_gallery))
                    }
                    Button(onClick = { onSet(item) }) {
                        Icon(Icons.Rounded.Wallpaper, null); Text(stringResource(R.string.art_set_wallpaper))
                    }
                }
            }
        }
    }
}

@Composable
private fun SoundList(items: List<ArtifactItem>, onSave: (ArtifactItem) -> Unit, onSet: (ArtifactItem) -> Unit) {
    val ctx = LocalContext.current
    var playing by remember { mutableStateOf<String?>(null) }
    val player = remember { MediaPlayer() }
    DisposableEffect(Unit) { onDispose { runCatching { player.release() } } }
    fun toggle(item: ArtifactItem) {
        if (playing == item.origin) {
            runCatching { player.stop() }; playing = null; return
        }
        runCatching {
            val f = ArtifactExport.extractToCache(ctx, item)
            player.reset(); player.setDataSource(f.path); player.prepare(); player.start()
            player.setOnCompletionListener { playing = null }
            playing = item.origin
        }
    }
    LazyColumn {
        items(items, key = { it.origin }) { item ->
            ListItem(
                headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text(Formatter.formatShortFileSize(ctx, item.sizeBytes)) },
                leadingContent = {
                    IconButton(onClick = { toggle(item) }) {
                        Icon(if (playing == item.origin) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            stringResource(R.string.art_play))
                    }
                },
                trailingContent = {
                    Row {
                        TextButton(onClick = { onSave(item) }) { Text(stringResource(R.string.art_save)) }
                        TextButton(onClick = { onSet(item) }) { Text(stringResource(R.string.art_set)) }
                    }
                },
            )
        }
    }
}

@Composable
private fun FontList(items: List<ArtifactItem>, onSave: (ArtifactItem) -> Unit) {
    val ctx = LocalContext.current
    LazyColumn {
        items(items, key = { it.origin }) { item ->
            var family by remember(item.origin) { mutableStateOf<FontFamily?>(null) }
            LaunchedEffect(item.origin) {
                family = withContext(Dispatchers.IO) {
                    runCatching {
                        FontFamily(Typeface.createFromFile(ArtifactExport.extractToCache(ctx, item)))
                    }.getOrNull()
                }
            }
            ListItem(
                headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(stringResource(R.string.art_font_sample),
                        fontFamily = family, style = MaterialTheme.typography.bodyLarge)
                },
                trailingContent = {
                    TextButton(onClick = { onSave(item) }) { Text(stringResource(R.string.art_save)) }
                },
            )
        }
    }
}

@Composable
private fun BootAnimList(items: List<ArtifactItem>, onSave: (ArtifactItem) -> Unit) {
    var preview by remember { mutableStateOf<ArtifactItem?>(null) }
    LazyColumn {
        items(items, key = { it.origin }) { item ->
            ListItem(
                headlineContent = { Text(item.name) },
                supportingContent = { Text(item.origin, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingContent = {
                    Row {
                        TextButton(onClick = { preview = item }) { Text(stringResource(R.string.art_preview)) }
                        TextButton(onClick = { onSave(item) }) { Text(stringResource(R.string.art_save_zip)) }
                    }
                },
            )
        }
    }
    preview?.let { item -> BootAnimPreview(item) { preview = null } }
}

/** Plays the frames of a bootanimation.zip at the desc.txt fps, looping. */
@Composable
private fun BootAnimPreview(item: ArtifactItem, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var info by remember { mutableStateOf("") }
    LaunchedEffect(item.origin) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val file = ArtifactExport.extractToCache(ctx, item)
                val (desc, names) = BootAnimation.frames(file) ?: return@runCatching null
                val zip = ZipFile(file)
                val bitmaps = names.take(240).mapNotNull { name ->
                    zip.getEntry(name)?.let { e ->
                        val bytes = zip.getInputStream(e).readBytes()
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }
                }
                zip.close()
                Triple(desc, bitmaps, names.size)
            }.getOrNull()
        }
        if (loaded == null || loaded.second.isEmpty()) { info = ""; return@LaunchedEffect }
        val (desc, bitmaps, total) = loaded
        info = "${desc.width}×${desc.height} · ${desc.fps} fps · $total"
        var i = 0
        while (true) {
            frame = bitmaps[i % bitmaps.size]; i++
            delay(1000L / desc.fps)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.name) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val bmp = frame
                if (bmp != null) Image(bmp, null, Modifier.fillMaxWidth().height(420.dp),
                    contentScale = ContentScale.Fit)
                else CircularProgressIndicator()
                if (info.isNotEmpty()) Text(info, Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
