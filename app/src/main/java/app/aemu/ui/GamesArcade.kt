/* Arcade minigames for AEmulator Neo, 2026-12-24. GPL-3.0; see NOTICE.md.
 *
 * GeometryDroid (Geometry Dash-like), JumpDroid (charge-jump between
 * platforms) and Arkanoid (brick breaker with bonuses). All three share the
 * shell contract: running=false pauses (state still drawn), a restartKey
 * change resets, onScore fires on every score change, onGameOver once.
 * Pure Compose Canvas + touch gestures, no extra dependencies.
 */
package app.aemu.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aemu.R
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

private val ArcadeBg = Color(0xFF10131F)
private val ArcadePanel = Color(0xFF1B2033)
private val ArcadeText = Color(0xFFE8EAF6)
private val ArcadeAccent = Color(0xFF8BC34A)

/** Small HUD line shared by the arcade games: "label: value" pairs. */
@Composable
private fun ArcadeHud(vararg items: Pair<Int, Int>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        items.forEachIndexed { i, (label, value) ->
            if (i > 0) Spacer(Modifier.width(16.dp))
            Text(
                text = stringResource(label, value),
                color = ArcadeText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// GeometryDroid — auto-runner: tap/hold to jump spikes and blocks.
// World units are metres; the player runs right, obstacles scroll left.
// ---------------------------------------------------------------------------

private class GeoObstacle(val x: Float, val kind: Int, val w: Float, val h: Float) // kind: 0 spike, 1 block

private class GeoState {
    var distance = 0f
    var y = 0f                 // feet height above the ground, metres
    var vy = 0f
    var grounded = true
    var pressed = false
    var rotation = 0f
    var score = 0
    var level = 1
    var over = false
    var nextX = 16f            // world x where the next obstacle pattern starts
    val obstacles = mutableListOf<GeoObstacle>()

    fun speed(): Float = min(16f, 7.5f + (level - 1) * 1.1f)

    fun ensureObstacles() {
        while (nextX < distance + 45f) {
            val patternWidth: Float
            if (Random.nextFloat() < 0.62f) {
                // 1..3 spikes in a row (more at higher levels)
                val count = 1 + Random.nextInt(min(3, 1 + level / 2))
                for (i in 0 until count) {
                    obstacles += GeoObstacle(nextX + i * 0.9f, 0, 0.9f, 0.9f)
                }
                patternWidth = count * 0.9f
            } else {
                val w = 1.6f + Random.nextFloat() * 1.2f
                val h = 1.0f + Random.nextFloat() * 0.8f
                obstacles += GeoObstacle(nextX, 1, w, h)
                patternWidth = w
            }
            // Gap scaled with speed so a jump always fits between patterns.
            nextX += patternWidth + speed() * (0.95f + Random.nextFloat() * 0.8f)
        }
        obstacles.removeAll { it.x + it.w < distance - 6f }
    }
}

@Composable
fun GeometryDroidGame(
    running: Boolean,
    restartKey: Int,
    onScore: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
) {
    val state = remember(restartKey) { GeoState().also { it.ensureObstacles() } }
    var tick by remember(restartKey) { mutableLongStateOf(0L) }
    val runningNow by rememberUpdatedState(running)
    val scoreCb by rememberUpdatedState(onScore)
    val overCb by rememberUpdatedState(onGameOver)
    val bug = rememberBugdroid("bug19")

    LaunchedEffect(restartKey) { scoreCb(0) }
    LaunchedEffect(running, restartKey) {
        if (!running) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameMillis { frame ->
                val dt = if (last == 0L) 0f else min(0.05f, (frame - last) / 1000f)
                last = frame
                if (dt > 0f && !state.over) {
                    state.level = 1 + (state.distance / 120f).toInt()
                    state.distance += state.speed() * dt
                    state.ensureObstacles()

                    if (state.pressed && state.grounded) {
                        state.vy = 11.5f
                        state.grounded = false
                    }
                    if (!state.grounded) {
                        val prevY = state.y
                        state.vy -= 32f * dt
                        state.y += state.vy * dt
                        state.rotation += 250f * dt
                        // Land on top of a block when falling onto it.
                        if (state.vy <= 0f) {
                            val block = state.obstacles.firstOrNull {
                                it.kind == 1 && state.distance + 0.35f > it.x &&
                                    state.distance - 0.35f < it.x + it.w &&
                                    prevY >= it.h - 0.3f && state.y <= it.h
                            }
                            if (block != null) {
                                state.y = block.h
                                state.vy = 0f
                                state.grounded = true
                                state.rotation = 0f
                            }
                        }
                        if (!state.grounded && state.y <= 0f) {
                            state.y = 0f
                            state.vy = 0f
                            state.grounded = true
                            state.rotation = 0f
                        }
                    } else if (state.y > 0f) {
                        // Walked off the edge of a block.
                        val supported = state.obstacles.any {
                            it.kind == 1 && abs(it.h - state.y) < 0.05f &&
                                state.distance + 0.35f > it.x && state.distance - 0.35f < it.x + it.w
                        }
                        if (!supported) {
                            state.grounded = false
                            state.vy = 0f
                        }
                    }

                    // Collision (slightly forgiving hitboxes).
                    val px0 = state.distance - 0.32f
                    val px1 = state.distance + 0.32f
                    val py1 = state.y + 0.85f
                    val crashed = state.obstacles.any { o ->
                        if (o.kind == 0) {
                            px1 > o.x + 0.22f && px0 < o.x + o.w - 0.22f &&
                                state.y < o.h * 0.72f && py1 > 0f
                        } else {
                            px1 > o.x + 0.05f && px0 < o.x + o.w - 0.05f &&
                                state.y < o.h - 0.28f && py1 > 0f
                        }
                    }
                    val newScore = state.distance.toInt()
                    if (newScore != state.score) {
                        state.score = newScore
                        scoreCb(newScore)
                    }
                    if (crashed) {
                        state.over = true
                        overCb(state.score)
                    }
                }
                tick++
            }
        }
    }

    Column(Modifier.fillMaxSize().background(ArcadeBg)) {
        val frameTick = tick
        ArcadeHud(R.string.game_score to state.score, R.string.game_level to state.level)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(restartKey) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: continue
                            state.pressed = runningNow && change.pressed
                            change.consume()
                        }
                    }
                },
            ) {
                val frameTick = tick
                val scale = min(size.width / 14f, size.height / 9f)
                val groundY = size.height * 0.78f
                val playerX = size.width * 0.2f
                fun sx(worldX: Float) = playerX + (worldX - state.distance) * scale

                // Parallax skyline.
                val buildingW = 3.2f * scale
                val offset = (state.distance * 0.35f * scale) % buildingW
                var bx = -offset
                var bi = (state.distance * 0.35f / 3.2f).toInt()
                while (bx < size.width) {
                    val bh = size.height * (0.16f + ((bi * 37) % 10) / 10f * 0.2f)
                    drawRect(Color(0xFF232947), Offset(bx, groundY - bh), Size(buildingW - 6f, bh))
                    bx += buildingW
                    bi++
                }
                // Ground with scrolling grid.
                drawRect(ArcadePanel, Offset(0f, groundY), Size(size.width, size.height - groundY))
                drawLine(ArcadeAccent, Offset(0f, groundY), Offset(size.width, groundY), 3f)
                val gridOff = (state.distance % 1f) * scale
                var gx = -gridOff
                while (gx < size.width) {
                    drawLine(Color(0xFF2A3050), Offset(gx, groundY), Offset(gx, size.height), 2f)
                    gx += scale
                }
                // Obstacles.
                for (o in state.obstacles) {
                    val ox = sx(o.x)
                    if (ox > size.width || ox + o.w * scale < 0f) continue
                    if (o.kind == 0) {
                        val path = Path().apply {
                            moveTo(ox, groundY)
                            lineTo(ox + o.w * scale / 2f, groundY - o.h * scale)
                            lineTo(ox + o.w * scale, groundY)
                            close()
                        }
                        drawPath(path, Color(0xFFEF5350))
                        drawPath(path, Color(0xFFFFCDD2), style = Stroke(2f))
                    } else {
                        val top = groundY - o.h * scale
                        drawRoundRect(
                            Color(0xFF5C6BC0), Offset(ox, top),
                            Size(o.w * scale, o.h * scale), CornerRadius(6f, 6f),
                        )
                        drawRoundRect(
                            Color(0xFF9FA8DA), Offset(ox, top),
                            Size(o.w * scale, o.h * scale), CornerRadius(6f, 6f),
                            style = Stroke(2.5f),
                        )
                    }
                }
                // Player.
                val playerCenter = Offset(playerX, groundY - state.y * scale - 0.55f * scale)
                if (bug != null) {
                    withTransform({ rotate(state.rotation % 360f, playerCenter) }) {
                        drawBugdroid(bug, playerCenter, 1.15f * scale)
                    }
                } else {
                    drawCircle(ArcadeAccent, 0.5f * scale, playerCenter)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// JumpDroid — hold to charge, release to leap to the next platform.
// Design units: the view is 400 units wide; y grows upwards.
// ---------------------------------------------------------------------------

private class JumpPlatform(val x: Float, val y: Float, val w: Float)

private class JumpState {
    val platforms = mutableListOf(JumpPlatform(-60f, 0f, 130f))
    var px = 0f
    var py = 0f                // feet
    var vx = 0f
    var vy = 0f
    var charging = false
    var charge = 0f            // 0..1
    var flying = false
    var standingOn = 0         // index into platforms
    var score = 0
    var camX = -110f
    var camY = 0f
    var over = false

    init { ensurePlatforms() }

    fun ensurePlatforms() {
        while (platforms.last().x < px + 1000f) {
            val last = platforms.last()
            val gap = 60f + Random.nextFloat() * 150f
            val w = 68f + Random.nextFloat() * 44f
            val y = (last.y + (Random.nextFloat() * 140f - 70f)).coerceIn(-160f, 220f)
            platforms += JumpPlatform(last.x + last.w + gap, y, w)
        }
    }
}

@Composable
fun JumpDroidGame(
    running: Boolean,
    restartKey: Int,
    onScore: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
) {
    val state = remember(restartKey) { JumpState() }
    var tick by remember(restartKey) { mutableLongStateOf(0L) }
    val runningNow by rememberUpdatedState(running)
    val scoreCb by rememberUpdatedState(onScore)
    val overCb by rememberUpdatedState(onGameOver)
    val bug = rememberBugdroid("bug05")

    LaunchedEffect(restartKey) { scoreCb(0) }
    LaunchedEffect(running, restartKey) {
        if (!running) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameMillis { frame ->
                val dt = if (last == 0L) 0f else min(0.05f, (frame - last) / 1000f)
                last = frame
                if (dt > 0f && !state.over) {
                    if (state.charging) {
                        state.charge = min(1f, state.charge + dt / 0.9f)
                    }
                    if (state.flying) {
                        val prevY = state.py
                        state.vy -= 1000f * dt
                        state.px += state.vx * dt
                        state.py += state.vy * dt
                        if (state.vy <= 0f) {
                            val idx = state.platforms.indexOfFirst { p ->
                                state.px >= p.x - 4f && state.px <= p.x + p.w + 4f &&
                                    prevY >= p.y - 1f && state.py <= p.y
                            }
                            if (idx >= 0) {
                                state.py = state.platforms[idx].y
                                state.flying = false
                                state.vx = 0f
                                state.vy = 0f
                                state.standingOn = idx
                                if (idx > state.score) {
                                    state.score = idx
                                    scoreCb(idx)
                                }
                                state.ensurePlatforms()
                            }
                        }
                        val floor = state.platforms[state.standingOn].y - 320f
                        if (state.flying && state.py < floor) {
                            state.over = true
                            overCb(state.score)
                        }
                    }
                    // Smooth camera.
                    val targetX = state.px - 110f
                    val targetY = if (state.flying) state.py else state.platforms[state.standingOn].y
                    val k = min(1f, dt * 5f)
                    state.camX += (targetX - state.camX) * k
                    state.camY += (targetY - state.camY) * k
                }
                tick++
            }
        }
    }

    Column(Modifier.fillMaxSize().background(ArcadeBg)) {
        val frameTick = tick
        ArcadeHud(R.string.game_score to state.score)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(restartKey) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: continue
                            if (runningNow && !state.over && !state.flying) {
                                if (change.pressed && !state.charging) {
                                    state.charging = true
                                    state.charge = 0f
                                } else if (!change.pressed && state.charging) {
                                    state.charging = false
                                    val p = state.charge
                                    state.vx = 120f + 185f * p
                                    state.vy = 245f + 265f * p
                                    state.flying = true
                                    state.charge = 0f
                                }
                            }
                            change.consume()
                        }
                    }
                },
            ) {
                val frameTick = tick
                val scale = size.width / 400f
                fun sx(wx: Float) = (wx - state.camX) * scale
                fun sy(wy: Float) = size.height * 0.72f - (wy - state.camY) * scale

                // Distant dots for depth.
                for (i in 0 until 24) {
                    val dx = ((i * 173f - state.camX * 0.3f) % (size.width + 40f) + size.width + 40f) % (size.width + 40f) - 20f
                    val dy = (i * 97f) % (size.height * 0.6f)
                    drawCircle(Color(0xFF2A3050), 3f, Offset(dx, dy))
                }
                // Platforms: slab + pillar fading down.
                for ((i, p) in state.platforms.withIndex()) {
                    val x = sx(p.x)
                    val y = sy(p.y)
                    if (x + p.w * scale < 0f || x > size.width) continue
                    drawRect(
                        Color(0xFF39406B), Offset(x + 6f, y + 16f),
                        Size(p.w * scale - 12f, size.height - y),
                    )
                    drawRoundRect(
                        if (i == state.standingOn) ArcadeAccent else Color(0xFF7986CB),
                        Offset(x, y), Size(p.w * scale, 16f), CornerRadius(7f, 7f),
                    )
                }
                // Trajectory preview while charging.
                if (state.charging) {
                    var tx = state.px
                    var ty = state.py
                    val tvx = 120f + 185f * state.charge
                    var tvy = 245f + 265f * state.charge
                    val step = 0.045f
                    repeat(22) {
                        tvy -= 1000f * step
                        tx += tvx * step
                        ty += tvy * step
                        drawCircle(Color.White.copy(alpha = 0.55f), 3.5f, Offset(sx(tx), sy(ty)))
                    }
                    // Charge bar above the player.
                    val barW = 90f * scale
                    val barX = sx(state.px) - barW / 2f
                    val barY = sy(state.py) - 96f * scale
                    drawRoundRect(Color(0xFF2A3050), Offset(barX, barY), Size(barW, 10f), CornerRadius(5f, 5f))
                    drawRoundRect(
                        if (state.charge > 0.85f) Color(0xFFEF5350) else ArcadeAccent,
                        Offset(barX, barY), Size(barW * state.charge, 10f), CornerRadius(5f, 5f),
                    )
                }
                // Player (squashes a little while charging).
                val squash = if (state.charging) 1f - state.charge * 0.25f else 1f
                val playerH = 62f * scale * squash
                val jumpCenter = Offset(sx(state.px), sy(state.py) - playerH / 2f)
                if (bug != null) drawBugdroid(bug, jumpCenter, playerH)
                else drawCircle(ArcadeAccent, playerH / 2f, jumpCenter)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Arkanoid — drag the paddle, break bricks, catch falling bonuses.
// Design space 400x640, letterboxed into the canvas.
// ---------------------------------------------------------------------------

private class ArkBrick(val col: Int, val row: Int, var hp: Int, val maxHp: Int)
private class ArkBonus(var x: Float, var y: Float, val type: Int) // 0 wide, 1 life, 2 slow

private val ArkLayouts = listOf(
    listOf(
        "1111111111",
        "1222222221",
        "1233333321",
        "1222222221",
        "1111111111",
    ),
    listOf(
        "1.1.1.1.1.",
        ".2.2.2.2.2",
        "1.1.3.1.1.",
        ".2.2.2.2.2",
        "1.1.1.1.1.",
        "..111111..",
    ),
    listOf(
        "3333333333",
        "3........3",
        "3.222222.3",
        "3.2....2.3",
        "3.222222.3",
        "3........3",
        "1111111111",
    ),
    listOf(
        "..111111..",
        ".12222221.",
        "1233333321",
        "123X33X321",
        ".12222221.",
        "..111111..",
        "...1111...",
    ),
)

private class ArkState {
    var paddleX = 200f
    var paddleW = 84f
    var wideTimer = 0f
    var slowTimer = 0f
    var ballX = 200f
    var ballY = 584f
    var ballVX = 0f
    var ballVY = 0f
    var stuck = true
    var lives = 3
    var score = 0
    var level = 1
    var over = false
    val bricks = mutableListOf<ArkBrick>()
    val bonuses = mutableListOf<ArkBonus>()

    init { loadLevel(1) }

    fun loadLevel(lvl: Int) {
        level = lvl
        bricks.clear()
        bonuses.clear()
        val layout = ArkLayouts[(lvl - 1) % ArkLayouts.size]
        layout.forEachIndexed { row, line ->
            line.forEachIndexed { col, ch ->
                val hp = when (ch) {
                    '1' -> 1; '2' -> 2; '3' -> 3; 'X' -> 99; else -> 0
                }
                if (hp > 0) bricks += ArkBrick(col, row, hp, hp)
            }
        }
        stuck = true
        paddleW = 84f
        wideTimer = 0f
        slowTimer = 0f
    }

    fun ballSpeed(): Float =
        (300f + (level - 1) * 22f) * if (slowTimer > 0f) 0.62f else 1f

    fun launch() {
        if (!stuck) return
        stuck = false
        val angle = -0.5f + Random.nextFloat() * 1.0f // radians from vertical
        val speed = ballSpeed()
        ballVX = speed * kotlin.math.sin(angle)
        ballVY = -speed * kotlin.math.cos(angle)
    }
}

private const val ARK_W = 400f
private const val ARK_H = 640f
private const val ARK_PADDLE_Y = 596f
private const val ARK_BRICK_TOP = 64f
private const val ARK_BRICK_W = 36f
private const val ARK_BRICK_H = 18f
private const val ARK_BRICK_GAP = 4f

@Composable
fun ArkanoidGame(
    running: Boolean,
    restartKey: Int,
    onScore: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
) {
    val state = remember(restartKey) { ArkState() }
    var tick by remember(restartKey) { mutableLongStateOf(0L) }
    val runningNow by rememberUpdatedState(running)
    val scoreCb by rememberUpdatedState(onScore)
    val overCb by rememberUpdatedState(onGameOver)
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val apple = rememberBugdroid("apple")
    val measurer = rememberTextMeasurer()

    LaunchedEffect(restartKey) { scoreCb(0) }
    LaunchedEffect(running, restartKey) {
        if (!running) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameMillis { frame ->
                val dt = if (last == 0L) 0f else min(0.05f, (frame - last) / 1000f)
                last = frame
                if (dt > 0f && !state.over) {
                    if (state.wideTimer > 0f) {
                        state.wideTimer -= dt
                        if (state.wideTimer <= 0f) state.paddleW = 84f
                    }
                    if (state.slowTimer > 0f) state.slowTimer -= dt

                    if (state.stuck) {
                        state.ballX = state.paddleX
                        state.ballY = ARK_PADDLE_Y - 12f
                    } else {
                        // Keep speed magnitude at the level/slow target.
                        val mag = hypot(state.ballVX, state.ballVY)
                        if (mag > 0.01f) {
                            val target = state.ballSpeed()
                            state.ballVX = state.ballVX / mag * target
                            state.ballVY = state.ballVY / mag * target
                        }
                        val steps = max(1, ceil(state.ballSpeed() * dt / 5f).toInt())
                        val sdt = dt / steps
                        var lost = false
                        repeat(steps) {
                            if (lost) return@repeat
                            state.ballX += state.ballVX * sdt
                            state.ballY += state.ballVY * sdt
                            val r = 8f
                            if (state.ballX < r) { state.ballX = r; state.ballVX = abs(state.ballVX) }
                            if (state.ballX > ARK_W - r) { state.ballX = ARK_W - r; state.ballVX = -abs(state.ballVX) }
                            if (state.ballY < r) { state.ballY = r; state.ballVY = abs(state.ballVY) }
                            // Paddle bounce: angle depends on hit offset.
                            if (state.ballVY > 0f &&
                                state.ballY + r >= ARK_PADDLE_Y && state.ballY - r <= ARK_PADDLE_Y + 14f &&
                                abs(state.ballX - state.paddleX) <= state.paddleW / 2f + r
                            ) {
                                val offset = ((state.ballX - state.paddleX) / (state.paddleW / 2f))
                                    .coerceIn(-1f, 1f)
                                val angle = offset * 1.05f
                                val speed = state.ballSpeed()
                                state.ballVX = speed * kotlin.math.sin(angle)
                                state.ballVY = -speed * kotlin.math.cos(angle)
                                state.ballY = ARK_PADDLE_Y - r - 1f
                            }
                            // Bricks.
                            val brick = state.bricks.firstOrNull { b ->
                                val bx = ARK_BRICK_GAP + b.col * (ARK_BRICK_W + ARK_BRICK_GAP)
                                val by = ARK_BRICK_TOP + b.row * (ARK_BRICK_H + ARK_BRICK_GAP)
                                state.ballX + r > bx && state.ballX - r < bx + ARK_BRICK_W &&
                                    state.ballY + r > by && state.ballY - r < by + ARK_BRICK_H
                            }
                            if (brick != null) {
                                val bx = ARK_BRICK_GAP + brick.col * (ARK_BRICK_W + ARK_BRICK_GAP)
                                val by = ARK_BRICK_TOP + brick.row * (ARK_BRICK_H + ARK_BRICK_GAP)
                                val overlapX = min(state.ballX + r - bx, bx + ARK_BRICK_W - (state.ballX - r))
                                val overlapY = min(state.ballY + r - by, by + ARK_BRICK_H - (state.ballY - r))
                                if (overlapX < overlapY) state.ballVX = -state.ballVX
                                else state.ballVY = -state.ballVY
                                if (brick.hp < 90) {
                                    brick.hp--
                                    if (brick.hp <= 0) {
                                        state.bricks.remove(brick)
                                        state.score += 10 * brick.maxHp
                                        scoreCb(state.score)
                                        if (Random.nextFloat() < 0.18f) {
                                            state.bonuses += ArkBonus(
                                                bx + ARK_BRICK_W / 2f, by + ARK_BRICK_H,
                                                Random.nextInt(3),
                                            )
                                        }
                                    } else {
                                        state.score += 2
                                        scoreCb(state.score)
                                    }
                                }
                            }
                            if (state.ballY - r > ARK_H) lost = true
                        }
                        if (lost) {
                            state.lives--
                            state.bonuses.clear()
                            state.paddleW = 84f
                            state.wideTimer = 0f
                            state.slowTimer = 0f
                            if (state.lives <= 0) {
                                state.over = true
                                overCb(state.score)
                            } else {
                                state.stuck = true
                            }
                        } else if (state.bricks.none { it.hp < 90 }) {
                            state.score += 100
                            scoreCb(state.score)
                            state.loadLevel(state.level + 1)
                        }
                    }
                    // Falling bonuses.
                    val it = state.bonuses.iterator()
                    while (it.hasNext()) {
                        val bonus = it.next()
                        bonus.y += 150f * dt
                        val caught = bonus.y >= ARK_PADDLE_Y && bonus.y <= ARK_PADDLE_Y + 20f &&
                            abs(bonus.x - state.paddleX) <= state.paddleW / 2f + 10f
                        if (caught) {
                            when (bonus.type) {
                                0 -> { state.paddleW = 128f; state.wideTimer = 12f }
                                1 -> state.lives = min(5, state.lives + 1)
                                else -> state.slowTimer = 10f
                            }
                            it.remove()
                        } else if (bonus.y > ARK_H + 16f) {
                            it.remove()
                        }
                    }
                }
                tick++
            }
        }
    }

    Column(Modifier.fillMaxSize().background(ArcadeBg)) {
        val frameTick = tick
        ArcadeHud(
            R.string.game_score to state.score,
            R.string.game_level to state.level,
            R.string.game_lives to state.lives,
        )
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Canvas(
                Modifier.fillMaxSize().onSizeChanged { canvasSize = it }
                    .pointerInput(restartKey, canvasSize) {
                    val scale = min(size.width / ARK_W, size.height / ARK_H)
                    val originX = (size.width - ARK_W * scale) / 2f
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: continue
                            if (runningNow && !state.over && change.pressed) {
                                val designX = (change.position.x - originX) / scale
                                state.paddleX = designX.coerceIn(
                                    state.paddleW / 2f, ARK_W - state.paddleW / 2f,
                                )
                                if (state.stuck) state.launch()
                            }
                            change.consume()
                        }
                    }
                },
            ) {
                val frameTick = tick
                val scale = min(size.width / ARK_W, size.height / ARK_H)
                val originX = (size.width - ARK_W * scale) / 2f
                val originY = (size.height - ARK_H * scale) / 2f
                fun dx(x: Float) = originX + x * scale
                fun dy(y: Float) = originY + y * scale

                drawRect(ArcadePanel, Offset(dx(0f), dy(0f)), Size(ARK_W * scale, ARK_H * scale))
                // Bricks: colour by remaining hardness, cracks when damaged.
                for (b in state.bricks) {
                    val bx = ARK_BRICK_GAP + b.col * (ARK_BRICK_W + ARK_BRICK_GAP)
                    val by = ARK_BRICK_TOP + b.row * (ARK_BRICK_H + ARK_BRICK_GAP)
                    val color = when {
                        b.hp >= 90 -> Color(0xFF616161)
                        b.hp >= 3 -> Color(0xFFEF5350)
                        b.hp == 2 -> Color(0xFFFFA726)
                        else -> Color(0xFF66BB6A)
                    }
                    drawRoundRect(
                        color, Offset(dx(bx), dy(by)),
                        Size(ARK_BRICK_W * scale, ARK_BRICK_H * scale),
                        CornerRadius(4f * scale, 4f * scale),
                    )
                    if (b.hp < b.maxHp && b.hp < 90) {
                        drawLine(
                            Color.Black.copy(alpha = 0.45f),
                            Offset(dx(bx + 4f), dy(by + 3f)),
                            Offset(dx(bx + ARK_BRICK_W - 5f), dy(by + ARK_BRICK_H - 3f)),
                            2f,
                        )
                    }
                }
                // Bonuses: coloured capsules with a letter.
                for (bonus in state.bonuses) {
                    val (color, letter) = when (bonus.type) {
                        0 -> Color(0xFF42A5F5) to "W"
                        1 -> Color(0xFFEC407A) to "+"
                        else -> Color(0xFFAB47BC) to "S"
                    }
                    val center = Offset(dx(bonus.x), dy(bonus.y))
                    drawRoundRect(
                        color,
                        Offset(center.x - 15f * scale, center.y - 10f * scale),
                        Size(30f * scale, 20f * scale),
                        CornerRadius(10f * scale, 10f * scale),
                    )
                    val style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    val measured = measurer.measure(letter, style)
                    drawText(
                        measurer, letter,
                        Offset(center.x - measured.size.width / 2f, center.y - measured.size.height / 2f),
                        style,
                    )
                }
                // Paddle and ball (apple).
                drawRoundRect(
                    ArcadeAccent,
                    Offset(dx(state.paddleX - state.paddleW / 2f), dy(ARK_PADDLE_Y)),
                    Size(state.paddleW * scale, 14f * scale),
                    CornerRadius(7f * scale, 7f * scale),
                )
                if (!state.over) {
                    if (apple != null) {
                        drawBugdroid(apple, Offset(dx(state.ballX), dy(state.ballY)), 24f * scale)
                    } else {
                        drawCircle(Color.White, 8f * scale, Offset(dx(state.ballX), dy(state.ballY)))
                    }
                }
            }
        }
    }
}
