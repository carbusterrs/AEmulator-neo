/* Minigames, 2026-12-24. GPL-3.0; see LICENSE and NOTICE.md.
 * Bugdroid pictures are the exact transparent PNGs supplied by the user,
 * shipped as PNG files under assets/games/. */
package app.aemu.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.aemu.AppPrefs
import app.aemu.R
import app.aemu.core.GuestVm
import app.aemu.core.VmPaths
import java.io.File
import kotlinx.coroutines.delay

/**
 * Minigames hub. Runs in the :vm process (see the manifest) so it can watch the
 * booting device through [VmHost]: the status strip shows how long the device
 * has been booting and the newest log line, errors surface above the game, and
 * when the games were opened from the boot screen they close by themselves as
 * soon as Android finishes booting. Closing a game never touches the VM.
 */
open class GamesActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppPrefs.wrap(base))
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val fromBoot = intent.getBooleanExtra(EXTRA_FROM_BOOT, false)
        setContent { AemuTheme { GamesScreen(fromBoot, ::finish) } }
    }

    companion object {
        const val EXTRA_FROM_BOOT = "from_boot"
        fun start(ctx: Context, fromBoot: Boolean = false, slot: Int = 1) {
            val cls = when (slot) {
                2 -> GamesActivity2::class.java
                3 -> GamesActivity3::class.java
                4 -> GamesActivity4::class.java
                else -> GamesActivity::class.java
            }
            ctx.startActivity(Intent(ctx, cls).putExtra(EXTRA_FROM_BOOT, fromBoot))
        }
    }
}

/** Minigames in VM slot processes 2..4 (same process as that slot's VmActivity). */
class GamesActivity2 : GamesActivity()
class GamesActivity3 : GamesActivity()
class GamesActivity4 : GamesActivity()

/** Local high scores, kept across app restarts. */
object GameRecords {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("minigames", Context.MODE_PRIVATE)
    fun best(ctx: Context, game: String): Int = prefs(ctx).getInt("best_$game", 0)
    fun submit(ctx: Context, game: String, score: Int): Int {
        val b = maxOf(best(ctx, game), score)
        prefs(ctx).edit().putInt("best_$game", b).apply()
        return b
    }
}

private val bugdroidCache = HashMap<String, ImageBitmap?>()

/** Loads one of the supplied Bugdroid pictures ("bug01".."bug19", "apple") from assets. */
@Composable
fun rememberBugdroid(name: String): ImageBitmap? {
    val ctx = LocalContext.current
    return remember(name) {
        bugdroidCache.getOrPut(name) {
            runCatching {
                ctx.assets.open("games/$name.png").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()
        }
    }
}

/** Draws a Bugdroid picture centred on [center] with the given [height] in px. */
fun DrawScope.drawBugdroid(img: ImageBitmap?, center: Offset, height: Float) {
    if (img == null) return
    val w = height * img.width / img.height
    drawImage(
        image = img,
        dstOffset = IntOffset((center.x - w / 2).toInt(), (center.y - height / 2).toInt()),
        dstSize = IntSize(w.toInt().coerceAtLeast(1), height.toInt().coerceAtLeast(1)),
    )
}

/**
 * Notification sounds from the active device's unpacked firmware — the same
 * files Firmware Artifacts lists (media/audio/notifications). Empty when no
 * device is known or the firmware ships none.
 */
fun firmwareNotificationSounds(ctx: Context): List<File> {
    val vm = VmHost.vm ?: return emptyList()
    val root = VmPaths(ctx, vm.img.id).root
    val exts = setOf("ogg", "mp3", "wav", "m4a", "aac", "flac", "opus", "amr", "mid", "midi")
    val out = mutableListOf<File>()
    for (base in listOf("system", "system/system", "vendor", "product", "system_ext", "odm", "oem")) {
        File(root, "$base/media/audio/notifications").listFiles().orEmpty()
            .filter { it.isFile && it.extension.lowercase() in exts }
            .sortedBy { it.name }
            .forEach { out += it }
    }
    return out.distinctBy { it.name }
}

private data class GameDef(val id: String, val titleRes: Int, val bug: String)

private val GAMES = listOf(
    GameDef("geometry", R.string.game_geometry, "bug19"),
    GameDef("angry", R.string.game_angry, "bug07"),
    GameDef("brick", R.string.game_brick, "bug03"),
    GameDef("tetramino", R.string.game_tetramino, "bug14"),
    GameDef("billiards", R.string.game_billiards, "bug17"),
    GameDef("jump", R.string.game_jump, "bug12"),
    GameDef("arkanoid", R.string.game_arkanoid, "bug08"),
    GameDef("2048", R.string.game_2048, "bug13"),
    GameDef("repeaters", R.string.game_repeaters, "bug15"),
)

private data class DeviceStatus(
    val name: String, val state: GuestVm.State, val seconds: Long,
    val lastLog: String, val error: String?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GamesScreen(fromBoot: Boolean, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf<GameDef?>(null) }
    var status by remember { mutableStateOf<DeviceStatus?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            val vm = VmHost.vm
            status = vm?.let {
                DeviceStatus(
                    name = it.img.name,
                    state = it.state,
                    seconds = it.bootSeconds(),
                    lastLog = it.lines().lastOrNull()?.substringAfter(' ') ?: "",
                    error = if (it.state == GuestVm.State.FAILED)
                        it.failure?.text(ctx) ?: ctx.getString(R.string.failed_start) else null,
                )
            }
            // Opened from the boot screen: once Android is up, get out of the way.
            if (fromBoot && vm != null && vm.bootDoneAt > 0L) { onBack(); break }
            delay(500)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(open?.let { stringResource(it.titleRes) } ?: stringResource(R.string.games_title)) },
                navigationIcon = {
                    IconButton(onClick = { if (open != null) open = null else onBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            status?.let { DeviceStatusStrip(it) }
            val game = open
            if (game == null) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(GAMES, key = { it.id }) { def ->
                        Card(
                            onClick = { open = def },
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                val img = rememberBugdroid(def.bug)
                                if (img != null) Image(img, null, Modifier.size(84.dp), contentScale = ContentScale.Fit)
                                else Icon(Icons.Rounded.SportsEsports, null, Modifier.size(84.dp))
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    stringResource(def.titleRes),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                )
                                val best = GameRecords.best(ctx, def.id)
                                if (best > 0) Text(
                                    stringResource(R.string.game_best, best),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            } else {
                GameShell(game) { running, restartKey, onScore, onGameOver ->
                    when (game.id) {
                        "geometry" -> GeometryDroidGame(running, restartKey, onScore, onGameOver)
                        "angry" -> AngryDroidsGame(running, restartKey, onScore, onGameOver)
                        "brick" -> BrickBlastGame(running, restartKey, onScore, onGameOver)
                        "tetramino" -> TetraminoGame(running, restartKey, onScore, onGameOver)
                        "billiards" -> BilliardsGame(running, restartKey, onScore, onGameOver)
                        "jump" -> JumpDroidGame(running, restartKey, onScore, onGameOver)
                        "arkanoid" -> ArkanoidGame(running, restartKey, onScore, onGameOver)
                        "2048" -> Game2048(running, restartKey, onScore, onGameOver)
                        else -> DroidRepeatersGame(running, restartKey, onScore, onGameOver)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceStatusStrip(st: DeviceStatus) {
    Surface(
        color = if (st.error != null) MaterialTheme.colorScheme.errorContainer
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (st.state == GuestVm.State.BOOTING || st.state == GuestVm.State.PREPARING)
                LoadingIndicator(Modifier.size(22.dp))
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        st.error != null -> st.error
                        st.state == GuestVm.State.RUNNING -> stringResource(R.string.games_device_running, st.name)
                        else -> stringResource(R.string.games_device_booting, st.name, st.seconds.toInt())
                    },
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (st.lastLog.isNotBlank()) Text(
                    st.lastLog,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private enum class GamePhase { READY, PLAYING, PAUSED, OVER }

/** Shared shell: start screen, pause, restart, score and the saved record. */
@Composable
private fun GameShell(
    def: GameDef,
    content: @Composable (running: Boolean, restartKey: Int, onScore: (Int) -> Unit, onGameOver: (Int) -> Unit) -> Unit,
) {
    val ctx = LocalContext.current
    var phase by remember(def.id) { mutableStateOf(GamePhase.READY) }
    var restartKey by remember(def.id) { mutableIntStateOf(0) }
    var score by remember(def.id) { mutableIntStateOf(0) }
    var best by remember(def.id) { mutableIntStateOf(GameRecords.best(ctx, def.id)) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.game_score, score), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.game_best, best),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IconButton(
                onClick = {
                    phase = when (phase) {
                        GamePhase.PLAYING -> GamePhase.PAUSED
                        GamePhase.PAUSED -> GamePhase.PLAYING
                        else -> phase
                    }
                },
                enabled = phase == GamePhase.PLAYING || phase == GamePhase.PAUSED,
            ) {
                Icon(
                    if (phase == GamePhase.PAUSED) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    stringResource(if (phase == GamePhase.PAUSED) R.string.game_resume else R.string.game_pause),
                )
            }
            IconButton(onClick = { restartKey++; score = 0; phase = GamePhase.PLAYING }) {
                Icon(Icons.Rounded.Refresh, stringResource(R.string.game_restart))
            }
        }
        Box(Modifier.fillMaxSize()) {
            content(
                phase == GamePhase.PLAYING,
                restartKey,
                { s -> score = s },
                { s -> score = s; best = GameRecords.submit(ctx, def.id, s); phase = GamePhase.OVER },
            )
            if (phase != GamePhase.PLAYING) {
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                        .clickable(enabled = false) {},
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        val img = rememberBugdroid(def.bug)
                        if (img != null) Image(img, null, Modifier.size(110.dp), contentScale = ContentScale.Fit)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            when (phase) {
                                GamePhase.READY -> stringResource(def.titleRes)
                                GamePhase.PAUSED -> stringResource(R.string.game_pause)
                                else -> stringResource(R.string.game_over, score)
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                        )
                        if (phase == GamePhase.OVER) Text(
                            stringResource(R.string.game_best, best),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (phase == GamePhase.PAUSED) FilledTonalButton(onClick = { phase = GamePhase.PLAYING }) {
                                Text(stringResource(R.string.game_resume))
                            }
                            Button(onClick = {
                                if (phase != GamePhase.READY) { restartKey++; score = 0 }
                                phase = GamePhase.PLAYING
                            }) {
                                Text(
                                    stringResource(
                                        if (phase == GamePhase.READY) R.string.game_start else R.string.game_restart
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
