/* AEmulator Neo minigames, 2026-12-24: Angry Droids and Billiards. GPL-3.0; see NOTICE.md. */
package app.aemu.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aemu.R
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** "Score: 120" whether the string resource carries the number itself or is a bare label. */
private fun physicsLabel(formatted: String, value: Int): String =
    if (formatted.contains(value.toString())) formatted else "$formatted: $value"

// ---------------------------------------------------------------------------
// Angry Droids
// ---------------------------------------------------------------------------

private const val ANGRY_W = 1000f
private const val ANGRY_H = 600f
private const val ANGRY_GROUND = 540f
private const val ANGRY_GRAVITY = 900f
private val ANGRY_ANCHOR = Offset(150f, 438f)
private const val ANGRY_LEVELS = 3

private enum class AngryBugKind(
    val label: String,
    val radius: Float,
    val damage: Float,
    val speed: Float,
    val gravity: Float,
) {
    CLASSIC("Classic", 22f, 1f, 1f, 1f),
    HEAVY("Heavy", 28f, 2.4f, 0.92f, 1.05f),
    SWIFT("Swift", 18f, 0.85f, 1.35f, 0.82f),
    BOOM("Boom", 22f, 1.2f, 1.05f, 1f),
}

private fun angryKindFor(bugNo: Int): AngryBugKind =
    AngryBugKind.entries[(bugNo - 1) % AngryBugKind.entries.size]

/** kind: 0 glass, 1 wood, 2 stone. Axis-aligned; falls straight down when unsupported. */
private class AngryBlock(
    var x: Float,
    var y: Float,
    val w: Float,
    val h: Float,
    val kind: Int,
    var hp: Float,
) {
    val maxHp: Float = hp
    var vy: Float = 0f
    var cooldown: Float = 0f
    val right: Float get() = x + w
    val bottom: Float get() = y + h
    val points: Int get() = when (kind) { 0 -> 50; 1 -> 100; else -> 150 }
}

private class AngryApple(var x: Float, var y: Float) {
    val r: Float = 20f
    var vy: Float = 0f
    var alive: Boolean = true
    val bottom: Float get() = y + r
}

private class AngryParticle(
    var x: Float, var y: Float, var vx: Float, var vy: Float,
    var ttl: Float, val color: Color, val radius: Float,
)

private class AngryBlast(val x: Float, val y: Float, var ttl: Float)

private enum class AngryPhase { READY, FLYING, SETTLING, OVER }

private class AngryState {
    var level: Int = 1
    var score: Int = 0
    var bugsLeft: Int = 0
    var shotIndex: Int = 0
    var phase: AngryPhase = AngryPhase.READY
    val blocks = mutableListOf<AngryBlock>()
    val apples = mutableListOf<AngryApple>()
    val particles = mutableListOf<AngryParticle>()
    val blasts = mutableListOf<AngryBlast>()
    var dragging: Boolean = false
    var dragPos: Offset = ANGRY_ANCHOR
    var projPos: Offset = ANGRY_ANCHOR
    var projVel: Offset = Offset.Zero
    var projBugNo: Int = 1
    var projVisible: Boolean = false
    var flightTime: Float = 0f
    var lowSpeedTime: Float = 0f
    var settleTime: Float = 0f
    var gameOverSent: Boolean = false
    var viewW: Int = 0
    var viewH: Int = 0

    val currentBugNo: Int get() = (shotIndex % 19) + 1
    val currentKind: AngryBugKind get() = angryKindFor(currentBugNo)
    val projKind: AngryBugKind get() = angryKindFor(projBugNo)
    val applesAlive: Int get() = apples.count { it.alive }

    init { loadLevel(1) }

    fun loadLevel(n: Int) {
        level = n
        blocks.clear(); apples.clear(); particles.clear(); blasts.clear()
        phase = AngryPhase.READY
        dragging = false
        projVisible = false
        projPos = ANGRY_ANCHOR
        projVel = Offset.Zero
        fun block(x: Float, y: Float, w: Float, h: Float, kind: Int) {
            val hp = when (kind) { 0 -> 1f; 1 -> 2.2f; else -> 4.5f }
            blocks += AngryBlock(x, y, w, h, kind, hp)
        }
        fun apple(x: Float, y: Float) { apples += AngryApple(x, y) }
        when (n) {
            1 -> {
                bugsLeft = 4
                block(560f, 496f, 44f, 44f, 0)                 // glass crate
                block(650f, 450f, 18f, 90f, 1)                 // posts
                block(760f, 450f, 18f, 90f, 1)
                block(630f, 432f, 170f, 18f, 1)                // roof plank
                apple(714f, 520f)                              // under the roof
                apple(715f, 412f)                              // on the roof
                block(850f, 492f, 48f, 48f, 1)                 // crate stack
                block(850f, 444f, 48f, 48f, 0)
                apple(874f, 424f)
            }
            2 -> {
                bugsLeft = 5
                block(600f, 430f, 18f, 110f, 1)
                block(690f, 430f, 18f, 110f, 1)
                block(580f, 412f, 150f, 18f, 1)
                apple(654f, 520f)
                apple(655f, 392f)
                block(735f, 492f, 48f, 48f, 0)
                block(735f, 444f, 48f, 48f, 0)
                block(820f, 410f, 18f, 130f, 2)
                block(910f, 410f, 18f, 130f, 2)
                block(800f, 392f, 150f, 18f, 1)
                apple(874f, 520f)
                apple(875f, 372f)
            }
            else -> {
                bugsLeft = 6
                block(560f, 400f, 18f, 140f, 2)
                block(640f, 400f, 18f, 140f, 2)
                block(540f, 382f, 140f, 18f, 1)
                apple(609f, 520f)
                apple(610f, 362f)
                block(720f, 360f, 18f, 180f, 2)
                block(800f, 360f, 18f, 180f, 2)
                block(700f, 342f, 140f, 18f, 2)
                apple(769f, 520f)
                block(870f, 420f, 18f, 120f, 1)
                block(940f, 420f, 18f, 120f, 1)
                block(850f, 402f, 130f, 18f, 1)
                apple(914f, 382f)
            }
        }
    }
}

private fun angryAddScore(state: AngryState, points: Int, onScore: (Int) -> Unit) {
    if (points == 0) return
    state.score += points
    onScore(state.score)
}

private fun angryBurst(state: AngryState, x: Float, y: Float, color: Color, count: Int = 10) {
    val rnd = Random.Default
    repeat(count) {
        val a = rnd.nextFloat() * 6.2832f
        val sp = 60f + rnd.nextFloat() * 240f
        state.particles += AngryParticle(
            x, y, cos(a) * sp, sin(a) * sp - 80f,
            0.45f + rnd.nextFloat() * 0.4f, color, 3f + rnd.nextFloat() * 5f,
        )
    }
}

private fun angryDestroyBlock(state: AngryState, block: AngryBlock, onScore: (Int) -> Unit) {
    if (!state.blocks.remove(block)) return
    angryAddScore(state, block.points, onScore)
    val color = when (block.kind) {
        0 -> Color(0xFFB3E5FC); 1 -> Color(0xFFBCAAA4); else -> Color(0xFFB0BEC5)
    }
    angryBurst(state, block.x + block.w / 2f, block.y + block.h / 2f, color)
}

private fun angryDestroyApple(state: AngryState, apple: AngryApple, onScore: (Int) -> Unit) {
    if (!apple.alive) return
    apple.alive = false
    angryAddScore(state, 500, onScore)
    angryBurst(state, apple.x, apple.y, Color(0xFFEF5350), 14)
}

private fun angryExplode(state: AngryState, at: Offset, onScore: (Int) -> Unit) {
    state.blasts += AngryBlast(at.x, at.y, 0.45f)
    angryBurst(state, at.x, at.y, Color(0xFFFF9800), 22)
    angryBurst(state, at.x, at.y, Color(0xFFFFEB3B), 12)
    val radius = 150f
    for (block in state.blocks.toList()) {
        val cx = block.x + block.w / 2f
        val cy = block.y + block.h / 2f
        val dist = hypot(cx - at.x, cy - at.y)
        if (dist < radius + max(block.w, block.h) / 2f) {
            block.hp -= 3.4f * (1f - (dist / (radius + 90f)).coerceIn(0f, 0.85f))
            if (block.hp <= 0f) angryDestroyBlock(state, block, onScore)
        }
    }
    for (apple in state.apples) {
        if (apple.alive && hypot(apple.x - at.x, apple.y - at.y) < 135f) {
            angryDestroyApple(state, apple, onScore)
        }
    }
}

/** Lowest surface (smallest y) at or below [bottom] that overlaps [left]..[right]. */
private fun angrySurface(state: AngryState, left: Float, right: Float, bottom: Float, self: AngryBlock?): Float {
    var surface = ANGRY_GROUND
    for (b in state.blocks) {
        if (b === self) continue
        val overlap = min(right, b.right) - max(left, b.x)
        if (overlap > 10f && b.y >= bottom - 10f && b.y < surface) surface = b.y
    }
    return surface
}

private fun angryStepWorld(state: AngryState, dt: Float, onScore: (Int) -> Unit) {
    // Blocks fall when their support is gone; a hard landing hurts.
    for (block in state.blocks.toList()) {
        if (block.cooldown > 0f) block.cooldown -= dt
        val surface = angrySurface(state, block.x, block.right, block.bottom, block)
        if (block.bottom < surface - 1f) {
            block.vy += ANGRY_GRAVITY * dt
            block.y += block.vy * dt
            // A falling block crushes an apple it lands on.
            if (block.vy > 180f) {
                for (apple in state.apples) {
                    if (apple.alive &&
                        apple.x > block.x - apple.r && apple.x < block.right + apple.r &&
                        apple.y > block.y - apple.r && apple.y < block.bottom + apple.r
                    ) angryDestroyApple(state, apple, onScore)
                }
            }
            if (block.bottom >= surface) {
                block.y = surface - block.h
                if (block.vy > 470f) {
                    block.hp -= (block.vy - 380f) / 170f
                    if (block.hp <= 0f) angryDestroyBlock(state, block, onScore)
                }
                block.vy = 0f
            }
        } else {
            block.vy = 0f
        }
    }
    // Apples rest on blocks/ground and fall with their support.
    for (apple in state.apples) {
        if (!apple.alive) continue
        val surface = angrySurface(state, apple.x - 8f, apple.x + 8f, apple.bottom, null)
        if (apple.bottom < surface - 1f) {
            apple.vy += ANGRY_GRAVITY * dt
            apple.y += apple.vy * dt
            if (apple.bottom >= surface) {
                apple.y = surface - apple.r
                if (apple.vy > 560f) angryDestroyApple(state, apple, onScore)
                apple.vy = 0f
            }
        } else {
            apple.vy = 0f
        }
    }
    val pit = state.particles.iterator()
    while (pit.hasNext()) {
        val p = pit.next()
        p.ttl -= dt
        if (p.ttl <= 0f) { pit.remove(); continue }
        p.vy += ANGRY_GRAVITY * 0.7f * dt
        p.x += p.vx * dt
        p.y += p.vy * dt
    }
    val bit = state.blasts.iterator()
    while (bit.hasNext()) {
        val b = bit.next()
        b.ttl -= dt
        if (b.ttl <= 0f) bit.remove()
    }
}

private fun angryEndFlight(state: AngryState) {
    if (state.phase == AngryPhase.FLYING) {
        state.phase = AngryPhase.SETTLING
        state.settleTime = 0f
    }
}

private fun angryStep(
    state: AngryState, dt: Float,
    onScore: (Int) -> Unit, onGameOver: (Int) -> Unit,
) {
    if (state.phase == AngryPhase.OVER) {
        angryStepWorld(state, dt, onScore)
        return
    }
    if (state.phase == AngryPhase.FLYING) {
        state.flightTime += dt
        val kind = state.projKind
        val speed = state.projVel.getDistance()
        val subSteps = ceil(speed * dt / (kind.radius * 0.7f)).toInt().coerceIn(1, 10)
        val h = dt / subSteps
        var exploded = false
        repeat(subSteps) {
            if (exploded || state.phase != AngryPhase.FLYING) return@repeat
            state.projVel = Offset(
                state.projVel.x,
                state.projVel.y + ANGRY_GRAVITY * kind.gravity * h,
            )
            state.projPos += state.projVel * h
            val pos = state.projPos
            val vel = state.projVel
            val impact = vel.getDistance()
            // Apples first: a direct hit pops them.
            for (apple in state.apples) {
                if (apple.alive && hypot(pos.x - apple.x, pos.y - apple.y) < kind.radius + apple.r) {
                    if (kind == AngryBugKind.BOOM) {
                        angryExplode(state, pos, onScore)
                        exploded = true
                    } else {
                        angryDestroyApple(state, apple, onScore)
                        state.projVel = vel * 0.55f
                    }
                    break
                }
            }
            if (exploded) return@repeat
            // Circle vs axis-aligned blocks.
            for (block in state.blocks.toList()) {
                val p = state.projPos
                val closestX = p.x.coerceIn(block.x, block.right)
                val closestY = p.y.coerceIn(block.y, block.bottom)
                var nx = p.x - closestX
                var ny = p.y - closestY
                var dist = hypot(nx, ny)
                if (dist >= kind.radius) continue
                if (dist < 0.001f) { // centre inside the block: push out the short way
                    val left = p.x - block.x
                    val right = block.right - p.x
                    val top = p.y - block.y
                    val bottom = block.bottom - p.y
                    when (min(min(left, right), min(top, bottom))) {
                        left -> { nx = -1f; ny = 0f }
                        right -> { nx = 1f; ny = 0f }
                        top -> { nx = 0f; ny = -1f }
                        else -> { nx = 0f; ny = 1f }
                    }
                    dist = 1f
                } else {
                    nx /= dist; ny /= dist
                }
                if (kind == AngryBugKind.BOOM) {
                    angryExplode(state, p, onScore)
                    exploded = true
                    break
                }
                var destroyed = false
                if (impact > 140f && block.cooldown <= 0f) {
                    block.cooldown = 0.3f
                    block.hp -= (impact / 260f) * kind.damage
                    if (block.hp <= 0f) {
                        angryDestroyBlock(state, block, onScore)
                        destroyed = true
                    }
                }
                if (destroyed && kind == AngryBugKind.HEAVY) {
                    state.projVel = state.projVel * 0.82f // smashes through
                } else if (!destroyed) {
                    val v = state.projVel
                    val vn = v.x * nx + v.y * ny
                    if (vn < 0f) {
                        val rest = if (kind == AngryBugKind.HEAVY) 0.18f else 0.36f
                        state.projVel = Offset(
                            (v.x - (1f + rest) * vn * nx) * 0.72f,
                            (v.y - (1f + rest) * vn * ny) * 0.72f,
                        )
                    }
                    state.projPos = Offset(closestX + nx * kind.radius, closestY + ny * kind.radius)
                }
                break
            }
            if (exploded) return@repeat
            // Ground bounce and roll.
            val p2 = state.projPos
            if (p2.y + kind.radius > ANGRY_GROUND) {
                var vx = state.projVel.x
                var vy = state.projVel.y
                if (kind == AngryBugKind.BOOM && vy > 150f) {
                    angryExplode(state, Offset(p2.x, ANGRY_GROUND - kind.radius), onScore)
                    exploded = true
                    return@repeat
                }
                if (vy > 120f) {
                    vy = -vy * 0.38f
                    vx *= 0.78f
                } else {
                    vy = 0f
                }
                if (vy == 0f) {
                    val decel = 520f * h
                    vx = when {
                        vx > decel -> vx - decel
                        vx < -decel -> vx + decel
                        else -> 0f
                    }
                }
                state.projVel = Offset(vx, vy)
                state.projPos = Offset(p2.x, ANGRY_GROUND - kind.radius)
            }
        }
        if (exploded) {
            state.projVisible = false
            angryEndFlight(state)
        } else {
            val p = state.projPos
            val slow = state.projVel.getDistance() < 45f
            state.lowSpeedTime = if (slow) state.lowSpeedTime + dt else 0f
            val supported = p.y + kind.radius >= ANGRY_GROUND - 2f || state.blocks.any {
                abs(p.y + kind.radius - it.y) < 5f && p.x >= it.x && p.x <= it.right
            }
            // Resting on the ground/a roof, wedged somewhere, or simply spent.
            if ((slow && supported) || state.lowSpeedTime > 1.2f ||
                state.flightTime > 8f || p.x > ANGRY_W + 60f || p.x < -80f
            ) {
                angryEndFlight(state)
            }
        }
    }
    angryStepWorld(state, dt, onScore)
    if (state.phase == AngryPhase.SETTLING) {
        state.settleTime += dt
        val stillFalling = state.blocks.any { it.vy > 0f } ||
            state.apples.any { it.alive && it.vy > 0f }
        if ((state.settleTime > 0.7f && !stillFalling) || state.settleTime > 3f) {
            state.projVisible = false
            when {
                state.applesAlive == 0 -> {
                    angryAddScore(state, state.bugsLeft * 250, onScore) // unused droids
                    if (state.level >= ANGRY_LEVELS) {
                        state.phase = AngryPhase.OVER
                        if (!state.gameOverSent) {
                            state.gameOverSent = true
                            onGameOver(state.score)
                        }
                    } else {
                        state.loadLevel(state.level + 1)
                    }
                }
                state.bugsLeft <= 0 -> {
                    state.phase = AngryPhase.OVER
                    if (!state.gameOverSent) {
                        state.gameOverSent = true
                        onGameOver(state.score)
                    }
                }
                else -> {
                    state.phase = AngryPhase.READY
                    state.dragPos = ANGRY_ANCHOR
                }
            }
        }
    }
}

private fun angryClampPull(pos: Offset): Offset {
    var d = pos - ANGRY_ANCHOR
    d = Offset(d.x.coerceIn(-145f, 40f), d.y.coerceIn(-115f, 115f))
    val len = d.getDistance()
    if (len > 150f) d *= 150f / len
    val p = ANGRY_ANCHOR + d
    return Offset(p.x, min(p.y, ANGRY_GROUND - 24f))
}

private fun angryLaunch(state: AngryState) {
    val pull = ANGRY_ANCHOR - state.dragPos
    if (pull.getDistance() < 20f || state.bugsLeft <= 0) return
    val kind = state.currentKind
    state.projBugNo = state.currentBugNo
    state.projPos = state.dragPos
    state.projVel = pull * (7.2f * kind.speed)
    state.projVisible = true
    state.flightTime = 0f
    state.lowSpeedTime = 0f
    state.bugsLeft--
    state.shotIndex++
    state.phase = AngryPhase.FLYING
}

private fun DrawScope.angryDrawBug(img: ImageBitmap?, center: Offset, radius: Float) {
    if (img != null) {
        drawBugdroid(img, center, radius * 2.2f)
    } else {
        drawCircle(Color(0xFF7CB342), radius, center)
        drawCircle(Color.White, radius * 0.32f, center + Offset(-radius * 0.35f, -radius * 0.2f))
        drawCircle(Color.White, radius * 0.32f, center + Offset(radius * 0.35f, -radius * 0.2f))
        drawCircle(Color.Black, radius * 0.16f, center + Offset(-radius * 0.35f, -radius * 0.2f))
        drawCircle(Color.Black, radius * 0.16f, center + Offset(radius * 0.35f, -radius * 0.2f))
        drawLine(Color(0xFF33691E), center + Offset(-radius * 0.4f, -radius * 0.8f),
            center + Offset(-radius * 0.7f, -radius * 1.25f), 4f, StrokeCap.Round)
        drawLine(Color(0xFF33691E), center + Offset(radius * 0.4f, -radius * 0.8f),
            center + Offset(radius * 0.7f, -radius * 1.25f), 4f, StrokeCap.Round)
    }
}

private fun DrawScope.angryDrawApple(img: ImageBitmap?, apple: AngryApple) {
    val center = Offset(apple.x, apple.y)
    if (img != null) {
        drawBugdroid(img, center, apple.r * 2.2f)
    } else {
        drawCircle(Color(0xFFE53935), apple.r, center)
        drawCircle(Color.White.copy(alpha = 0.35f), apple.r * 0.35f,
            center + Offset(-apple.r * 0.35f, -apple.r * 0.4f))
        drawLine(Color(0xFF5D4037), center + Offset(0f, -apple.r * 0.85f),
            center + Offset(4f, -apple.r * 1.3f), 4f, StrokeCap.Round)
        drawCircle(Color(0xFF43A047), apple.r * 0.38f, center + Offset(apple.r * 0.45f, -apple.r * 1.15f))
    }
}

/**
 * Slingshot game: drag back from the loaded Bugdroid and release to launch it
 * at block structures sheltering apples. Bugdroids rotate through bug01..bug19;
 * every fourth kind is Heavy / Swift / Boom with different physics.
 */
@Composable
fun AngryDroidsGame(
    running: Boolean,
    restartKey: Int,
    onScore: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
) {
    val state = remember(restartKey) { AngryState() }
    val bugImages: List<ImageBitmap?> = (1..19).map { rememberBugdroid("bug%02d".format(it)) }
    val appleImage = rememberBugdroid("apple")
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
                if (dt > 0f) angryStep(state, dt, currentOnScore, currentOnGameOver)
                tick++
            }
        }
    }

    val scoreText = physicsLabel(stringResource(R.string.game_score, state.score), state.score)
    val levelText = physicsLabel(stringResource(R.string.game_level, state.level), state.level)

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(scoreText, style = MaterialTheme.typography.titleMedium)
            Text(levelText, style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val icon = bugImages.getOrNull(state.currentBugNo - 1)
                if (icon != null && state.phase == AngryPhase.READY) {
                    Image(icon, null, Modifier.size(28.dp))
                }
                Text(
                    " ${state.currentKind.label} ×${state.bugsLeft}",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (appleImage != null) Image(appleImage, null, Modifier.size(24.dp))
                Text(" ×${state.applesAlive}", style = MaterialTheme.typography.titleMedium)
            }
        }
        Canvas(
            Modifier.fillMaxWidth().weight(1f)
                .onSizeChanged { state.viewW = it.width; state.viewH = it.height }
                .pointerInput(running, restartKey) {
                    fun toWorld(p: Offset): Offset {
                        val s = min(size.width / ANGRY_W, size.height / ANGRY_H)
                        val ox = (size.width - ANGRY_W * s) / 2f
                        val oy = (size.height - ANGRY_H * s) / 2f
                        return Offset((p.x - ox) / s, (p.y - oy) / s)
                    }
                    detectDragGestures(
                        onDragStart = { p ->
                            if (running && state.phase == AngryPhase.READY) {
                                val w = toWorld(p)
                                if (w.x < 540f) {
                                    state.dragging = true
                                    state.dragPos = angryClampPull(w)
                                }
                            }
                        },
                        onDragEnd = {
                            if (state.dragging) {
                                state.dragging = false
                                if (running && state.phase == AngryPhase.READY) angryLaunch(state)
                                state.dragPos = ANGRY_ANCHOR
                            }
                        },
                        onDragCancel = {
                            state.dragging = false
                            state.dragPos = ANGRY_ANCHOR
                        },
                    ) { change, _ ->
                        change.consume()
                        if (state.dragging) state.dragPos = angryClampPull(toWorld(change.position))
                    }
                },
        ) {
            val s = min(size.width / ANGRY_W, size.height / ANGRY_H)
            val ox = (size.width - ANGRY_W * s) / 2f
            val oy = (size.height - ANGRY_H * s) / 2f
            withTransform({ translate(ox, oy); scale(s, s, Offset.Zero) }) {
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color(0xFF81D4FA), Color(0xFFE1F5FE)), 0f, ANGRY_H,
                    ),
                    Offset.Zero, Size(ANGRY_W, ANGRY_H),
                )
                drawCircle(Color(0xFFFFF59D), 42f, Offset(90f, 80f))
                drawCircle(Color(0xFFA5D6A7), 190f, Offset(240f, ANGRY_GROUND + 120f))
                drawCircle(Color(0xFF81C784), 230f, Offset(820f, ANGRY_GROUND + 140f))
                drawRect(Color(0xFF66BB6A), Offset(0f, ANGRY_GROUND), Size(ANGRY_W, ANGRY_H - ANGRY_GROUND))
                drawRect(Color(0xFF8D6E63), Offset(0f, ANGRY_GROUND + 14f), Size(ANGRY_W, ANGRY_H - ANGRY_GROUND - 14f))

                // Structures.
                for (block in state.blocks) {
                    val base = when (block.kind) {
                        0 -> Color(0xFFB3E5FC); 1 -> Color(0xFFA1887F); else -> Color(0xFF90A4AE)
                    }
                    val edge = when (block.kind) {
                        0 -> Color(0xFF4FC3F7); 1 -> Color(0xFF6D4C41); else -> Color(0xFF546E7A)
                    }
                    val topLeft = Offset(block.x, block.y)
                    val blockSize = Size(block.w, block.h)
                    drawRoundRect(base, topLeft, blockSize, CornerRadius(4f, 4f))
                    if (block.w > block.h * 2f) {
                        drawLine(edge.copy(alpha = 0.5f), Offset(block.x + 6f, block.y + block.h / 2f),
                            Offset(block.right - 6f, block.y + block.h / 2f), 2f)
                    } else if (block.h > block.w * 2f) {
                        drawLine(edge.copy(alpha = 0.5f), Offset(block.x + block.w / 2f, block.y + 6f),
                            Offset(block.x + block.w / 2f, block.bottom - 6f), 2f)
                    }
                    drawRoundRect(edge, topLeft, blockSize, CornerRadius(4f, 4f), style = Stroke(3f))
                    val damage = 1f - (block.hp / block.maxHp).coerceIn(0f, 1f)
                    if (damage > 0.15f) {
                        val crack = Color.Black.copy(alpha = 0.45f * damage + 0.15f)
                        drawLine(crack, topLeft + Offset(4f, 4f),
                            topLeft + Offset(block.w * damage, block.h * 0.7f), 2f)
                        drawLine(crack, topLeft + Offset(block.w - 4f, 6f),
                            topLeft + Offset(block.w * (1f - damage * 0.7f), block.h - 5f), 2f)
                    }
                }
                for (apple in state.apples) {
                    if (apple.alive) angryDrawApple(appleImage, apple)
                }

                // Slingshot.
                val wood = Color(0xFF5D4037)
                drawLine(wood, Offset(150f, ANGRY_GROUND), Offset(150f, 458f), 14f, StrokeCap.Round)
                drawLine(wood, Offset(150f, 470f), Offset(130f, 430f), 11f, StrokeCap.Round)
                drawLine(wood, Offset(150f, 470f), Offset(170f, 430f), 11f, StrokeCap.Round)

                if (state.phase == AngryPhase.READY && state.bugsLeft > 0) {
                    val bugPos = if (state.dragging) state.dragPos else ANGRY_ANCHOR
                    if (state.dragging) {
                        val band = Color(0xFF4E342E)
                        drawLine(band, Offset(130f, 430f), bugPos, 6f, StrokeCap.Round)
                        drawLine(band, Offset(170f, 430f), bugPos, 6f, StrokeCap.Round)
                        // Trajectory preview.
                        val kind = state.currentKind
                        var p = bugPos
                        var v = (ANGRY_ANCHOR - bugPos) * (7.2f * kind.speed)
                        repeat(24) {
                            val step = 0.085f
                            v = Offset(v.x, v.y + ANGRY_GRAVITY * kind.gravity * step)
                            p += v * step
                            if (p.y < ANGRY_GROUND) {
                                drawCircle(Color.White.copy(alpha = 0.75f), 5f, p)
                            }
                        }
                    }
                    angryDrawBug(
                        bugImages.getOrNull(state.currentBugNo - 1), bugPos, state.currentKind.radius,
                    )
                    // Queued droids waiting on the grass.
                    for (i in 1 until state.bugsLeft) {
                        val no = ((state.shotIndex + i) % 19) + 1
                        angryDrawBug(
                            bugImages.getOrNull(no - 1),
                            Offset(42f + (i - 1) * 38f, ANGRY_GROUND - 17f), 15f,
                        )
                    }
                }
                if (state.projVisible) {
                    angryDrawBug(
                        bugImages.getOrNull(state.projBugNo - 1),
                        state.projPos, state.projKind.radius,
                    )
                }
                for (blast in state.blasts) {
                    val t = 1f - (blast.ttl / 0.45f).coerceIn(0f, 1f)
                    drawCircle(Color(0xFFFF9800).copy(alpha = 0.55f * (1f - t)),
                        30f + 120f * t, Offset(blast.x, blast.y))
                    drawCircle(Color(0xFFFFEB3B).copy(alpha = 0.7f * (1f - t)),
                        16f + 60f * t, Offset(blast.x, blast.y))
                }
                for (p in state.particles) {
                    drawCircle(p.color.copy(alpha = (p.ttl * 1.6f).coerceIn(0f, 1f)),
                        p.radius, Offset(p.x, p.y))
                }
                if (state.phase == AngryPhase.OVER) {
                    drawRect(Color.Black.copy(alpha = 0.25f), Offset.Zero, Size(ANGRY_W, ANGRY_H))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Billiards (player vs CPU)
// ---------------------------------------------------------------------------

private const val BIL_W = 1000f
private const val BIL_H = 560f
private const val BIL_L = 70f
private const val BIL_T = 70f
private const val BIL_R = 930f
private const val BIL_B = 490f
private const val BIL_BALL_R = 16f
private const val BIL_POCKET_R = 26f

private val BIL_POCKETS = listOf(
    Offset(BIL_L, BIL_T), Offset((BIL_L + BIL_R) / 2f, BIL_T), Offset(BIL_R, BIL_T),
    Offset(BIL_L, BIL_B), Offset((BIL_L + BIL_R) / 2f, BIL_B), Offset(BIL_R, BIL_B),
)

private val BIL_COLORS = listOf(
    Color(0xFFFDD835), Color(0xFF1E88E5), Color(0xFFE53935), Color(0xFF8E24AA),
    Color(0xFFFB8C00), Color(0xFF43A047), Color(0xFF6D1B1B),
)

private class BilliardBall(val id: Int, var pos: Offset) {
    var vel: Offset = Offset.Zero
    var active: Boolean = true
    val isCue: Boolean get() = id == 0
}

private enum class BilliardsPhase { AIMING, ROLLING, CPU_WAIT, OVER }

private class BilliardsState {
    val balls = mutableListOf<BilliardBall>()
    var playerScore: Int = 0
    var cpuScore: Int = 0
    var turn: Int = 0 // 0 player, 1 CPU
    var phase: BilliardsPhase = BilliardsPhase.AIMING
    var cpuTimer: Float = 0f
    var pocketedThisShot: Int = 0
    var cuePocketed: Boolean = false
    var dragging: Boolean = false
    var dragStart: Offset = Offset.Zero
    var dragCurrent: Offset = Offset.Zero
    var gameOverSent: Boolean = false
    var viewW: Int = 0
    var viewH: Int = 0

    val cue: BilliardBall get() = balls[0]
    val level: Int get() = 1 + (playerScore + cpuScore) / 2

    init {
        balls += BilliardBall(0, Offset(280f, 280f))
        val rack = listOf(
            Offset(650f, 280f),
            Offset(679f, 263f), Offset(679f, 297f),
            Offset(707f, 247f), Offset(707f, 280f), Offset(707f, 313f),
            Offset(736f, 280f),
        )
        val order = listOf(1, 3, 5, 7, 2, 4, 6)
        for (i in rack.indices) balls += BilliardBall(order[i], rack[i])
    }
}

private fun billiardsShoot(state: BilliardsState, velocity: Offset) {
    state.cue.vel = velocity
    state.pocketedThisShot = 0
    state.cuePocketed = false
    state.phase = BilliardsPhase.ROLLING
}

private fun billiardsRespotCue(state: BilliardsState) {
    val cue = state.cue
    var spot = Offset(280f, 280f)
    outer@ for (dx in 0..12) {
        for (dy in -6..6) {
            val candidate = Offset(280f - dx * 18f, 280f + dy * 34f)
            if (candidate.x < BIL_L + BIL_BALL_R || candidate.y < BIL_T + BIL_BALL_R ||
                candidate.y > BIL_B - BIL_BALL_R
            ) continue
            val free = state.balls.none {
                it.active && !it.isCue &&
                    hypot(it.pos.x - candidate.x, it.pos.y - candidate.y) < BIL_BALL_R * 2f + 4f
            }
            if (free) { spot = candidate; break@outer }
        }
    }
    cue.pos = spot
    cue.vel = Offset.Zero
    cue.active = true
}

private fun billiardsSegmentDistance(p: Offset, a: Offset, b: Offset): Float {
    val ab = b - a
    val len2 = ab.x * ab.x + ab.y * ab.y
    if (len2 < 0.001f) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * ab.x + (p.y - a.y) * ab.y) / len2).coerceIn(0f, 1f)
    val proj = a + ab * t
    return hypot(p.x - proj.x, p.y - proj.y)
}

/** CPU picks the easiest ball/pocket pair and aims at the ghost-ball spot, with level-scaled error. */
private fun billiardsCpuShoot(state: BilliardsState) {
    val cue = state.cue.pos
    var bestGhost: Offset? = null
    var bestCost = Float.MAX_VALUE
    var bestCut = 0f
    var bestDistance = 0f
    for (ball in state.balls) {
        if (!ball.active || ball.isCue) continue
        for (pocket in BIL_POCKETS) {
            val toPocket = pocket - ball.pos
            val pocketDist = toPocket.getDistance()
            if (pocketDist < 1f) continue
            val dir = toPocket / pocketDist
            val ghost = ball.pos - dir * (BIL_BALL_R * 2f)
            if (ghost.x < BIL_L + BIL_BALL_R || ghost.x > BIL_R - BIL_BALL_R ||
                ghost.y < BIL_T + BIL_BALL_R || ghost.y > BIL_B - BIL_BALL_R
            ) continue
            val toGhost = ghost - cue
            val ghostDist = toGhost.getDistance()
            if (ghostDist < 1f) continue
            val cut = (toGhost.x * dir.x + toGhost.y * dir.y) / ghostDist
            if (cut < 0.2f) continue
            val blocked = state.balls.any { other ->
                other.active && !other.isCue && other !== ball && (
                    billiardsSegmentDistance(other.pos, cue, ghost) < BIL_BALL_R * 2f - 3f ||
                        billiardsSegmentDistance(other.pos, ball.pos, pocket) < BIL_BALL_R * 2f - 3f
                    )
            }
            if (blocked) continue
            val cost = ghostDist + pocketDist * 1.2f + (1f - cut) * 420f
            if (cost < bestCost) {
                bestCost = cost
                bestGhost = ghost
                bestCut = cut
                bestDistance = ghostDist + pocketDist
            }
        }
    }
    val rnd = Random.Default
    val errorMaxDeg = (4.6f - state.level * 0.55f).coerceAtLeast(1.4f)
    val errorRad = (rnd.nextFloat() + rnd.nextFloat() - 1f) * errorMaxDeg * 0.0174533f
    val ghost = bestGhost
    if (ghost != null) {
        val base = atan2(ghost.y - cue.y, ghost.x - cue.x) + errorRad
        val speed = ((300f + bestDistance * 0.5f) / max(bestCut, 0.5f)).coerceIn(430f, 900f)
        billiardsShoot(state, Offset(cos(base), sin(base)) * speed)
    } else {
        // No clean pot: just strike the nearest ball.
        val target = state.balls.filter { it.active && !it.isCue }
            .minByOrNull { hypot(it.pos.x - cue.x, it.pos.y - cue.y) }
        if (target == null) {
            state.phase = BilliardsPhase.OVER
            return
        }
        val base = atan2(target.pos.y - cue.y, target.pos.x - cue.x) + errorRad * 1.6f
        billiardsShoot(state, Offset(cos(base), sin(base)) * 640f)
    }
}

private fun billiardsStep(
    state: BilliardsState, dt: Float,
    onScore: (Int) -> Unit, onGameOver: (Int) -> Unit,
) {
    when (state.phase) {
        BilliardsPhase.AIMING, BilliardsPhase.OVER -> return
        BilliardsPhase.CPU_WAIT -> {
            state.cpuTimer -= dt
            if (state.cpuTimer <= 0f) billiardsCpuShoot(state)
            return
        }
        BilliardsPhase.ROLLING -> Unit
    }
    val maxSpeed = state.balls.filter { it.active }.maxOfOrNull { it.vel.getDistance() } ?: 0f
    val subSteps = ceil(maxSpeed * dt / 8f).toInt().coerceIn(1, 24)
    val h = dt / subSteps
    repeat(subSteps) {
        for (ball in state.balls) {
            if (!ball.active || ball.vel == Offset.Zero) continue
            ball.pos += ball.vel * h
            // Pockets capture before the rails can bounce the ball away.
            val pocket = BIL_POCKETS.firstOrNull {
                hypot(ball.pos.x - it.x, ball.pos.y - it.y) < BIL_POCKET_R - 2f
            }
            if (pocket != null) {
                ball.active = false
                ball.vel = Offset.Zero
                if (ball.isCue) {
                    state.cuePocketed = true
                } else {
                    state.pocketedThisShot++
                    if (state.turn == 0) {
                        state.playerScore++
                        onScore(state.playerScore)
                    } else {
                        state.cpuScore++
                    }
                }
                continue
            }
            var vx = ball.vel.x
            var vy = ball.vel.y
            if (ball.pos.x < BIL_L + BIL_BALL_R && vx < 0f) {
                ball.pos = Offset(BIL_L + BIL_BALL_R, ball.pos.y); vx = -vx * 0.82f
            }
            if (ball.pos.x > BIL_R - BIL_BALL_R && vx > 0f) {
                ball.pos = Offset(BIL_R - BIL_BALL_R, ball.pos.y); vx = -vx * 0.82f
            }
            if (ball.pos.y < BIL_T + BIL_BALL_R && vy < 0f) {
                ball.pos = Offset(ball.pos.x, BIL_T + BIL_BALL_R); vy = -vy * 0.82f
            }
            if (ball.pos.y > BIL_B - BIL_BALL_R && vy > 0f) {
                ball.pos = Offset(ball.pos.x, BIL_B - BIL_BALL_R); vy = -vy * 0.82f
            }
            ball.vel = Offset(vx, vy)
        }
        // Elastic ball-ball collisions (equal masses).
        val active = state.balls.filter { it.active }
        for (i in active.indices) {
            for (j in i + 1 until active.size) {
                val a = active[i]
                val b = active[j]
                val delta = b.pos - a.pos
                val dist = delta.getDistance()
                if (dist >= BIL_BALL_R * 2f || dist < 0.001f) continue
                val n = delta / dist
                val rel = a.vel - b.vel
                val vn = rel.x * n.x + rel.y * n.y
                if (vn > 0f) {
                    val impulse = vn * (1f + 0.96f) / 2f
                    a.vel -= n * impulse
                    b.vel += n * impulse
                }
                val push = (BIL_BALL_R * 2f - dist) / 2f
                a.pos -= n * push
                b.pos += n * push
            }
        }
        // Rolling friction.
        for (ball in state.balls) {
            if (!ball.active) continue
            val speed = ball.vel.getDistance()
            if (speed < 9f) {
                ball.vel = Offset.Zero
            } else {
                val slowed = max(0f, speed - 180f * h)
                ball.vel *= slowed / speed
            }
        }
    }
    val anyMoving = state.balls.any { it.active && it.vel != Offset.Zero }
    if (anyMoving) return
    // Shot resolved.
    if (state.balls.none { it.active && !it.isCue }) {
        state.phase = BilliardsPhase.OVER
        if (!state.gameOverSent) {
            state.gameOverSent = true
            onGameOver(state.playerScore)
        }
        return
    }
    if (state.cuePocketed || !state.cue.active) billiardsRespotCue(state)
    val keepTurn = state.pocketedThisShot > 0 && !state.cuePocketed
    if (!keepTurn) state.turn = 1 - state.turn
    state.pocketedThisShot = 0
    state.cuePocketed = false
    if (state.turn == 0) {
        state.phase = BilliardsPhase.AIMING
    } else {
        state.phase = BilliardsPhase.CPU_WAIT
        state.cpuTimer = 0.9f
    }
}

/**
 * Pool against the CPU: drag in the direction of the shot (longer drag =
 * harder), release to strike. Potting a ball keeps the turn; a miss or a
 * pocketed cue ball hands over. The CPU aims at ghost-ball spots with an
 * error that shrinks as the level rises.
 */
@Composable
fun BilliardsGame(
    running: Boolean,
    restartKey: Int,
    onScore: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
) {
    val state = remember(restartKey) { BilliardsState() }
    val currentOnScore by rememberUpdatedState(onScore)
    val currentOnGameOver by rememberUpdatedState(onGameOver)
    var tick by remember(restartKey) { mutableIntStateOf(0) }
    val frame = tick
    val measurer = rememberTextMeasurer()

    LaunchedEffect(restartKey) { currentOnScore(0) }
    LaunchedEffect(running, restartKey) {
        if (!running) return@LaunchedEffect
        var last = -1L
        while (true) {
            withFrameMillis { now ->
                if (last < 0L) last = now
                val dt = ((now - last) / 1000f).coerceIn(0f, 0.05f)
                last = now
                if (dt > 0f) billiardsStep(state, dt, currentOnScore, currentOnGameOver)
                tick++
            }
        }
    }

    val scoreText = physicsLabel(stringResource(R.string.game_score, state.playerScore), state.playerScore)
    val levelText = physicsLabel(stringResource(R.string.game_level, state.level), state.level)
    val turnText = stringResource(
        if (state.turn == 0) R.string.game_your_turn else R.string.game_cpu_turn,
    )

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(scoreText, style = MaterialTheme.typography.titleMedium)
            Text(
                turnText,
                style = MaterialTheme.typography.titleMedium,
                color = if (state.turn == 0) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.error,
            )
            Text("CPU: ${state.cpuScore}", style = MaterialTheme.typography.titleMedium)
            Text(levelText, style = MaterialTheme.typography.titleMedium)
        }
        Canvas(
            Modifier.fillMaxWidth().weight(1f)
                .onSizeChanged { state.viewW = it.width; state.viewH = it.height }
                .pointerInput(running, restartKey) {
                    fun toWorld(p: Offset): Offset {
                        val s = min(size.width / BIL_W, size.height / BIL_H)
                        val ox = (size.width - BIL_W * s) / 2f
                        val oy = (size.height - BIL_H * s) / 2f
                        return Offset((p.x - ox) / s, (p.y - oy) / s)
                    }
                    detectDragGestures(
                        onDragStart = { p ->
                            if (running && state.phase == BilliardsPhase.AIMING && state.turn == 0) {
                                state.dragging = true
                                state.dragStart = toWorld(p)
                                state.dragCurrent = state.dragStart
                            }
                        },
                        onDragEnd = {
                            if (state.dragging) {
                                state.dragging = false
                                if (running && state.phase == BilliardsPhase.AIMING && state.turn == 0) {
                                    val drag = state.dragCurrent - state.dragStart
                                    val len = drag.getDistance()
                                    if (len >= 28f) {
                                        val power = (len / 280f).coerceIn(0f, 1f)
                                        billiardsShoot(state, drag / len * (200f + power * 1000f))
                                    }
                                }
                            }
                        },
                        onDragCancel = { state.dragging = false },
                    ) { change, _ ->
                        change.consume()
                        if (state.dragging) state.dragCurrent = toWorld(change.position)
                    }
                },
        ) {
            val s = min(size.width / BIL_W, size.height / BIL_H)
            val ox = (size.width - BIL_W * s) / 2f
            val oy = (size.height - BIL_H * s) / 2f
            withTransform({ translate(ox, oy); scale(s, s, Offset.Zero) }) {
                // Table.
                drawRoundRect(
                    Color(0xFF5D4037), Offset(38f, 38f), Size(BIL_W - 76f, BIL_H - 76f),
                    CornerRadius(36f, 36f),
                )
                drawRoundRect(
                    Color(0xFF2E7D32), Offset(BIL_L, BIL_T),
                    Size(BIL_R - BIL_L, BIL_B - BIL_T), CornerRadius(18f, 18f),
                )
                drawRoundRect(
                    Color(0xFF1B5E20), Offset(BIL_L, BIL_T),
                    Size(BIL_R - BIL_L, BIL_B - BIL_T), CornerRadius(18f, 18f),
                    style = Stroke(10f),
                )
                drawLine(
                    Color.White.copy(alpha = 0.25f), Offset(280f, BIL_T), Offset(280f, BIL_B), 3f,
                )
                drawCircle(Color.White.copy(alpha = 0.35f), 5f, Offset(650f, 280f))
                for (pocket in BIL_POCKETS) {
                    drawCircle(Color(0xFF3E2723), BIL_POCKET_R + 4f, pocket)
                    drawCircle(Color.Black, BIL_POCKET_R, pocket)
                }

                // Aim guide: dashed line to the first ball or rail, plus the cue stick.
                if (state.dragging && state.phase == BilliardsPhase.AIMING && state.cue.active) {
                    val drag = state.dragCurrent - state.dragStart
                    val len = drag.getDistance()
                    if (len > 12f) {
                        val dir = drag / len
                        val power = (len / 280f).coerceIn(0f, 1f)
                        var end = state.cue.pos + dir * (120f + power * 420f)
                        var hitBall = false
                        var d = BIL_BALL_R + 6f
                        while (d < 120f + power * 420f) {
                            val p = state.cue.pos + dir * d
                            if (p.x < BIL_L + BIL_BALL_R || p.x > BIL_R - BIL_BALL_R ||
                                p.y < BIL_T + BIL_BALL_R || p.y > BIL_B - BIL_BALL_R
                            ) { end = p; break }
                            if (state.balls.any {
                                    it.active && !it.isCue &&
                                        hypot(it.pos.x - p.x, it.pos.y - p.y) < BIL_BALL_R * 2f
                                }
                            ) { end = p; hitBall = true; break }
                            d += 6f
                        }
                        drawLine(
                            Color.White.copy(alpha = 0.85f),
                            state.cue.pos + dir * (BIL_BALL_R + 4f), end, 4f, StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
                        )
                        if (hitBall) {
                            drawCircle(Color.White.copy(alpha = 0.8f), BIL_BALL_R, end, style = Stroke(3f))
                        }
                        val stickNear = state.cue.pos - dir * (BIL_BALL_R + 16f + power * 60f)
                        val stickFar = state.cue.pos - dir * (BIL_BALL_R + 190f + power * 60f)
                        drawLine(Color(0xFFD7CCC8), stickNear, stickFar, 8f, StrokeCap.Round)
                        drawLine(Color(0xFF4E342E), stickFar, state.cue.pos - dir * (BIL_BALL_R + 260f + power * 60f), 10f, StrokeCap.Round)
                        // Power meter.
                        drawRoundRect(Color.Black.copy(alpha = 0.45f), Offset(BIL_L, BIL_B + 34f),
                            Size(320f, 16f), CornerRadius(8f, 8f))
                        drawRoundRect(
                            if (power < 0.65f) Color(0xFF66BB6A) else Color(0xFFEF5350),
                            Offset(BIL_L, BIL_B + 34f), Size(320f * power, 16f), CornerRadius(8f, 8f),
                        )
                    }
                }

                // Balls.
                val numberStyle = TextStyle(
                    color = Color.Black,
                    fontSize = (15f / density).sp,
                    fontWeight = FontWeight.Bold,
                )
                for (ball in state.balls) {
                    if (!ball.active) continue
                    drawCircle(Color.Black.copy(alpha = 0.3f), BIL_BALL_R, ball.pos + Offset(3f, 4f))
                    if (ball.isCue) {
                        drawCircle(Color.White, BIL_BALL_R, ball.pos)
                        drawCircle(Color(0xFFBDBDBD), BIL_BALL_R, ball.pos, style = Stroke(2f))
                    } else {
                        drawCircle(BIL_COLORS[(ball.id - 1) % BIL_COLORS.size], BIL_BALL_R, ball.pos)
                        drawCircle(Color.White, BIL_BALL_R * 0.58f, ball.pos)
                        val layout = measurer.measure(ball.id.toString(), numberStyle)
                        drawText(
                            layout,
                            topLeft = Offset(
                                ball.pos.x - layout.size.width / 2f,
                                ball.pos.y - layout.size.height / 2f,
                            ),
                        )
                    }
                    drawCircle(
                        Color.White.copy(alpha = 0.45f), BIL_BALL_R * 0.3f,
                        ball.pos + Offset(-BIL_BALL_R * 0.35f, -BIL_BALL_R * 0.4f),
                    )
                }
                if (state.phase == BilliardsPhase.OVER) {
                    drawRect(Color.Black.copy(alpha = 0.25f), Offset.Zero, Size(BIL_W, BIL_H))
                }
            }
        }
    }
}
