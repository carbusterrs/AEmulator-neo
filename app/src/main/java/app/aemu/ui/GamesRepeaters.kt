/* AEmulator Neo minigames, 2026-12-24: Droid Repeaters. GPL-3.0; see NOTICE.md. */
package app.aemu.ui

import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.aemu.R
import java.io.File
import kotlin.math.min
import kotlin.random.Random

/** Pure sequence logic for Droid Repeaters: each round appends one pad. */
object RepeatersLogic {
    fun nextSequence(prev: List<Int>, pads: Int, rnd: Random): List<Int> {
        require(pads > 0) { "pads must be positive" }
        return prev + rnd.nextInt(pads)
    }
}

private const val REPEATERS_PADS = 9
private const val REPEATERS_SHOW_SECONDS = 0.55f
private const val REPEATERS_GAP_SECONDS = 0.25f

private val REPEATERS_ASSETS = listOf(1, 3, 5, 7, 9, 11, 13, 15, 17)

private val REPEATERS_COLORS = listOf(
    Color(0xFFEF5350), Color(0xFFFF9800), Color(0xFFFDD835),
    Color(0xFF66BB6A), Color(0xFF26A69A), Color(0xFF42A5F5),
    Color(0xFF5C6BC0), Color(0xFFAB47BC), Color(0xFFEC407A),
)

private val REPEATERS_TONES = intArrayOf(
    ToneGenerator.TONE_DTMF_1, ToneGenerator.TONE_DTMF_2, ToneGenerator.TONE_DTMF_3,
    ToneGenerator.TONE_DTMF_4, ToneGenerator.TONE_DTMF_5, ToneGenerator.TONE_DTMF_6,
    ToneGenerator.TONE_DTMF_7, ToneGenerator.TONE_DTMF_8, ToneGenerator.TONE_DTMF_9,
)

/**
 * One sound per pad. Prefers the active device firmware's notification sounds
 * (a different file per pad, cut after ~600 ms); falls back to DTMF tones when
 * the firmware has none or a file cannot be played.
 */
private class RepeatersSound(private val files: List<File>) {
    private val handler = Handler(Looper.getMainLooper())
    private var media: MediaPlayer? = null
    private var stopRunnable: Runnable? = null
    private var tone: ToneGenerator? = null

    fun play(pad: Int) {
        val file = if (files.isEmpty()) null else files[pad % files.size]
        if (file != null && playFile(file)) return
        playTone(pad)
    }

    private fun playFile(file: File): Boolean = try {
        stopMedia()
        val player = MediaPlayer()
        player.setDataSource(file.absolutePath)
        player.setOnErrorListener { _, _, _ -> true }
        player.prepare()
        player.start()
        media = player
        val stop = Runnable {
            if (media === player) {
                runCatching { player.stop() }
                player.release()
                media = null
            }
        }
        stopRunnable = stop
        handler.postDelayed(stop, 600L)
        true
    } catch (e: Exception) {
        stopMedia()
        false
    }

    private fun playTone(pad: Int) {
        try {
            val generator = tone ?: ToneGenerator(AudioManager.STREAM_MUSIC, 85)
                .also { tone = it }
            generator.startTone(REPEATERS_TONES[pad % REPEATERS_TONES.size], 450)
        } catch (e: Exception) {
            // No audio route: the game stays playable on the highlight alone.
        }
    }

    private fun stopMedia() {
        stopRunnable?.let { handler.removeCallbacks(it) }
        stopRunnable = null
        media?.let { player ->
            runCatching { player.stop() }
            player.release()
        }
        media = null
    }

    fun release() {
        stopMedia()
        tone?.release()
        tone = null
    }
}

private enum class RepeatersPhase { IDLE, WATCH, INPUT, PAUSE, OVER }

private class RepeatersState {
    var sequence: List<Int> = emptyList()
    var phase: RepeatersPhase = RepeatersPhase.IDLE
    var showIndex: Int = 0
    var highlight: Int = -1
    var timer: Float = 0f
    var inputIndex: Int = 0
    var score: Int = 0
    var tapHighlight: Int = -1
    var tapTimer: Float = 0f
    var gameOverSent: Boolean = false
    var viewW: Int = 0
    var viewH: Int = 0

    val level: Int get() = maxOf(1, sequence.size)
}

private fun repeatersBeginWatch(state: RepeatersState) {
    state.phase = RepeatersPhase.WATCH
    state.showIndex = 0
    state.highlight = -1
    state.inputIndex = 0
    state.timer = 0.45f // short beat before the first pad lights up
}

private fun repeatersStep(
    state: RepeatersState, dt: Float, sound: RepeatersSound,
) {
    if (state.tapTimer > 0f) {
        state.tapTimer -= dt
        if (state.tapTimer <= 0f) state.tapHighlight = -1
    }
    when (state.phase) {
        RepeatersPhase.IDLE -> {
            state.sequence = RepeatersLogic.nextSequence(emptyList(), REPEATERS_PADS, Random.Default)
            repeatersBeginWatch(state)
        }
        RepeatersPhase.WATCH -> {
            state.timer -= dt
            if (state.timer > 0f) return
            when {
                state.highlight >= 0 -> {
                    state.highlight = -1
                    state.timer = REPEATERS_GAP_SECONDS
                }
                state.showIndex < state.sequence.size -> {
                    val pad = state.sequence[state.showIndex]
                    state.showIndex++
                    state.highlight = pad
                    state.timer = REPEATERS_SHOW_SECONDS
                    sound.play(pad)
                }
                else -> {
                    state.phase = RepeatersPhase.INPUT
                    state.inputIndex = 0
                }
            }
        }
        RepeatersPhase.PAUSE -> {
            state.timer -= dt
            if (state.timer <= 0f) {
                state.sequence = RepeatersLogic.nextSequence(state.sequence, REPEATERS_PADS, Random.Default)
                repeatersBeginWatch(state)
            }
        }
        RepeatersPhase.INPUT, RepeatersPhase.OVER -> Unit
    }
}

private fun repeatersTap(
    state: RepeatersState, pad: Int, sound: RepeatersSound,
    onScore: (Int) -> Unit, onGameOver: (Int) -> Unit,
) {
    if (state.phase != RepeatersPhase.INPUT) return
    state.tapHighlight = pad
    state.tapTimer = 0.32f
    sound.play(pad)
    if (pad == state.sequence.getOrNull(state.inputIndex)) {
        state.inputIndex++
        if (state.inputIndex >= state.sequence.size) {
            state.score = state.sequence.size
            onScore(state.score)
            state.phase = RepeatersPhase.PAUSE
            state.timer = 0.8f
            state.highlight = -1
        }
    } else {
        // Show the pad that should have been tapped, then end the game.
        state.highlight = state.sequence.getOrNull(state.inputIndex) ?: -1
        state.phase = RepeatersPhase.OVER
        if (!state.gameOverSent) {
            state.gameOverSent = true
            onGameOver(state.score)
        }
    }
}

/** Grid geometry for a canvas of [width] x [height]: origin and cell size in px. */
private fun repeatersGrid(width: Float, height: Float): Triple<Float, Float, Float> {
    val grid = min(width, height) * 0.94f
    val cell = grid / 3f
    return Triple((width - grid) / 2f, (height - grid) / 2f, cell)
}

private fun DrawScope.repeatersDrawBug(img: ImageBitmap?, center: Offset, height: Float) {
    if (img != null) {
        drawBugdroid(img, center, height)
    } else {
        val r = height / 2f
        drawCircle(Color(0xFF7CB342), r, center)
        drawCircle(Color.White, r * 0.3f, center + Offset(-r * 0.35f, -r * 0.2f))
        drawCircle(Color.White, r * 0.3f, center + Offset(r * 0.35f, -r * 0.2f))
        drawCircle(Color.Black, r * 0.15f, center + Offset(-r * 0.35f, -r * 0.2f))
        drawCircle(Color.Black, r * 0.15f, center + Offset(r * 0.35f, -r * 0.2f))
        drawLine(Color(0xFF33691E), center + Offset(-r * 0.4f, -r * 0.8f),
            center + Offset(-r * 0.7f, -r * 1.25f), 4f, StrokeCap.Round)
        drawLine(Color(0xFF33691E), center + Offset(r * 0.4f, -r * 0.8f),
            center + Offset(r * 0.7f, -r * 1.25f), 4f, StrokeCap.Round)
    }
}

/** "Score: 3" whether the string resource carries the number itself or is a bare label. */
private fun repeatersLabel(formatted: String, value: Int): String =
    if (formatted.contains(value.toString())) formatted else "$formatted: $value"

/**
 * Simon with Bugdroids: watch the highlighted, sounding sequence on a 3x3
 * grid, then repeat it. Each completed round adds one more pad; one wrong
 * tap ends the game. Pad sounds come from the active firmware's notification
 * sounds when available, otherwise from DTMF tones.
 */
@Composable
fun DroidRepeatersGame(
    running: Boolean,
    restartKey: Int,
    onScore: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
) {
    val state = remember(restartKey) { RepeatersState() }
    val bugImages: List<ImageBitmap?> = REPEATERS_ASSETS.map {
        rememberBugdroid("bug%02d".format(it))
    }
    val ctx = LocalContext.current
    val soundFiles: List<File> = remember(ctx) {
        runCatching { firmwareNotificationSounds(ctx) }
            .getOrDefault(emptyList())
            .filter { it.isFile }
            .distinctBy { it.absolutePath }
            .sortedBy { it.name.lowercase() }
    }
    val sound = remember(soundFiles) { RepeatersSound(soundFiles) }
    DisposableEffect(sound) { onDispose { sound.release() } }
    val currentOnScore by rememberUpdatedState(onScore)
    val currentOnGameOver by rememberUpdatedState(onGameOver)
    var tick by remember(restartKey) { mutableIntStateOf(0) }
    val frame = tick // read so every frame recomposes HUD + canvas

    LaunchedEffect(restartKey) { currentOnScore(0) }
    LaunchedEffect(running, restartKey) {
        if (!running) return@LaunchedEffect
        var last = -1L
        while (true) {
            withFrameMillis { now ->
                if (last < 0L) last = now
                val dt = ((now - last) / 1000f).coerceIn(0f, 0.05f)
                last = now
                if (dt > 0f) repeatersStep(state, dt, sound)
                tick++
            }
        }
    }

    val scoreText = repeatersLabel(stringResource(R.string.game_score, state.score), state.score)
    val levelText = repeatersLabel(stringResource(R.string.game_level, state.level), state.level)
    val statusText = stringResource(
        if (state.phase == RepeatersPhase.INPUT) R.string.game_repeat else R.string.game_watch,
    )

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(scoreText, style = MaterialTheme.typography.titleMedium)
            Text(
                statusText,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            if (state.phase == RepeatersPhase.INPUT) {
                Text(
                    "${state.inputIndex}/${state.sequence.size}",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(levelText, style = MaterialTheme.typography.titleMedium)
        }
        Canvas(
            Modifier.fillMaxWidth().weight(1f)
                .onSizeChanged { state.viewW = it.width; state.viewH = it.height }
                .pointerInput(running, restartKey, sound) {
                    detectTapGestures { offset ->
                        if (!running) return@detectTapGestures
                        val (originX, originY, cell) =
                            repeatersGrid(size.width.toFloat(), size.height.toFloat())
                        val col = ((offset.x - originX) / cell).toInt()
                        val row = ((offset.y - originY) / cell).toInt()
                        if (col in 0..2 && row in 0..2 &&
                            offset.x >= originX && offset.y >= originY
                        ) {
                            repeatersTap(
                                state, row * 3 + col, sound,
                                currentOnScore, currentOnGameOver,
                            )
                        }
                    }
                },
        ) {
            val (originX, originY, cell) = repeatersGrid(size.width, size.height)
            val inset = cell * 0.055f
            for (pad in 0 until REPEATERS_PADS) {
                val col = pad % 3
                val row = pad / 3
                val topLeft = Offset(originX + col * cell + inset, originY + row * cell + inset)
                val padSize = Size(cell - inset * 2f, cell - inset * 2f)
                val center = Offset(topLeft.x + padSize.width / 2f, topLeft.y + padSize.height / 2f)
                val lit = pad == state.highlight || pad == state.tapHighlight
                val dimmed = state.phase == RepeatersPhase.WATCH &&
                    state.highlight >= 0 && !lit
                val color = REPEATERS_COLORS[pad]
                if (lit) {
                    drawCircle(color.copy(alpha = 0.45f), cell * 0.52f, center)
                }
                drawRoundRect(
                    color.copy(alpha = when {
                        lit -> 0.95f
                        dimmed -> 0.14f
                        else -> 0.32f
                    }),
                    topLeft, padSize, CornerRadius(cell * 0.14f, cell * 0.14f),
                )
                drawRoundRect(
                    if (lit) Color.White else color.copy(alpha = 0.7f),
                    topLeft, padSize, CornerRadius(cell * 0.14f, cell * 0.14f),
                    style = Stroke(if (lit) cell * 0.045f else cell * 0.016f),
                )
                repeatersDrawBug(
                    bugImages.getOrNull(pad), center,
                    cell * if (lit) 0.84f else 0.68f,
                )
            }
            if (state.phase == RepeatersPhase.OVER) {
                drawRect(Color.Black.copy(alpha = 0.22f), Offset.Zero, size)
            }
        }
    }
}
