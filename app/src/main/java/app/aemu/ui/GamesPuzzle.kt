/* Puzzle minigames for AEmulator Neo, 2026-12-24. GPL-3.0; see NOTICE.md.
 *
 * Game2048 (swipe to merge), Tetramino (falling blocks with touch buttons)
 * and BrickBlast (drag shapes onto an 8x8 board). All three share the shell
 * contract: running=false pauses (state still drawn), a restartKey change
 * resets, onScore fires on every score change, onGameOver once.
 * The move/line/placement rules live in pure logic objects below so they
 * can be unit-tested without Compose.
 */
package app.aemu.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aemu.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

private val PuzzleBg = Color(0xFF10131F)
private val PuzzlePanel = Color(0xFF1B2033)
private val PuzzleCell = Color(0xFF262C47)
private val PuzzleText = Color(0xFFE8EAF6)

@Composable
private fun PuzzleHud(vararg items: Pair<Int, Int>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        items.forEachIndexed { i, (label, value) ->
            if (i > 0) Spacer(Modifier.width(16.dp))
            Text(
                text = stringResource(label, value),
                color = PuzzleText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 2048
// ---------------------------------------------------------------------------

/** Pure 2048 slide/merge logic. Board is 16 cells, row-major, 0 = empty. */
object Game2048Logic {
    /**
     * Slides the board in [dir] (0 = left, 1 = right, 2 = up, 3 = down),
     * merging equal neighbours once per move. Returns the new board and the
     * points gained; if the move changes nothing the board is identical
     * (equal contents) and the gain is 0.
     */
    fun move(board: List<Int>, dir: Int): Pair<List<Int>, Int> {
        require(board.size == 16) { "2048 board must have 16 cells" }
        val result = IntArray(16)
        var gained = 0
        for (line in 0 until 4) {
            // Cell indices of this row/column in the direction of movement.
            val indices = (0 until 4).map { i ->
                when (dir) {
                    0 -> line * 4 + i            // left: row, left to right
                    1 -> line * 4 + (3 - i)      // right
                    2 -> i * 4 + line            // up: column, top to bottom
                    else -> (3 - i) * 4 + line   // down
                }
            }
            val tiles = indices.map { board[it] }.filter { it != 0 }
            val merged = mutableListOf<Int>()
            var i = 0
            while (i < tiles.size) {
                if (i + 1 < tiles.size && tiles[i] == tiles[i + 1]) {
                    val value = tiles[i] * 2
                    merged += value
                    gained += value
                    i += 2
                } else {
                    merged += tiles[i]
                    i += 1
                }
            }
            indices.forEachIndexed { pos, cell ->
                result[cell] = merged.getOrElse(pos) { 0 }
            }
        }
        return result.toList() to gained
    }

    /** True when no cell is empty and no two neighbours can merge. */
    fun isGameOver(board: List<Int>): Boolean {
        if (board.any { it == 0 }) return false
        for (row in 0 until 4) {
            for (col in 0 until 4) {
                val v = board[row * 4 + col]
                if (col < 3 && board[row * 4 + col + 1] == v) return false
                if (row < 3 && board[(row + 1) * 4 + col] == v) return false
            }
        }
        return true
    }
}

private fun tile2048Color(value: Int): Color = when (value) {
    2 -> Color(0xFFEEE4DA); 4 -> Color(0xFFEDE0C8); 8 -> Color(0xFFF2B179)
    16 -> Color(0xFFF59563); 32 -> Color(0xFFF67C5F); 64 -> Color(0xFFF65E3B)
    128 -> Color(0xFFEDCF72); 256 -> Color(0xFFEDCC61); 512 -> Color(0xFFEDC850)
    1024 -> Color(0xFFEDC53F); 2048 -> Color(0xFFEDC22E)
    else -> Color(0xFF3C3A32)
}

private fun spawn2048(board: List<Int>): Pair<List<Int>, Int> {
    val empty = board.indices.filter { board[it] == 0 }
    if (empty.isEmpty()) return board to -1
    val index = empty.random()
    val value = if (Random.nextFloat() < 0.9f) 2 else 4
    return board.toMutableList().also { it[index] = value } to index
}

@Composable
fun Game2048(
    running: Boolean,
    restartKey: Int,
    onScore: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
) {
    var board by remember(restartKey) {
        val (first, _) = spawn2048(List(16) { 0 })
        val (second, _) = spawn2048(first)
        mutableStateOf(second)
    }
    var score by remember(restartKey) { mutableIntStateOf(0) }
    var over by remember(restartKey) { mutableStateOf(false) }
    var spawnIndex by remember(restartKey) { mutableIntStateOf(-1) }
    var spawnKey by remember(restartKey) { mutableIntStateOf(0) }
    var spawnScale by remember(restartKey) { mutableFloatStateOf(1f) }
    val runningNow by rememberUpdatedState(running)
    val scoreCb by rememberUpdatedState(onScore)
    val overCb by rememberUpdatedState(onGameOver)

    LaunchedEffect(restartKey) { scoreCb(0) }
    // Simple spawn animation: the new tile scales up from 30%.
    LaunchedEffect(spawnKey) {
        if (spawnKey == 0) return@LaunchedEffect
        var start = 0L
        while (true) {
            var done = false
            withFrameMillis { frame ->
                if (start == 0L) start = frame
                val t = min(1f, (frame - start) / 160f)
                spawnScale = 0.3f + 0.7f * t
                done = t >= 1f
            }
            if (done) break
        }
        spawnScale = 1f
    }

    fun doMove(dir: Int) {
        if (!runningNow || over) return
        val (moved, gained) = Game2048Logic.move(board, dir)
        if (moved == board) return
        val (withSpawn, index) = spawn2048(moved)
        board = withSpawn
        spawnIndex = index
        spawnKey++
        if (gained > 0) {
            score += gained
            scoreCb(score)
        }
        if (Game2048Logic.isGameOver(board)) {
            over = true
            overCb(score)
        }
    }

    Column(
        Modifier.fillMaxSize().background(PuzzleBg).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PuzzleHud(R.string.game_score to score)
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f)
                .background(PuzzlePanel, RoundedCornerShape(12.dp))
                .padding(6.dp)
                .pointerInput(restartKey) {
                    var accumulated = Offset.Zero
                    var fired = false
                    detectDragGestures(
                        onDragStart = { accumulated = Offset.Zero; fired = false },
                        onDragEnd = { accumulated = Offset.Zero; fired = false },
                        onDragCancel = { accumulated = Offset.Zero; fired = false },
                    ) { change, dragAmount ->
                        change.consume()
                        if (!fired) {
                            accumulated += dragAmount
                            if (max(abs(accumulated.x), abs(accumulated.y)) > 48f) {
                                fired = true
                                val dir = if (abs(accumulated.x) > abs(accumulated.y)) {
                                    if (accumulated.x > 0) 1 else 0
                                } else {
                                    if (accumulated.y > 0) 3 else 2
                                }
                                doMove(dir)
                            }
                        }
                    }
                },
        ) {
            Column(Modifier.fillMaxSize()) {
                for (row in 0 until 4) {
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        for (col in 0 until 4) {
                            val index = row * 4 + col
                            val value = board[index]
                            Box(
                                Modifier.weight(1f).fillMaxHeight().padding(4.dp)
                                    .graphicsLayer {
                                        val s = if (index == spawnIndex) spawnScale else 1f
                                        scaleX = s
                                        scaleY = s
                                    }
                                    .background(
                                        if (value == 0) PuzzleCell else tile2048Color(value),
                                        RoundedCornerShape(8.dp),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (value != 0) {
                                    Text(
                                        text = value.toString(),
                                        color = if (value <= 4) Color(0xFF776E65) else Color.White,
                                        fontSize = when {
                                            value < 100 -> 30.sp
                                            value < 1000 -> 24.sp
                                            else -> 19.sp
                                        },
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Tetramino — 10x20 falling blocks with on-screen buttons.
// Board cells: 0 = empty, 1..7 = piece colour index.
// ---------------------------------------------------------------------------

/** Pure line-clearing logic for Tetramino. */
object TetraminoLogic {
    /**
     * Removes every full row, pads with empty rows on top (keeping the same
     * height and width) and returns the new board plus how many rows were
     * cleared. Input rows are not mutated.
     */
    fun clearLines(board: List<IntArray>): Pair<List<IntArray>, Int> {
        if (board.isEmpty()) return board to 0
        val width = board.first().size
        val kept = board.filter { row -> row.any { it == 0 } }.map { it.copyOf() }
        val cleared = board.size - kept.size
        val padded = List(cleared) { IntArray(width) } + kept
        return padded to cleared
    }
}

private const val TET_W = 10
private const val TET_H = 20

private val TetPieces: List<List<Pair<Int, Int>>> = listOf(
    listOf(0 to 1, 1 to 1, 2 to 1, 3 to 1), // I
    listOf(1 to 0, 2 to 0, 1 to 1, 2 to 1), // O
    listOf(1 to 0, 0 to 1, 1 to 1, 2 to 1), // T
    listOf(1 to 0, 2 to 0, 0 to 1, 1 to 1), // S
    listOf(0 to 0, 1 to 0, 1 to 1, 2 to 1), // Z
    listOf(0 to 0, 0 to 1, 1 to 1, 2 to 1), // J
    listOf(2 to 0, 0 to 1, 1 to 1, 2 to 1), // L
)

private val TetColors = listOf(
    Color(0xFF26C6DA), Color(0xFFFFCA28), Color(0xFFAB47BC), Color(0xFF66BB6A),
    Color(0xFFEF5350), Color(0xFF42A5F5), Color(0xFFFFA726),
)

private class TetState {
    var board: List<IntArray> = List(TET_H) { IntArray(TET_W) }
    var bag = mutableListOf<Int>()
    var current = 0
    var cells: List<Pair<Int, Int>> = TetPieces[0]
    var x = 3
    var y = 0
    var next = 0
    var score = 0
    var lines = 0
    var level = 1
    var over = false
    var dropAcc = 0f

    init {
        current = drawFromBag()
        next = drawFromBag()
        spawn(current)
    }

    fun drawFromBag(): Int {
        if (bag.isEmpty()) bag = (0 until 7).shuffled().toMutableList()
        return bag.removeAt(bag.lastIndex)
    }

    fun spawn(type: Int) {
        current = type
        cells = TetPieces[type]
        x = 3
        y = if (type == 0) -1 else 0
        if (collides(cells, x, y)) over = true
    }

    fun collides(cells: List<Pair<Int, Int>>, px: Int, py: Int): Boolean =
        cells.any { (cx, cy) ->
            val bx = px + cx
            val by = py + cy
            bx < 0 || bx >= TET_W || by >= TET_H || (by >= 0 && board[by][bx] != 0)
        }

    fun ghostY(): Int {
        var gy = y
        while (!collides(cells, x, gy + 1)) gy++
        return gy
    }
}

@Composable
fun TetraminoGame(
    running: Boolean,
    restartKey: Int,
    onScore: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
) {
    val state = remember(restartKey) { TetState() }
    var tick by remember(restartKey) { mutableLongStateOf(0L) }
    val runningNow by rememberUpdatedState(running)
    val scoreCb by rememberUpdatedState(onScore)
    val overCb by rememberUpdatedState(onGameOver)

    fun addScore(points: Int) {
        if (points == 0) return
        state.score += points
        scoreCb(state.score)
    }

    fun lockPiece() {
        val newBoard = state.board.map { it.copyOf() }
        for ((cx, cy) in state.cells) {
            val bx = state.x + cx
            val by = state.y + cy
            if (by in 0 until TET_H && bx in 0 until TET_W) {
                newBoard[by][bx] = state.current + 1
            }
        }
        val (clearedBoard, cleared) = TetraminoLogic.clearLines(newBoard)
        state.board = clearedBoard
        if (cleared > 0) {
            val table = intArrayOf(0, 100, 300, 500, 800)
            addScore(table[min(cleared, 4)] * state.level)
            state.lines += cleared
            state.level = 1 + state.lines / 10
        }
        val type = state.next
        state.next = state.drawFromBag()
        state.spawn(type)
        state.dropAcc = 0f
        if (state.over) overCb(state.score)
        tick++
    }

    fun stepDown() {
        if (state.over) return
        if (!state.collides(state.cells, state.x, state.y + 1)) {
            state.y++
        } else {
            lockPiece()
        }
        tick++
    }

    fun move(dx: Int) {
        if (!runningNow || state.over) return
        if (!state.collides(state.cells, state.x + dx, state.y)) state.x += dx
        tick++
    }

    fun rotate() {
        if (!runningNow || state.over) return
        if (state.current == 1) return // O piece
        val rotated = state.cells.map { (cx, cy) -> (3 - cy) to cx }
            .let { cells ->
                // Normalise into a 4x4 box anchored like the spawn shapes.
                val minX = cells.minOf { it.first }
                val minY = cells.minOf { it.second }
                val width = cells.maxOf { it.first } - minX + 1
                val height = cells.maxOf { it.second } - minY + 1
                val offX = (4 - width) / 2 - minX
                val offY = (2 - height).coerceAtLeast(0) - minY
                cells.map { (cx, cy) -> (cx + offX) to (cy + offY) }
            }
        for (kick in intArrayOf(0, -1, 1, -2, 2)) {
            if (!state.collides(rotated, state.x + kick, state.y)) {
                state.cells = rotated
                state.x += kick
                break
            }
        }
        tick++
    }

    fun softDrop() {
        if (!runningNow || state.over) return
        if (!state.collides(state.cells, state.x, state.y + 1)) {
            state.y++
            addScore(1)
            state.dropAcc = 0f
        }
        tick++
    }

    fun hardDrop() {
        if (!runningNow || state.over) return
        val target = state.ghostY()
        addScore((target - state.y) * 2)
        state.y = target
        lockPiece()
    }

    LaunchedEffect(restartKey) { scoreCb(0) }
    LaunchedEffect(running, restartKey) {
        if (!running) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameMillis { frame ->
                val dt = if (last == 0L) 0f else min(0.05f, (frame - last) / 1000f)
                last = frame
                if (dt > 0f && !state.over) {
                    val interval = max(0.09f, 0.8f - (state.level - 1) * 0.07f)
                    state.dropAcc += dt
                    while (state.dropAcc >= interval && !state.over) {
                        state.dropAcc -= interval
                        stepDown()
                    }
                }
                tick++
            }
        }
    }

    Column(Modifier.fillMaxSize().background(PuzzleBg).padding(12.dp)) {
        val frameTick = tick
        PuzzleHud(R.string.game_score to state.score, R.string.game_level to state.level)
        Row(Modifier.fillMaxWidth().weight(1f)) {
            Canvas(Modifier.weight(1f).fillMaxHeight()) {
                val frameTick = tick
                val cell = min(size.width / TET_W, size.height / TET_H)
                val originX = (size.width - cell * TET_W) / 2f
                val originY = (size.height - cell * TET_H) / 2f
                drawRect(
                    PuzzlePanel, Offset(originX, originY),
                    Size(cell * TET_W, cell * TET_H),
                )
                fun drawCell(cx: Int, cy: Int, color: Color, alpha: Float = 1f) {
                    if (cy < 0) return
                    drawRoundRect(
                        color.copy(alpha = alpha),
                        Offset(originX + cx * cell + 1f, originY + cy * cell + 1f),
                        Size(cell - 2f, cell - 2f),
                        CornerRadius(cell * 0.18f, cell * 0.18f),
                    )
                }
                for (row in 0 until TET_H) {
                    for (col in 0 until TET_W) {
                        val v = state.board[row][col]
                        if (v != 0) drawCell(col, row, TetColors[v - 1])
                        else drawCell(col, row, PuzzleCell, 0.5f)
                    }
                }
                if (!state.over) {
                    val gy = state.ghostY()
                    for ((cx, cy) in state.cells) {
                        drawCell(state.x + cx, gy + cy, TetColors[state.current], 0.25f)
                    }
                    for ((cx, cy) in state.cells) {
                        drawCell(state.x + cx, state.y + cy, TetColors[state.current])
                    }
                }
            }
            Column(
                Modifier.width(84.dp).padding(start = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.game_next),
                    color = PuzzleText, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                )
                Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
                    val frameTick = tick
                    val cell = size.width / 4f
                    drawRoundRect(
                        PuzzlePanel, Offset.Zero, size,
                        CornerRadius(10f, 10f),
                    )
                    for ((cx, cy) in TetPieces[state.next]) {
                        drawRoundRect(
                            TetColors[state.next],
                            Offset(cx * cell + 1f, (cy + 1) * cell + 1f),
                            Size(cell - 2f, cell - 2f),
                            CornerRadius(cell * 0.18f, cell * 0.18f),
                        )
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val enabled = running && !state.over
            Button(onClick = { move(-1) }, enabled = enabled, modifier = Modifier.weight(1f)) {
                Text("◀", fontSize = 18.sp)
            }
            Button(onClick = { move(1) }, enabled = enabled, modifier = Modifier.weight(1f)) {
                Text("▶", fontSize = 18.sp)
            }
            Button(onClick = { rotate() }, enabled = enabled, modifier = Modifier.weight(1f)) {
                Text("⟳", fontSize = 18.sp)
            }
            Button(onClick = { softDrop() }, enabled = enabled, modifier = Modifier.weight(1f)) {
                Text("▼", fontSize = 18.sp)
            }
            Button(onClick = { hardDrop() }, enabled = enabled, modifier = Modifier.weight(1f)) {
                Text("⤓", fontSize = 18.sp)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// BrickBlast — drag one of three shapes onto an 8x8 board; full rows and
// columns clear. Game over when no remaining shape fits anywhere.
// ---------------------------------------------------------------------------

/** Pure placement logic for BrickBlast. Board is size*size, row-major. */
object BrickBlastLogic {
    /** True when [shape] (cell offsets) fits at board origin ([x], [y]). */
    fun canPlace(
        board: List<Boolean>,
        size: Int,
        shape: List<Pair<Int, Int>>,
        x: Int,
        y: Int,
    ): Boolean = shape.all { (cx, cy) ->
        val bx = x + cx
        val by = y + cy
        bx in 0 until size && by in 0 until size && !board[by * size + bx]
    }

    /** True when at least one of [shapes] fits somewhere on the board. */
    fun anyMove(
        board: List<Boolean>,
        size: Int,
        shapes: List<List<Pair<Int, Int>>>,
    ): Boolean = shapes.any { shape ->
        (0 until size).any { y ->
            (0 until size).any { x -> canPlace(board, size, shape, x, y) }
        }
    }
}

private const val BB_SIZE = 8

private val BrickBlastShapes: List<List<Pair<Int, Int>>> = listOf(
    listOf(0 to 0),
    listOf(0 to 0, 1 to 0),
    listOf(0 to 0, 0 to 1),
    listOf(0 to 0, 1 to 0, 2 to 0),
    listOf(0 to 0, 0 to 1, 0 to 2),
    listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0),
    listOf(0 to 0, 0 to 1, 0 to 2, 0 to 3),
    listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1),
    listOf(0 to 0, 1 to 0, 2 to 0, 0 to 1, 1 to 1, 2 to 1, 0 to 2, 1 to 2, 2 to 2),
    listOf(0 to 0, 1 to 0, 0 to 1),                       // corner
    listOf(0 to 0, 1 to 0, 1 to 1),
    listOf(0 to 0, 0 to 1, 1 to 1),
    listOf(1 to 0, 0 to 1, 1 to 1),
    listOf(0 to 0, 0 to 1, 0 to 2, 1 to 2),              // L
    listOf(1 to 0, 1 to 1, 1 to 2, 0 to 2),
    listOf(0 to 0, 1 to 0, 2 to 0, 1 to 1),              // T
    listOf(1 to 0, 0 to 1, 1 to 1, 1 to 2),
    listOf(1 to 0, 2 to 0, 0 to 1, 1 to 1),              // S
    listOf(0 to 0, 1 to 0, 1 to 1, 2 to 1),              // Z
    listOf(0 to 0, 1 to 0, 2 to 0, 0 to 1, 1 to 1, 2 to 1), // 3x2 block
    listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1, 0 to 2, 1 to 2), // 2x3 block
)

private val BrickBlastColors = listOf(
    Color(0xFFEF5350), Color(0xFFFFA726), Color(0xFFFFCA28), Color(0xFF66BB6A),
    Color(0xFF26C6DA), Color(0xFF42A5F5), Color(0xFFAB47BC), Color(0xFFEC407A),
)

private class BbTrayShape(val cells: List<Pair<Int, Int>>, val color: Int) {
    val width = cells.maxOf { it.first } + 1
    val height = cells.maxOf { it.second } + 1
}

private class BbState {
    val board = BooleanArray(BB_SIZE * BB_SIZE)
    val colors = IntArray(BB_SIZE * BB_SIZE) { -1 }
    val tray = arrayOfNulls<BbTrayShape>(3)
    var score = 0
    var over = false
    var dragIndex = -1
    var dragPos = Offset.Zero

    init { refill() }

    fun refill() {
        for (i in tray.indices) {
            tray[i] = BbTrayShape(
                BrickBlastShapes.random(),
                Random.nextInt(BrickBlastColors.size),
            )
        }
    }

    fun boardList(): List<Boolean> = board.toList()
}

/** Geometry of the BrickBlast canvas: board on top, three tray slots below. */
private class BbLayout(val width: Float, val height: Float) {
    val cell: Float = min(width / BB_SIZE, height * 0.72f / BB_SIZE)
    val boardX: Float = (width - cell * BB_SIZE) / 2f
    val boardY: Float = 4f
    val trayY: Float = boardY + cell * BB_SIZE + 18f
    val slotW: Float = width / 3f
    val trayCell: Float = cell * 0.52f
}

@Composable
fun BrickBlastGame(
    running: Boolean,
    restartKey: Int,
    onScore: (Int) -> Unit,
    onGameOver: (Int) -> Unit,
) {
    val state = remember(restartKey) { BbState() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var tick by remember(restartKey) { mutableLongStateOf(0L) }
    val runningNow by rememberUpdatedState(running)
    val scoreCb by rememberUpdatedState(onScore)
    val overCb by rememberUpdatedState(onGameOver)

    fun previewOrigin(layout: BbLayout, shape: BbTrayShape): Pair<Int, Int> {
        // Shape floats above the finger so it stays visible while dragging.
        val ox = ((state.dragPos.x - layout.boardX) / layout.cell - shape.width / 2f).roundToInt()
        val oy = ((state.dragPos.y - layout.cell * 1.5f - layout.boardY) / layout.cell -
            shape.height / 2f).roundToInt()
        return ox to oy
    }

    fun place(index: Int, ox: Int, oy: Int) {
        val shape = state.tray[index] ?: return
        if (!BrickBlastLogic.canPlace(state.boardList(), BB_SIZE, shape.cells, ox, oy)) return
        for ((cx, cy) in shape.cells) {
            val cellIndex = (oy + cy) * BB_SIZE + (ox + cx)
            state.board[cellIndex] = true
            state.colors[cellIndex] = shape.color
        }
        state.tray[index] = null
        var points = shape.cells.size

        // Clear full rows and columns together.
        val fullRows = (0 until BB_SIZE).filter { row ->
            (0 until BB_SIZE).all { col -> state.board[row * BB_SIZE + col] }
        }
        val fullCols = (0 until BB_SIZE).filter { col ->
            (0 until BB_SIZE).all { row -> state.board[row * BB_SIZE + col] }
        }
        var clearedCells = 0
        for (row in fullRows) {
            for (col in 0 until BB_SIZE) {
                if (state.board[row * BB_SIZE + col]) clearedCells++
                state.board[row * BB_SIZE + col] = false
                state.colors[row * BB_SIZE + col] = -1
            }
        }
        for (col in fullCols) {
            for (row in 0 until BB_SIZE) {
                if (state.board[row * BB_SIZE + col]) clearedCells++
                state.board[row * BB_SIZE + col] = false
                state.colors[row * BB_SIZE + col] = -1
            }
        }
        val lines = fullRows.size + fullCols.size
        if (lines > 0) points += clearedCells + lines * 10
        state.score += points
        scoreCb(state.score)

        if (state.tray.all { it == null }) state.refill()
        val remaining = state.tray.filterNotNull().map { it.cells }
        if (!BrickBlastLogic.anyMove(state.boardList(), BB_SIZE, remaining)) {
            state.over = true
            overCb(state.score)
        }
    }

    LaunchedEffect(restartKey) { scoreCb(0) }

    Column(Modifier.fillMaxSize().background(PuzzleBg)) {
        val frameTick = tick
        PuzzleHud(R.string.game_score to state.score)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Canvas(
                Modifier.fillMaxSize().onSizeChanged { canvasSize = it }
                    .pointerInput(restartKey, canvasSize) {
                    val layout = BbLayout(size.width.toFloat(), size.height.toFloat())
                    detectDragGestures(
                        onDragStart = { offset ->
                            if (runningNow && !state.over && offset.y >= layout.trayY) {
                                val index = (offset.x / layout.slotW).toInt().coerceIn(0, 2)
                                if (state.tray[index] != null) {
                                    state.dragIndex = index
                                    state.dragPos = offset
                                    tick++
                                }
                            }
                        },
                        onDragEnd = {
                            val index = state.dragIndex
                            if (index >= 0) {
                                val shape = state.tray[index]
                                if (shape != null) {
                                    val (ox, oy) = previewOrigin(layout, shape)
                                    place(index, ox, oy)
                                }
                            }
                            state.dragIndex = -1
                            tick++
                        },
                        onDragCancel = {
                            state.dragIndex = -1
                            tick++
                        },
                    ) { change, _ ->
                        change.consume()
                        if (state.dragIndex >= 0) {
                            state.dragPos = change.position
                            tick++
                        }
                    }
                },
            ) {
                val frameTick = tick
                val layout = BbLayout(size.width, size.height)
                val cell = layout.cell

                // Which cells would clear if the dragged shape dropped here?
                val dragShape = if (state.dragIndex >= 0) state.tray[state.dragIndex] else null
                var preview: Pair<Int, Int>? = null
                var previewValid = false
                val wouldClear = mutableSetOf<Int>()
                if (dragShape != null) {
                    preview = previewOrigin(layout, dragShape)
                    previewValid = BrickBlastLogic.canPlace(
                        state.boardList(), BB_SIZE, dragShape.cells, preview.first, preview.second,
                    )
                    if (previewValid) {
                        val trial = state.board.copyOf()
                        for ((cx, cy) in dragShape.cells) {
                            trial[(preview.second + cy) * BB_SIZE + (preview.first + cx)] = true
                        }
                        for (row in 0 until BB_SIZE) {
                            if ((0 until BB_SIZE).all { trial[row * BB_SIZE + it] }) {
                                for (col in 0 until BB_SIZE) wouldClear += row * BB_SIZE + col
                            }
                        }
                        for (col in 0 until BB_SIZE) {
                            if ((0 until BB_SIZE).all { trial[it * BB_SIZE + col] }) {
                                for (row in 0 until BB_SIZE) wouldClear += row * BB_SIZE + col
                            }
                        }
                    }
                }

                // Board.
                for (row in 0 until BB_SIZE) {
                    for (col in 0 until BB_SIZE) {
                        val index = row * BB_SIZE + col
                        val topLeft = Offset(
                            layout.boardX + col * cell + 1.5f,
                            layout.boardY + row * cell + 1.5f,
                        )
                        val color = when {
                            index in wouldClear -> Color.White
                            state.board[index] -> BrickBlastColors[state.colors[index].coerceAtLeast(0)]
                            else -> PuzzleCell
                        }
                        drawRoundRect(
                            color, topLeft, Size(cell - 3f, cell - 3f),
                            CornerRadius(cell * 0.16f, cell * 0.16f),
                        )
                    }
                }
                // Drop preview.
                if (dragShape != null && preview != null) {
                    val color = if (previewValid) {
                        BrickBlastColors[dragShape.color].copy(alpha = 0.55f)
                    } else {
                        Color(0xFFEF5350).copy(alpha = 0.45f)
                    }
                    for ((cx, cy) in dragShape.cells) {
                        val bx = preview.first + cx
                        val by = preview.second + cy
                        if (bx in 0 until BB_SIZE && by in 0 until BB_SIZE) {
                            drawRoundRect(
                                color,
                                Offset(layout.boardX + bx * cell + 1.5f, layout.boardY + by * cell + 1.5f),
                                Size(cell - 3f, cell - 3f),
                                CornerRadius(cell * 0.16f, cell * 0.16f),
                            )
                        }
                    }
                }
                // Tray shapes.
                for (i in 0 until 3) {
                    val shape = state.tray[i] ?: continue
                    val alpha = if (i == state.dragIndex) 0.25f else 1f
                    val shapeW = shape.width * layout.trayCell
                    val shapeH = shape.height * layout.trayCell
                    val startX = i * layout.slotW + (layout.slotW - shapeW) / 2f
                    val startY = layout.trayY + (layout.height - layout.trayY - shapeH) / 2f
                    for ((cx, cy) in shape.cells) {
                        drawRoundRect(
                            BrickBlastColors[shape.color].copy(alpha = alpha),
                            Offset(startX + cx * layout.trayCell + 1f, startY + cy * layout.trayCell + 1f),
                            Size(layout.trayCell - 2f, layout.trayCell - 2f),
                            CornerRadius(layout.trayCell * 0.16f, layout.trayCell * 0.16f),
                        )
                    }
                }
                // Dragged shape following the finger (lifted above it).
                if (dragShape != null) {
                    val startX = state.dragPos.x - dragShape.width * cell / 2f
                    val startY = state.dragPos.y - cell * 1.5f - dragShape.height * cell / 2f
                    for ((cx, cy) in dragShape.cells) {
                        drawRoundRect(
                            BrickBlastColors[dragShape.color],
                            Offset(startX + cx * cell + 1.5f, startY + cy * cell + 1.5f),
                            Size(cell - 3f, cell - 3f),
                            CornerRadius(cell * 0.16f, cell * 0.16f),
                        )
                    }
                }
            }
        }
    }
}
